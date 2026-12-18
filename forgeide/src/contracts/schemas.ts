import { z } from "zod";

export const AgentRoleSchema = z.enum([
  "architect",
  "coder",
  "shadow_executor",
  "verifier",
]);
export type AgentRole = z.infer<typeof AgentRoleSchema>;

export const OrchestratorPhaseSchema = z.enum([
  "IDLE",
  "INDEXING",
  "PLANNING",
  "AWAITING_CLARIFICATION",
  "EXECUTING",
  "VERIFYING",
  "COMPLETED",
  "FAILED",
]);
export type OrchestratorPhase = z.infer<typeof OrchestratorPhaseSchema>;

export const CrossFileContractSchema = z.object({
  id: z.string().min(1),
  path: z.string().min(1),
  kind: z.enum(["typescript", "openapi", "sql", "invariant"]),
  specification: z.string().min(1),
});
export type CrossFileContract = z.infer<typeof CrossFileContractSchema>;

export const TaskNodeStatusSchema = z.enum([
  "pending",
  "running",
  "passed",
  "failed",
]);
export type TaskNodeStatus = z.infer<typeof TaskNodeStatusSchema>;

export const TaskNodeSchema = z.object({
  id: z.string().min(1),
  title: z.string().min(1),
  assignedAgent: AgentRoleSchema,
  targetFiles: z.array(z.string()).default([]),
  dependsOn: z.array(z.string()).default([]),
  acceptanceCriteria: z.string().min(1),
  status: TaskNodeStatusSchema.default("pending"),
  retries: z.number().int().nonnegative().default(0),
});
export type TaskNode = z.infer<typeof TaskNodeSchema>;

export const TaskDAGSchema = z.object({
  goal: z.string().min(1),
  contracts: z.array(CrossFileContractSchema).default([]),
  nodes: z.array(TaskNodeSchema).min(1),
});
export type TaskDAG = z.infer<typeof TaskDAGSchema>;

export const ClarificationRequestSchema = z.object({
  requestId: z.string().min(1),
  question: z.string().min(1),
  options: z.array(z.string()).min(1),
  blockingNodeId: z.string().optional(),
});
export type ClarificationRequest = z.infer<typeof ClarificationRequestSchema>;

export const SpeculativeDiffSchema = z.object({
  nodeId: z.string().min(1),
  filePath: z.string().min(1),
  unifiedDiff: z.string().min(1),
  confidence: z.number().min(0).max(1),
  symbolsTouched: z.array(z.string()).default([]),
});
export type SpeculativeDiff = z.infer<typeof SpeculativeDiffSchema>;

export const VerificationReportSchema = z.object({
  passed: z.boolean(),
  exitCode: z.number().int(),
  summary: z.string(),
  failingNodeId: z.string().optional(),
});
export type VerificationReport = z.infer<typeof VerificationReportSchema>;

export const ClientIdeMessageSchema = z.discriminatedUnion("type", [
  z.object({
    type: z.literal("run_task"),
    prompt: z.string().min(1),
    tokenBudget: z.number().int().positive().max(32000).default(3000),
    apiKey: z.string().optional(),
    baseUrl: z.string().optional(),
  }),
  z.object({
    type: z.literal("clarification_response"),
    requestId: z.string().min(1),
    answer: z.string().min(1),
  }),
  z.object({
    type: z.literal("index_workspace"),
  }),
  z.object({
    type: z.literal("diff_decision"),
    nodeId: z.string().min(1),
    filePath: z.string().min(1),
    decision: z.enum(["approve", "reject"]),
  }),
  z.object({
    type: z.literal("rollback"),
  }),
  z.object({
    type: z.literal("run_verification"),
    preset: z.enum(["auto", "pnpm_test", "npm_test", "tsc_check"]).default("auto"),
  }),
  z.object({
    type: z.literal("cancel_verification"),
  }),
  z.object({
    type: z.literal("cancel"),
  }),
]);
export type ClientIdeMessage = z.infer<typeof ClientIdeMessageSchema>;

export type ServerIdeEvent =
  | { type: "phase_changed"; from: OrchestratorPhase; to: OrchestratorPhase; reason: string }
  | { type: "provider_status"; providerName: string; model: string; statusCode: number; latencyMs: number; isFailover: boolean }
  | { type: "context_retrieved"; filesIndexed: number; chunksSelected: number; tokensUsed: number; latencyMs: number }
  | { type: "dag_created"; dag: TaskDAG }
  | { type: "clarification_required"; request: ClarificationRequest }
  | { type: "node_updated"; node: TaskNode }
  | { type: "diff_proposed"; diff: SpeculativeDiff }
  | { type: "diff_decision_ack"; nodeId: string; filePath: string; decision: "approve" | "reject" }
  | { type: "diff_applied"; nodeId: string; filePath: string; checkpointId: string; changedFiles: string[]; canRollback: boolean }
  | { type: "rollback_ack"; checkpointId: string; restoredFiles: string[]; canRollback: boolean }
  | { type: "verification_output"; stream: "stdout" | "stderr" | "system"; text: string; done?: boolean; exitCode?: number; durationMs?: number; passed?: boolean }
  | { type: "verification_result"; report: VerificationReport }
  | { type: "error"; message: string };
