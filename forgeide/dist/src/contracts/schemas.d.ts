import { z } from "zod";
export declare const AgentRoleSchema: z.ZodEnum<["architect", "coder", "shadow_executor", "verifier"]>;
export type AgentRole = z.infer<typeof AgentRoleSchema>;
export declare const OrchestratorPhaseSchema: z.ZodEnum<["IDLE", "INDEXING", "PLANNING", "AWAITING_CLARIFICATION", "EXECUTING", "VERIFYING", "COMPLETED", "FAILED"]>;
export type OrchestratorPhase = z.infer<typeof OrchestratorPhaseSchema>;
export declare const CrossFileContractSchema: z.ZodObject<{
    id: z.ZodString;
    path: z.ZodString;
    kind: z.ZodEnum<["typescript", "openapi", "sql", "invariant"]>;
    specification: z.ZodString;
}, "strip", z.ZodTypeAny, {
    path: string;
    id: string;
    kind: "typescript" | "openapi" | "sql" | "invariant";
    specification: string;
}, {
    path: string;
    id: string;
    kind: "typescript" | "openapi" | "sql" | "invariant";
    specification: string;
}>;
export type CrossFileContract = z.infer<typeof CrossFileContractSchema>;
export declare const TaskNodeStatusSchema: z.ZodEnum<["pending", "running", "passed", "failed"]>;
export type TaskNodeStatus = z.infer<typeof TaskNodeStatusSchema>;
export declare const TaskNodeSchema: z.ZodObject<{
    id: z.ZodString;
    title: z.ZodString;
    assignedAgent: z.ZodEnum<["architect", "coder", "shadow_executor", "verifier"]>;
    targetFiles: z.ZodDefault<z.ZodArray<z.ZodString, "many">>;
    dependsOn: z.ZodDefault<z.ZodArray<z.ZodString, "many">>;
    acceptanceCriteria: z.ZodString;
    status: z.ZodDefault<z.ZodEnum<["pending", "running", "passed", "failed"]>>;
    retries: z.ZodDefault<z.ZodNumber>;
}, "strip", z.ZodTypeAny, {
    status: "pending" | "running" | "passed" | "failed";
    id: string;
    title: string;
    assignedAgent: "architect" | "coder" | "shadow_executor" | "verifier";
    targetFiles: string[];
    dependsOn: string[];
    acceptanceCriteria: string;
    retries: number;
}, {
    id: string;
    title: string;
    assignedAgent: "architect" | "coder" | "shadow_executor" | "verifier";
    acceptanceCriteria: string;
    status?: "pending" | "running" | "passed" | "failed" | undefined;
    targetFiles?: string[] | undefined;
    dependsOn?: string[] | undefined;
    retries?: number | undefined;
}>;
export type TaskNode = z.infer<typeof TaskNodeSchema>;
export declare const TaskDAGSchema: z.ZodObject<{
    goal: z.ZodString;
    contracts: z.ZodDefault<z.ZodArray<z.ZodObject<{
        id: z.ZodString;
        path: z.ZodString;
        kind: z.ZodEnum<["typescript", "openapi", "sql", "invariant"]>;
        specification: z.ZodString;
    }, "strip", z.ZodTypeAny, {
        path: string;
        id: string;
        kind: "typescript" | "openapi" | "sql" | "invariant";
        specification: string;
    }, {
        path: string;
        id: string;
        kind: "typescript" | "openapi" | "sql" | "invariant";
        specification: string;
    }>, "many">>;
    nodes: z.ZodArray<z.ZodObject<{
        id: z.ZodString;
        title: z.ZodString;
        assignedAgent: z.ZodEnum<["architect", "coder", "shadow_executor", "verifier"]>;
        targetFiles: z.ZodDefault<z.ZodArray<z.ZodString, "many">>;
        dependsOn: z.ZodDefault<z.ZodArray<z.ZodString, "many">>;
        acceptanceCriteria: z.ZodString;
        status: z.ZodDefault<z.ZodEnum<["pending", "running", "passed", "failed"]>>;
        retries: z.ZodDefault<z.ZodNumber>;
    }, "strip", z.ZodTypeAny, {
        status: "pending" | "running" | "passed" | "failed";
        id: string;
        title: string;
        assignedAgent: "architect" | "coder" | "shadow_executor" | "verifier";
        targetFiles: string[];
        dependsOn: string[];
        acceptanceCriteria: string;
        retries: number;
    }, {
        id: string;
        title: string;
        assignedAgent: "architect" | "coder" | "shadow_executor" | "verifier";
        acceptanceCriteria: string;
        status?: "pending" | "running" | "passed" | "failed" | undefined;
        targetFiles?: string[] | undefined;
        dependsOn?: string[] | undefined;
        retries?: number | undefined;
    }>, "many">;
}, "strip", z.ZodTypeAny, {
    goal: string;
    contracts: {
        path: string;
        id: string;
        kind: "typescript" | "openapi" | "sql" | "invariant";
        specification: string;
    }[];
    nodes: {
        status: "pending" | "running" | "passed" | "failed";
        id: string;
        title: string;
        assignedAgent: "architect" | "coder" | "shadow_executor" | "verifier";
        targetFiles: string[];
        dependsOn: string[];
        acceptanceCriteria: string;
        retries: number;
    }[];
}, {
    goal: string;
    nodes: {
        id: string;
        title: string;
        assignedAgent: "architect" | "coder" | "shadow_executor" | "verifier";
        acceptanceCriteria: string;
        status?: "pending" | "running" | "passed" | "failed" | undefined;
        targetFiles?: string[] | undefined;
        dependsOn?: string[] | undefined;
        retries?: number | undefined;
    }[];
    contracts?: {
        path: string;
        id: string;
        kind: "typescript" | "openapi" | "sql" | "invariant";
        specification: string;
    }[] | undefined;
}>;
export type TaskDAG = z.infer<typeof TaskDAGSchema>;
export declare const ClarificationRequestSchema: z.ZodObject<{
    requestId: z.ZodString;
    question: z.ZodString;
    options: z.ZodArray<z.ZodString, "many">;
    blockingNodeId: z.ZodOptional<z.ZodString>;
}, "strip", z.ZodTypeAny, {
    options: string[];
    requestId: string;
    question: string;
    blockingNodeId?: string | undefined;
}, {
    options: string[];
    requestId: string;
    question: string;
    blockingNodeId?: string | undefined;
}>;
export type ClarificationRequest = z.infer<typeof ClarificationRequestSchema>;
export declare const SpeculativeDiffSchema: z.ZodObject<{
    nodeId: z.ZodString;
    filePath: z.ZodString;
    unifiedDiff: z.ZodString;
    confidence: z.ZodNumber;
    symbolsTouched: z.ZodDefault<z.ZodArray<z.ZodString, "many">>;
}, "strip", z.ZodTypeAny, {
    nodeId: string;
    filePath: string;
    unifiedDiff: string;
    confidence: number;
    symbolsTouched: string[];
}, {
    nodeId: string;
    filePath: string;
    unifiedDiff: string;
    confidence: number;
    symbolsTouched?: string[] | undefined;
}>;
export type SpeculativeDiff = z.infer<typeof SpeculativeDiffSchema>;
export declare const VerificationReportSchema: z.ZodObject<{
    passed: z.ZodBoolean;
    exitCode: z.ZodNumber;
    summary: z.ZodString;
    failingNodeId: z.ZodOptional<z.ZodString>;
}, "strip", z.ZodTypeAny, {
    passed: boolean;
    exitCode: number;
    summary: string;
    failingNodeId?: string | undefined;
}, {
    passed: boolean;
    exitCode: number;
    summary: string;
    failingNodeId?: string | undefined;
}>;
export type VerificationReport = z.infer<typeof VerificationReportSchema>;
export declare const ClientIdeMessageSchema: z.ZodDiscriminatedUnion<"type", [z.ZodObject<{
    type: z.ZodLiteral<"run_task">;
    prompt: z.ZodString;
    tokenBudget: z.ZodDefault<z.ZodNumber>;
    apiKey: z.ZodOptional<z.ZodString>;
    baseUrl: z.ZodOptional<z.ZodString>;
}, "strip", z.ZodTypeAny, {
    type: "run_task";
    prompt: string;
    tokenBudget: number;
    apiKey?: string | undefined;
    baseUrl?: string | undefined;
}, {
    type: "run_task";
    prompt: string;
    tokenBudget?: number | undefined;
    apiKey?: string | undefined;
    baseUrl?: string | undefined;
}>, z.ZodObject<{
    type: z.ZodLiteral<"clarification_response">;
    requestId: z.ZodString;
    answer: z.ZodString;
}, "strip", z.ZodTypeAny, {
    type: "clarification_response";
    requestId: string;
    answer: string;
}, {
    type: "clarification_response";
    requestId: string;
    answer: string;
}>, z.ZodObject<{
    type: z.ZodLiteral<"index_workspace">;
}, "strip", z.ZodTypeAny, {
    type: "index_workspace";
}, {
    type: "index_workspace";
}>, z.ZodObject<{
    type: z.ZodLiteral<"diff_decision">;
    nodeId: z.ZodString;
    filePath: z.ZodString;
    decision: z.ZodEnum<["approve", "reject"]>;
}, "strip", z.ZodTypeAny, {
    type: "diff_decision";
    nodeId: string;
    filePath: string;
    decision: "approve" | "reject";
}, {
    type: "diff_decision";
    nodeId: string;
    filePath: string;
    decision: "approve" | "reject";
}>, z.ZodObject<{
    type: z.ZodLiteral<"rollback">;
}, "strip", z.ZodTypeAny, {
    type: "rollback";
}, {
    type: "rollback";
}>, z.ZodObject<{
    type: z.ZodLiteral<"run_verification">;
    preset: z.ZodDefault<z.ZodEnum<["auto", "pnpm_test", "npm_test", "tsc_check"]>>;
}, "strip", z.ZodTypeAny, {
    type: "run_verification";
    preset: "auto" | "pnpm_test" | "npm_test" | "tsc_check";
}, {
    type: "run_verification";
    preset?: "auto" | "pnpm_test" | "npm_test" | "tsc_check" | undefined;
}>, z.ZodObject<{
    type: z.ZodLiteral<"cancel_verification">;
}, "strip", z.ZodTypeAny, {
    type: "cancel_verification";
}, {
    type: "cancel_verification";
}>, z.ZodObject<{
    type: z.ZodLiteral<"cancel">;
}, "strip", z.ZodTypeAny, {
    type: "cancel";
}, {
    type: "cancel";
}>]>;
export type ClientIdeMessage = z.infer<typeof ClientIdeMessageSchema>;
export type ServerIdeEvent = {
    type: "phase_changed";
    from: OrchestratorPhase;
    to: OrchestratorPhase;
    reason: string;
} | {
    type: "provider_status";
    providerName: string;
    model: string;
    statusCode: number;
    latencyMs: number;
    isFailover: boolean;
} | {
    type: "context_retrieved";
    filesIndexed: number;
    chunksSelected: number;
    tokensUsed: number;
    latencyMs: number;
} | {
    type: "dag_created";
    dag: TaskDAG;
} | {
    type: "clarification_required";
    request: ClarificationRequest;
} | {
    type: "node_updated";
    node: TaskNode;
} | {
    type: "diff_proposed";
    diff: SpeculativeDiff;
} | {
    type: "diff_decision_ack";
    nodeId: string;
    filePath: string;
    decision: "approve" | "reject";
} | {
    type: "diff_applied";
    nodeId: string;
    filePath: string;
    checkpointId: string;
    changedFiles: string[];
    canRollback: boolean;
} | {
    type: "rollback_ack";
    checkpointId: string;
    restoredFiles: string[];
    canRollback: boolean;
} | {
    type: "verification_output";
    stream: "stdout" | "stderr" | "system";
    text: string;
    done?: boolean;
    exitCode?: number;
    durationMs?: number;
    passed?: boolean;
} | {
    type: "verification_result";
    report: VerificationReport;
} | {
    type: "error";
    message: string;
};
