import { OrchestratorPhase, ServerIdeEvent } from "../contracts/schemas.js";
import { IndexedFileSummary } from "../context/contextEngine.js";
import { LlmConfig } from "../llm/openaiCompatClient.js";
import { VerificationPreset } from "../workspace/commandRunner.js";
export type EventSink = (event: ServerIdeEvent) => void;
export interface OrchestratorConfig {
    workspaceRoot: string;
    architectProviders: LlmConfig[];
    coderProviders: LlmConfig[];
}
export declare class MultiAgentOrchestrator {
    private readonly config;
    private readonly fsm;
    private readonly contextEngine;
    private readonly llm;
    private readonly architect;
    private readonly coder;
    private readonly shadow;
    private readonly verifier;
    private readonly patchManager;
    private readonly commandRunner;
    private readonly proposedDiffs;
    private verificationAbort;
    private pendingClarification;
    private cancelled;
    constructor(config: OrchestratorConfig);
    get phase(): OrchestratorPhase;
    indexWorkspace(): Promise<IndexedFileSummary[]>;
    getIndexedFiles(): IndexedFileSummary[];
    handleDiffDecision(nodeId: string, filePath: string, decision: "approve" | "reject", emit: EventSink): Promise<void>;
    handleRollback(emit: EventSink): Promise<void>;
    runVerification(preset: VerificationPreset, emit: EventSink): Promise<void>;
    cancelVerification(): void;
    cancel(emit: EventSink): void;
    runTask(prompt: string, tokenBudget: number, emit: EventSink, overrideKey?: string, overrideBaseUrl?: string): Promise<void>;
    resumeWithClarification(requestId: string, answer: string, emit: EventSink): Promise<void>;
    private buildProviderChain;
    private executeDag;
    private transitionAndEmit;
}
