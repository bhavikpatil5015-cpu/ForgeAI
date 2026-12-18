import { z } from "zod";
export const AgentRoleSchema = z.enum([
    "architect",
    "coder",
    "shadow_executor",
    "verifier",
]);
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
export const CrossFileContractSchema = z.object({
    id: z.string().min(1),
    path: z.string().min(1),
    kind: z.enum(["typescript", "openapi", "sql", "invariant"]),
    specification: z.string().min(1),
});
export const TaskNodeStatusSchema = z.enum([
    "pending",
    "running",
    "passed",
    "failed",
]);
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
export const TaskDAGSchema = z.object({
    goal: z.string().min(1),
    contracts: z.array(CrossFileContractSchema).default([]),
    nodes: z.array(TaskNodeSchema).min(1),
});
export const ClarificationRequestSchema = z.object({
    requestId: z.string().min(1),
    question: z.string().min(1),
    options: z.array(z.string()).min(1),
    blockingNodeId: z.string().optional(),
});
export const SpeculativeDiffSchema = z.object({
    nodeId: z.string().min(1),
    filePath: z.string().min(1),
    unifiedDiff: z.string().min(1),
    confidence: z.number().min(0).max(1),
    symbolsTouched: z.array(z.string()).default([]),
});
export const VerificationReportSchema = z.object({
    passed: z.boolean(),
    exitCode: z.number().int(),
    summary: z.string(),
    failingNodeId: z.string().optional(),
});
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
