export class DagValidationError extends Error {
    constructor(message) {
        super(message);
        this.name = "DagValidationError";
    }
}
export class DagScheduler {
    nodesById = new Map();
    maxRetries;
    constructor(dag, maxRetries = 1) {
        this.maxRetries = maxRetries;
        for (const node of dag.nodes) {
            if (this.nodesById.has(node.id)) {
                throw new DagValidationError(`Duplicate TaskNode ID: '${node.id}'`);
            }
            this.nodesById.set(node.id, { ...node });
        }
        this.validateAcyclic();
    }
    validateAcyclic() {
        const inDegree = new Map();
        const dependents = new Map();
        for (const [id, node] of this.nodesById) {
            inDegree.set(id, 0);
            dependents.set(id, []);
            for (const dep of node.dependsOn) {
                if (!this.nodesById.has(dep)) {
                    throw new DagValidationError(`Node '${id}' depends on missing node '${dep}'`);
                }
                if (dep === id) {
                    throw new DagValidationError(`Node '${id}' cannot depend on itself`);
                }
            }
        }
        for (const [id, node] of this.nodesById) {
            inDegree.set(id, node.dependsOn.length);
            for (const dep of node.dependsOn) {
                dependents.get(dep).push(id);
            }
        }
        const queue = [];
        for (const [id, deg] of inDegree) {
            if (deg === 0)
                queue.push(id);
        }
        let visited = 0;
        while (queue.length > 0) {
            const current = queue.shift();
            visited++;
            for (const next of dependents.get(current)) {
                const nextDeg = (inDegree.get(next) ?? 0) - 1;
                inDegree.set(next, nextDeg);
                if (nextDeg === 0)
                    queue.push(next);
            }
        }
        if (visited !== this.nodesById.size) {
            throw new DagValidationError("Cycle detected in TaskDAG");
        }
    }
    getAllNodes() {
        return Array.from(this.nodesById.values());
    }
    getReadyNodes() {
        const ready = [];
        for (const node of this.nodesById.values()) {
            if (node.status !== "pending")
                continue;
            const depsPassed = node.dependsOn.every((depId) => this.nodesById.get(depId)?.status === "passed");
            if (depsPassed)
                ready.push(node);
        }
        return ready;
    }
    markRunning(nodeId) {
        const node = this.requireNode(nodeId);
        node.status = "running";
        return { ...node };
    }
    markPassed(nodeId) {
        const node = this.requireNode(nodeId);
        node.status = "passed";
        return { ...node };
    }
    markFailed(nodeId) {
        const node = this.requireNode(nodeId);
        if (node.retries < this.maxRetries) {
            node.retries += 1;
            node.status = "pending";
            return { node: { ...node }, canRetry: true };
        }
        node.status = "failed";
        return { node: { ...node }, canRetry: false };
    }
    isComplete() {
        for (const node of this.nodesById.values()) {
            if (node.status === "pending" || node.status === "running")
                return false;
        }
        return true;
    }
    hasFailures() {
        for (const node of this.nodesById.values()) {
            if (node.status === "failed")
                return true;
        }
        return false;
    }
    requireNode(nodeId) {
        const node = this.nodesById.get(nodeId);
        if (!node)
            throw new DagValidationError(`Unknown TaskNode '${nodeId}'`);
        return node;
    }
}
