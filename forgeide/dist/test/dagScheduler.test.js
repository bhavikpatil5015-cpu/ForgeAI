import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { DagScheduler, DagValidationError } from "../src/orchestrator/dagScheduler.js";
describe("DagScheduler", () => {
    it("schedules independent nodes in parallel and unlocks dependents", () => {
        const dag = {
            goal: "Build auth",
            contracts: [],
            nodes: [
                { id: "n1", title: "Schema", assignedAgent: "coder", targetFiles: ["schema.ts"], dependsOn: [], acceptanceCriteria: "compiles", status: "pending", retries: 0 },
                { id: "n2", title: "Utils", assignedAgent: "coder", targetFiles: ["utils.ts"], dependsOn: [], acceptanceCriteria: "compiles", status: "pending", retries: 0 },
                { id: "n3", title: "Route", assignedAgent: "coder", targetFiles: ["route.ts"], dependsOn: ["n1", "n2"], acceptanceCriteria: "passes tests", status: "pending", retries: 0 },
            ],
        };
        const scheduler = new DagScheduler(dag, 1);
        assert.deepEqual(scheduler.getReadyNodes().map((n) => n.id), ["n1", "n2"]);
        scheduler.markRunning("n1");
        scheduler.markPassed("n1");
        assert.deepEqual(scheduler.getReadyNodes().map((n) => n.id), ["n2"]);
        scheduler.markRunning("n2");
        scheduler.markPassed("n2");
        assert.deepEqual(scheduler.getReadyNodes().map((n) => n.id), ["n3"]);
    });
    it("rejects cyclic DAGs", () => {
        const cyclic = {
            goal: "Cycle",
            contracts: [],
            nodes: [
                { id: "a", title: "A", assignedAgent: "coder", targetFiles: [], dependsOn: ["b"], acceptanceCriteria: "ok", status: "pending", retries: 0 },
                { id: "b", title: "B", assignedAgent: "coder", targetFiles: [], dependsOn: ["a"], acceptanceCriteria: "ok", status: "pending", retries: 0 },
            ],
        };
        assert.throws(() => new DagScheduler(cyclic), DagValidationError);
    });
    it("retries once before marking node failed", () => {
        const dag = {
            goal: "Retry",
            contracts: [],
            nodes: [
                { id: "n1", title: "Fix", assignedAgent: "coder", targetFiles: [], dependsOn: [], acceptanceCriteria: "ok", status: "pending", retries: 0 },
            ],
        };
        const scheduler = new DagScheduler(dag, 1);
        const first = scheduler.markFailed("n1");
        assert.equal(first.canRetry, true);
        assert.equal(first.node.status, "pending");
        const second = scheduler.markFailed("n1");
        assert.equal(second.canRetry, false);
        assert.equal(second.node.status, "failed");
    });
});
