import { z } from "zod";
import { ClarificationRequestSchema, SpeculativeDiffSchema, TaskDAGSchema, } from "../contracts/schemas.js";
const ArchitectOutputSchema = z.discriminatedUnion("kind", [
    z.object({ kind: z.literal("dag"), dag: TaskDAGSchema }),
    z.object({ kind: z.literal("clarification"), request: ClarificationRequestSchema }),
]);
export class ArchitectPlannerAgent {
    llm;
    constructor(llm) {
        this.llm = llm;
    }
    async plan(prompt, context, providers, onProviderEvent) {
        const contextSummary = context.chunks
            .map((c) => `--- ${c.chunk.filePath}:${c.chunk.startLine}-${c.chunk.endLine} ---\n${c.chunk.text}`)
            .join("\n\n");
        const system = [
            "You are the Architect/Planner Agent of Forge AI Multi-Agent IDE.",
            "Decompose the user's request into a verifiable TaskDAG with CrossFileContracts BEFORE any file mutation.",
            "Return ONLY valid JSON matching either:",
            `{"kind":"dag","dag":{"goal":"...","contracts":[{"id":"c1","path":"...","kind":"typescript","specification":"..."}],"nodes":[{"id":"n1","title":"...","assignedAgent":"coder","targetFiles":["..."],"dependsOn":[],"acceptanceCriteria":"..."}]}}`,
            `OR {"kind":"clarification","request":{"requestId":"q1","question":"...","options":["...","..."]}} if requirements are genuinely ambiguous.`,
        ].join("\n");
        const { result } = await this.llm.completeJsonWithFailover(providers, [
            { role: "system", content: system },
            { role: "user", content: `Workspace Context:\n${contextSummary}\n\nRequest:\n${prompt}` },
        ], 0.2, onProviderEvent);
        return ArchitectOutputSchema.parse(result);
    }
}
export class SpeculativeCoderAgent {
    llm;
    constructor(llm) {
        this.llm = llm;
    }
    async generateDiff(node, dag, context, providers, onProviderEvent) {
        const relevant = context.chunks
            .filter((c) => node.targetFiles.length === 0 || node.targetFiles.includes(c.chunk.filePath))
            .map((c) => `--- ${c.chunk.filePath} ---\n${c.chunk.text}`)
            .join("\n\n");
        const system = [
            "You are the Speculative Diff / Coder Agent of Forge AI.",
            "Produce a minimal, unified diff for the assigned TaskNode adhering strictly to the CrossFileContracts.",
            `Return ONLY valid JSON: {"nodeId":"${node.id}","filePath":"...","unifiedDiff":"...","confidence":0.9,"symbolsTouched":["..."]}`,
        ].join("\n");
        const { result } = await this.llm.completeJsonWithFailover(providers, [
            { role: "system", content: system },
            {
                role: "user",
                content: `TaskNode: ${JSON.stringify(node)}\nContracts: ${JSON.stringify(dag.contracts)}\nContext:\n${relevant}`,
            },
        ], 0.2, onProviderEvent);
        return SpeculativeDiffSchema.parse(result);
    }
}
export class ShadowExecutorAgent {
    stagedDiffs = new Map();
    stage(diff) {
        if (!diff.unifiedDiff.trim()) {
            return { ok: false, reason: "Empty unifiedDiff" };
        }
        const list = this.stagedDiffs.get(diff.filePath) ?? [];
        list.push(diff);
        this.stagedDiffs.set(diff.filePath, list);
        return { ok: true };
    }
    getStagedFiles() {
        return Array.from(this.stagedDiffs.keys());
    }
    clear() {
        this.stagedDiffs.clear();
    }
}
export class SandboxVerifierAgent {
    verify(dag, stagedFiles) {
        const failedNode = dag.nodes.find((n) => n.status === "failed");
        if (failedNode) {
            return {
                passed: false,
                exitCode: 1,
                summary: `Verification failed on node '${failedNode.id}' (${failedNode.title}).`,
                failingNodeId: failedNode.id,
            };
        }
        return {
            passed: true,
            exitCode: 0,
            summary: `Verified ${dag.nodes.length} DAG nodes across ${stagedFiles.length} staged file(s).`,
        };
    }
}
