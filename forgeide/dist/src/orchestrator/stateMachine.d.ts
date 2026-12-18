import { OrchestratorPhase } from "../contracts/schemas.js";
export interface PhaseTransitionRecord {
    from: OrchestratorPhase;
    to: OrchestratorPhase;
    reason: string;
    timestampMs: number;
}
export declare class InvalidStateTransitionError extends Error {
    constructor(from: OrchestratorPhase, to: OrchestratorPhase);
}
export declare class ControlPlaneStateMachine {
    private currentPhase;
    private readonly history;
    get phase(): OrchestratorPhase;
    get transitions(): ReadonlyArray<PhaseTransitionRecord>;
    canTransition(to: OrchestratorPhase): boolean;
    transition(to: OrchestratorPhase, reason: string): PhaseTransitionRecord;
    reset(): void;
}
