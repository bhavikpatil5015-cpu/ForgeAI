import { ClarificationRequest, SpeculativeDiff, TaskDAG, TaskNode, VerificationReport } from "../contracts/schemas.js";
import { ContextRetrievalResult } from "../context/contextEngine.js";
import { LlmConfig, OpenAiCompatClient, ProviderAttemptEvent } from "../llm/openaiCompatClient.js";
export type ArchitectOutput = {
    kind: "dag";
    dag: TaskDAG;
} | {
    kind: "clarification";
    request: ClarificationRequest;
};
export interface AgentRuntimeConfig {
    architect: LlmConfig;
    coder: LlmConfig;
}
export declare class ArchitectPlannerAgent {
    private readonly llm;
    constructor(llm: OpenAiCompatClient);
    plan(prompt: string, context: ContextRetrievalResult, providers: LlmConfig[], onProviderEvent?: (event: ProviderAttemptEvent) => void): Promise<ArchitectOutput>;
}
export declare class SpeculativeCoderAgent {
    private readonly llm;
    constructor(llm: OpenAiCompatClient);
    generateDiff(node: TaskNode, dag: TaskDAG, context: ContextRetrievalResult, providers: LlmConfig[], onProviderEvent?: (event: ProviderAttemptEvent) => void): Promise<SpeculativeDiff>;
}
export declare class ShadowExecutorAgent {
    private readonly stagedDiffs;
    stage(diff: SpeculativeDiff): {
        ok: boolean;
        reason?: string;
    };
    getStagedFiles(): string[];
    clear(): void;
}
export declare class SandboxVerifierAgent {
    verify(dag: TaskDAG, stagedFiles: string[]): VerificationReport;
}
