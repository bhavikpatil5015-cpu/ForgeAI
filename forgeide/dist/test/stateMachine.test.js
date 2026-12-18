import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { ControlPlaneStateMachine, InvalidStateTransitionError } from "../src/orchestrator/stateMachine.js";
describe("ControlPlaneStateMachine", () => {
    it("transitions deterministically through planning, clarification, execution, and verification", () => {
        const fsm = new ControlPlaneStateMachine();
        assert.equal(fsm.phase, "IDLE");
        fsm.transition("INDEXING", "sync");
        fsm.transition("PLANNING", "plan");
        fsm.transition("AWAITING_CLARIFICATION", "ambiguous");
        fsm.transition("PLANNING", "resumed");
        fsm.transition("EXECUTING", "run dag");
        fsm.transition("VERIFYING", "verify");
        fsm.transition("COMPLETED", "done");
        assert.equal(fsm.phase, "COMPLETED");
        assert.equal(fsm.transitions.length, 7);
    });
    it("rejects invalid transitions", () => {
        const fsm = new ControlPlaneStateMachine();
        assert.throws(() => fsm.transition("VERIFYING", "skip"), InvalidStateTransitionError);
    });
});
