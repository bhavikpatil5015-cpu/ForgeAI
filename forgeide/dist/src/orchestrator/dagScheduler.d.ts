import { TaskDAG, TaskNode } from "../contracts/schemas.js";
export declare class DagValidationError extends Error {
    constructor(message: string);
}
export declare class DagScheduler {
    private readonly nodesById;
    private readonly maxRetries;
    constructor(dag: TaskDAG, maxRetries?: number);
    private validateAcyclic;
    getAllNodes(): TaskNode[];
    getReadyNodes(): TaskNode[];
    markRunning(nodeId: string): TaskNode;
    markPassed(nodeId: string): TaskNode;
    markFailed(nodeId: string): {
        node: TaskNode;
        canRetry: boolean;
    };
    isComplete(): boolean;
    hasFailures(): boolean;
    private requireNode;
}
