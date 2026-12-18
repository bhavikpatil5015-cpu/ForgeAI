import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { mkdtemp, rm, writeFile } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { SemanticContextEngine } from "../src/context/contextEngine.js";
describe("SemanticContextEngine", () => {
    it("incrementally indexes Merkle tree and retrieves relevant chunks within token budget", async () => {
        const dir = await mkdtemp(path.join(os.tmpdir(), "forge-ide-test-"));
        try {
            await writeFile(path.join(dir, "authService.ts"), "export function verifyJwtToken(token: string): boolean { return token.length > 10; }\n", "utf-8");
            await writeFile(path.join(dir, "mathUtils.ts"), "export function addNumbers(a: number, b: number): number { return a + b; }\n", "utf-8");
            const engine = new SemanticContextEngine();
            const first = await engine.indexWorkspace(dir);
            assert.equal(first.added, 2);
            assert.equal(first.totalFiles, 2);
            // Second sync with no changes should report 0 modified
            const second = await engine.indexWorkspace(dir);
            assert.equal(second.added, 0);
            assert.equal(second.modified, 0);
            const retrieved = engine.retrieve("verifyJwtToken auth", 500);
            assert.ok(retrieved.chunksSelected >= 1);
            assert.ok(retrieved.tokensUsed <= 500);
            assert.equal(retrieved.chunks[0].chunk.filePath, "authService.ts");
        }
        finally {
            await rm(dir, { recursive: true, force: true });
        }
    });
});
