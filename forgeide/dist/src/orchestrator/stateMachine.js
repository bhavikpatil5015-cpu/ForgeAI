const VALID_TRANSITIONS = {
    IDLE: new Set(["INDEXING", "PLANNING", "FAILED"]),
    INDEXING: new Set(["PLANNING", "IDLE", "FAILED"]),
    PLANNING: new Set(["AWAITING_CLARIFICATION", "EXECUTING", "FAILED", "IDLE"]),
    AWAITING_CLARIFICATION: new Set(["PLANNING", "EXECUTING", "IDLE", "FAILED"]),
    EXECUTING: new Set(["VERIFYING", "FAILED", "IDLE"]),
    VERIFYING: new Set(["COMPLETED", "EXECUTING", "FAILED", "IDLE"]),
    COMPLETED: new Set(["IDLE", "INDEXING", "PLANNING"]),
    FAILED: new Set(["IDLE", "INDEXING", "PLANNING"]),
};
export class InvalidStateTransitionError extends Error {
    constructor(from, to) {
        super(`Invalid orchestrator transition: ${from} -> ${to}`);
        this.name = "InvalidStateTransitionError";
    }
}
export class ControlPlaneStateMachine {
    currentPhase = "IDLE";
    history = [];
    get phase() {
        return this.currentPhase;
    }
    get transitions() {
        return this.history;
    }
    canTransition(to) {
        return VALID_TRANSITIONS[this.currentPhase].has(to);
    }
    transition(to, reason) {
        if (!this.canTransition(to)) {
            throw new InvalidStateTransitionError(this.currentPhase, to);
        }
        const record = {
            from: this.currentPhase,
            to,
            reason,
            timestampMs: Date.now(),
        };
        this.currentPhase = to;
        this.history.push(record);
        return record;
    }
    reset() {
        this.currentPhase = "IDLE";
    }
}
