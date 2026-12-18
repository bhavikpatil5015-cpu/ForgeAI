import {
  ClarificationRequest,
  OrchestratorPhase,
  ServerIdeEvent,
  SpeculativeDiff,
  TaskDAG,
} from "../contracts/schemas.js";
import { IndexedFileSummary, SemanticContextEngine } from "../context/contextEngine.js";
import { LlmConfig, OpenAiCompatClient, ProviderAttemptEvent } from "../llm/openaiCompatClient.js";
import { SandboxedCommandRunner, VerificationPreset } from "../workspace/commandRunner.js";
import { PatchManager } from "../workspace/patchManager.js";
import { DagScheduler } from "./dagScheduler.js";
import {
  ArchitectPlannerAgent,
  SandboxVerifierAgent,
  ShadowExecutorAgent,
  SpeculativeCoderAgent,
} from "./personas.js";
import { ControlPlaneStateMachine } from "./stateMachine.js";

export type EventSink = (event: ServerIdeEvent) => void;

export interface OrchestratorConfig {
  workspaceRoot: string;
  architectProviders: LlmConfig[];
  coderProviders: LlmConfig[];
}

export class MultiAgentOrchestrator {
  private readonly fsm = new ControlPlaneStateMachine();
  private readonly contextEngine = new SemanticContextEngine();
  private readonly llm = new OpenAiCompatClient();
  private readonly architect = new ArchitectPlannerAgent(this.llm);
  private readonly coder = new SpeculativeCoderAgent(this.llm);
  private readonly shadow = new ShadowExecutorAgent();
  private readonly verifier = new SandboxVerifierAgent();
  private readonly patchManager = new PatchManager();
  private readonly commandRunner = new SandboxedCommandRunner();
  private readonly proposedDiffs = new Map<string, SpeculativeDiff>();
  private verificationAbort: AbortController | null = null;

  private pendingClarification: {
    prompt: string;
    tokenBudget: number;
    overrideKey?: string;
    overrideBaseUrl?: string;
    request: ClarificationRequest;
  } | null = null;
  private cancelled = false;

  constructor(private readonly config: OrchestratorConfig) {}

  get phase(): OrchestratorPhase {
    return this.fsm.phase;
  }

  async indexWorkspace(): Promise<IndexedFileSummary[]> {
    await this.contextEngine.indexWorkspace(this.config.workspaceRoot);
    return this.contextEngine.getIndexedFiles();
  }

  getIndexedFiles(): IndexedFileSummary[] {
    return this.contextEngine.getIndexedFiles();
  }

  async handleDiffDecision(
    nodeId: string,
    filePath: string,
    decision: "approve" | "reject",
    emit: EventSink
  ): Promise<void> {
    emit({ type: "diff_decision_ack", nodeId, filePath, decision });
    if (decision !== "approve") return;

    const key = `${nodeId}::${filePath}`;
    const diff = this.proposedDiffs.get(key);
    if (!diff) {
      emit({ type: "error", message: `No staged diff found for ${filePath} (${nodeId})` });
      return;
    }

    try {
      const applied = await this.patchManager.applyApprovedDiff(this.config.workspaceRoot, diff);
      await this.contextEngine.indexWorkspace(this.config.workspaceRoot);
      emit({
        type: "diff_applied",
        nodeId,
        filePath,
        checkpointId: applied.checkpointId,
        changedFiles: applied.changedFiles,
        canRollback: applied.canRollback,
      });
    } catch (err) {
      const message = err instanceof Error ? err.message : String(err);
      emit({ type: "error", message: `Failed to apply diff: ${message}` });
    }
  }

  async handleRollback(emit: EventSink): Promise<void> {
    try {
      const rolled = await this.patchManager.rollbackLastChange(this.config.workspaceRoot);
      await this.contextEngine.indexWorkspace(this.config.workspaceRoot);
      emit({
        type: "rollback_ack",
        checkpointId: rolled.checkpointId,
        restoredFiles: rolled.restoredFiles,
        canRollback: rolled.canRollback,
      });
    } catch (err) {
      const message = err instanceof Error ? err.message : String(err);
      emit({ type: "error", message: `Rollback failed: ${message}` });
    }
  }

  async runVerification(preset: VerificationPreset, emit: EventSink): Promise<void> {
    this.verificationAbort?.abort();
    const abort = new AbortController();
    this.verificationAbort = abort;

    try {
      emit({ type: "verification_output", stream: "system", text: `Starting verification (${preset})...\n` });
      const res = await this.commandRunner.runPreset(this.config.workspaceRoot, preset, {
        signal: abort.signal,
        onOutput: (stream, chunk) => {
          emit({ type: "verification_output", stream, text: chunk });
        },
      });
      emit({
        type: "verification_output",
        stream: "system",
        text: `\nProcess exited with code ${res.exitCode} in ${res.durationMs}ms${res.cancelled ? " (cancelled)" : res.timedOut ? " (timed out)" : ""}.\n`,
        done: true,
        exitCode: res.exitCode,
        durationMs: res.durationMs,
        passed: res.passed,
      });
      emit({
        type: "verification_result",
        report: {
          passed: res.passed,
          exitCode: res.exitCode,
          summary: `${res.commandLabel} ${res.passed ? "passed" : "failed"} (exit ${res.exitCode}) in ${res.durationMs}ms.`,
        },
      });
    } catch (err) {
      const message = err instanceof Error ? err.message : String(err);
      emit({
        type: "verification_output",
        stream: "stderr",
        text: `Verification error: ${message}\n`,
        done: true,
        exitCode: 1,
        durationMs: 0,
        passed: false,
      });
      emit({ type: "error", message: `Verification failed: ${message}` });
    } finally {
      if (this.verificationAbort === abort) {
        this.verificationAbort = null;
      }
    }
  }

  cancelVerification(): void {
    this.verificationAbort?.abort();
  }

  cancel(emit: EventSink): void {
    this.cancelled = true;
    this.pendingClarification = null;
    if (this.fsm.canTransition("IDLE")) {
      const rec = this.fsm.transition("IDLE", "Cancelled by client");
      emit({ type: "phase_changed", from: rec.from, to: rec.to, reason: rec.reason });
    }
  }

  async runTask(
    prompt: string,
    tokenBudget: number,
    emit: EventSink,
    overrideKey?: string,
    overrideBaseUrl?: string
  ): Promise<void> {
    this.cancelled = false;
    this.shadow.clear();

    try {
      this.transitionAndEmit("INDEXING", "Syncing incremental Merkle index", emit);
      await this.contextEngine.indexWorkspace(this.config.workspaceRoot);
      const ctx = this.contextEngine.retrieve(prompt, tokenBudget);
      emit({
        type: "context_retrieved",
        filesIndexed: ctx.filesIndexed,
        chunksSelected: ctx.chunksSelected,
        tokensUsed: ctx.tokensUsed,
        latencyMs: ctx.latencyMs,
      });

      this.transitionAndEmit("PLANNING", "Architect decomposing intent into TaskDAG", emit);
      const archProviders = this.buildProviderChain(
        this.config.architectProviders,
        overrideKey,
        overrideBaseUrl
      );
      const coderProviders = this.buildProviderChain(
        this.config.coderProviders,
        overrideKey,
        overrideBaseUrl
      );

      const onProviderEvent = (ev: ProviderAttemptEvent) => {
        emit({
          type: "provider_status",
          providerName: ev.providerName,
          model: ev.model,
          statusCode: ev.statusCode,
          latencyMs: ev.latencyMs,
          isFailover: ev.isFailover,
        });
      };

      const plan = await this.architect.plan(prompt, ctx, archProviders, onProviderEvent);
      if (this.cancelled) return;

      if (plan.kind === "clarification") {
        this.pendingClarification = {
          prompt,
          tokenBudget,
          overrideKey,
          overrideBaseUrl,
          request: plan.request,
        };
        this.transitionAndEmit("AWAITING_CLARIFICATION", "Waiting for user clarification", emit);
        emit({ type: "clarification_required", request: plan.request });
        return;
      }

      await this.executeDag(plan.dag, ctx, coderProviders, onProviderEvent, emit);
    } catch (err) {
      const message = err instanceof Error ? err.message : String(err);
      if (this.fsm.canTransition("FAILED")) {
        this.transitionAndEmit("FAILED", message, emit);
      }
      emit({ type: "error", message });
    }
  }

  async resumeWithClarification(
    requestId: string,
    answer: string,
    emit: EventSink
  ): Promise<void> {
    const pending = this.pendingClarification;
    if (!pending || pending.request.requestId !== requestId) {
      emit({ type: "error", message: `No matching clarification request '${requestId}'` });
      return;
    }
    this.pendingClarification = null;
    const enrichedPrompt = `${pending.prompt}\n\nClarification (${pending.request.question}): ${answer}`;
    this.fsm.reset();
    await this.runTask(
      enrichedPrompt,
      pending.tokenBudget,
      emit,
      pending.overrideKey,
      pending.overrideBaseUrl
    );
  }

  private buildProviderChain(
    base: LlmConfig[],
    overrideKey?: string,
    overrideBaseUrl?: string
  ): LlmConfig[] {
    if (!overrideKey && !overrideBaseUrl) return base;
    const first = base[0] ?? { providerName: "Primary", apiKey: "", baseUrl: "", model: "" };
    const overridden: LlmConfig = {
      providerName: first.providerName ?? "Primary",
      apiKey: overrideKey ?? first.apiKey,
      baseUrl: overrideBaseUrl ?? first.baseUrl,
      model: first.model,
    };
    return [overridden, ...base.slice(1)];
  }

  private async executeDag(
    dag: TaskDAG,
    ctx: ReturnType<SemanticContextEngine["retrieve"]>,
    coderProviders: LlmConfig[],
    onProviderEvent: (ev: ProviderAttemptEvent) => void,
    emit: EventSink
  ): Promise<void> {
    emit({ type: "dag_created", dag });
    const scheduler = new DagScheduler(dag, 1);
    this.transitionAndEmit("EXECUTING", "Running TaskDAG waves", emit);

    while (!scheduler.isComplete() && !this.cancelled) {
      const ready = scheduler.getReadyNodes();
      if (ready.length === 0) break;

      await Promise.all(
        ready.map(async (node) => {
          emit({ type: "node_updated", node: scheduler.markRunning(node.id) });
          try {
            const diff = await this.coder.generateDiff(
              node,
              dag,
              ctx,
              coderProviders,
              onProviderEvent
            );
            const staged = this.shadow.stage(diff);
            if (!staged.ok) throw new Error(staged.reason ?? "Shadow stage failed");
            this.proposedDiffs.set(`${diff.nodeId}::${diff.filePath}`, diff);
            emit({ type: "diff_proposed", diff });
            emit({ type: "node_updated", node: scheduler.markPassed(node.id) });
          } catch {
            const { node: updated } = scheduler.markFailed(node.id);
            emit({ type: "node_updated", node: updated });
          }
        })
      );
    }

    if (this.cancelled) return;

    this.transitionAndEmit("VERIFYING", "Running Sandbox Verifier", emit);
    const finalDag: TaskDAG = { ...dag, nodes: scheduler.getAllNodes() };
    const report = this.verifier.verify(finalDag, this.shadow.getStagedFiles());
    emit({ type: "verification_result", report });

    if (report.passed) {
      this.transitionAndEmit("COMPLETED", report.summary, emit);
    } else {
      this.transitionAndEmit("FAILED", report.summary, emit);
    }
  }

  private transitionAndEmit(to: OrchestratorPhase, reason: string, emit: EventSink): void {
    const rec = this.fsm.transition(to, reason);
    emit({ type: "phase_changed", from: rec.from, to: rec.to, reason: rec.reason });
  }
}
