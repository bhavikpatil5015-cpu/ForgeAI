import { OrchestratorPhase } from "../contracts/schemas.js";

const VALID_TRANSITIONS: Record<OrchestratorPhase, ReadonlySet<OrchestratorPhase>> = {
  IDLE: new Set(["INDEXING", "PLANNING", "FAILED"]),
  INDEXING: new Set(["PLANNING", "IDLE", "FAILED"]),
  PLANNING: new Set(["AWAITING_CLARIFICATION", "EXECUTING", "FAILED", "IDLE"]),
  AWAITING_CLARIFICATION: new Set(["PLANNING", "EXECUTING", "IDLE", "FAILED"]),
  EXECUTING: new Set(["VERIFYING", "FAILED", "IDLE"]),
  VERIFYING: new Set(["COMPLETED", "EXECUTING", "FAILED", "IDLE"]),
  COMPLETED: new Set(["IDLE", "INDEXING", "PLANNING"]),
  FAILED: new Set(["IDLE", "INDEXING", "PLANNING"]),
};

export interface PhaseTransitionRecord {
  from: OrchestratorPhase;
  to: OrchestratorPhase;
  reason: string;
  timestampMs: number;
}

export class InvalidStateTransitionError extends Error {
  constructor(from: OrchestratorPhase, to: OrchestratorPhase) {
    super(`Invalid orchestrator transition: ${from} -> ${to}`);
    this.name = "InvalidStateTransitionError";
  }
}

export class ControlPlaneStateMachine {
  private currentPhase: OrchestratorPhase = "IDLE";
  private readonly history: PhaseTransitionRecord[] = [];

  get phase(): OrchestratorPhase {
    return this.currentPhase;
  }

  get transitions(): ReadonlyArray<PhaseTransitionRecord> {
    return this.history;
  }

  canTransition(to: OrchestratorPhase): boolean {
    return VALID_TRANSITIONS[this.currentPhase].has(to);
  }

  transition(to: OrchestratorPhase, reason: string): PhaseTransitionRecord {
    if (!this.canTransition(to)) {
      throw new InvalidStateTransitionError(this.currentPhase, to);
    }
    const record: PhaseTransitionRecord = {
      from: this.currentPhase,
      to,
      reason,
      timestampMs: Date.now(),
    };
    this.currentPhase = to;
    this.history.push(record);
    return record;
  }

  reset(): void {
    this.currentPhase = "IDLE";
  }
}
