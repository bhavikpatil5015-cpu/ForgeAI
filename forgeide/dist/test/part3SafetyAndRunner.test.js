import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { once } from "node:events";
import { mkdtemp, readFile, rm, symlink, writeFile } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { PathTraversalError, resolveWorkspacePath } from "../src/security/pathGuard.js";
import { startControlPlaneServer } from "../src/server/wsServer.js";
import { SandboxedCommandRunner } from "../src/workspace/commandRunner.js";
import { PatchManager } from "../src/workspace/patchManager.js";
describe("Path-traversal guard", () => {
    it("blocks .. escapes, absolute paths, null bytes, and symlink escapes", async () => {
        const tmpRoot = await mkdtemp(path.join(os.tmpdir(), "forgeide-guard-"));
        const outsideDir = await mkdtemp(path.join(os.tmpdir(), "forgeide-outside-"));
        const outsideFile = path.join(outsideDir, "secret.txt");
        await writeFile(outsideFile, "top-secret", "utf-8");
        await writeFile(path.join(tmpRoot, "ok.txt"), "safe", "utf-8");
        await symlink(outsideFile, path.join(tmpRoot, "evil-link.txt"));
        try {
            const ok = await resolveWorkspacePath(tmpRoot, "ok.txt");
            assert.ok(ok.endsWith("ok.txt"));
            await assert.rejects(() => resolveWorkspacePath(tmpRoot, "../../etc/passwd"), (err) => err instanceof PathTraversalError && err.statusCode === 403);
            await assert.rejects(() => resolveWorkspacePath(tmpRoot, "/etc/passwd"), (err) => err instanceof PathTraversalError && err.statusCode === 403);
            await assert.rejects(() => resolveWorkspacePath(tmpRoot, "ok.txt\0.png"), (err) => err instanceof PathTraversalError && err.statusCode === 400);
            await assert.rejects(() => resolveWorkspacePath(tmpRoot, "evil-link.txt"), (err) => err instanceof PathTraversalError && err.statusCode === 403);
        }
        finally {
            await rm(tmpRoot, { recursive: true, force: true });
            await rm(outsideDir, { recursive: true, force: true });
        }
    });
    it("returns 400/403 from GET /api/file on traversal attempts", async () => {
        const tmpRoot = await mkdtemp(path.join(os.tmpdir(), "forgeide-http-"));
        await writeFile(path.join(tmpRoot, "hello.txt"), "world", "utf-8");
        const server = startControlPlaneServer(0, {
            workspaceRoot: tmpRoot,
            architectProviders: [],
            coderProviders: [],
        });
        try {
            if (!server.listening) {
                await once(server, "listening");
            }
            const { port } = server.address();
            const okRes = await fetch(`http://127.0.0.1:${port}/api/file?path=hello.txt`);
            assert.equal(okRes.status, 200);
            const okBody = (await okRes.json());
            assert.equal(okBody.content, "world");
            const traversalRes = await fetch(`http://127.0.0.1:${port}/api/file?path=../../etc/passwd`);
            assert.ok(traversalRes.status === 400 || traversalRes.status === 403);
            const absRes = await fetch(`http://127.0.0.1:${port}/api/file?path=/etc/passwd`);
            assert.ok(absRes.status === 400 || absRes.status === 403);
            const emptyRes = await fetch(`http://127.0.0.1:${port}/api/file?path=`);
            assert.equal(emptyRes.status, 400);
        }
        finally {
            await new Promise((resolve) => server.close(() => resolve()));
            await rm(tmpRoot, { recursive: true, force: true });
        }
    });
});
describe("PatchManager apply & rollback", () => {
    it("applies approved unified diff and rolls back to exact original bytes", async () => {
        const tmpRoot = await mkdtemp(path.join(os.tmpdir(), "forgeide-patch-"));
        const targetFile = path.join(tmpRoot, "src.ts");
        const originalContent = "export const a = 1;\nexport const b = 2;\n";
        await writeFile(targetFile, originalContent, "utf-8");
        const manager = new PatchManager();
        try {
            const applied = await manager.applyApprovedDiff(tmpRoot, {
                nodeId: "n1",
                filePath: "src.ts",
                unifiedDiff: [
                    "--- a/src.ts",
                    "+++ b/src.ts",
                    "@@ -1,2 +1,2 @@",
                    " export const a = 1;",
                    "-export const b = 2;",
                    "+export const b = 42;",
                ].join("\n"),
                confidence: 0.95,
                symbolsTouched: ["b"],
            });
            assert.equal(applied.canRollback, true);
            assert.deepEqual(applied.changedFiles, ["src.ts"]);
            const updatedContent = await readFile(targetFile, "utf-8");
            assert.equal(updatedContent, "export const a = 1;\nexport const b = 42;\n");
            const rolled = await manager.rollbackLastChange(tmpRoot);
            assert.equal(rolled.checkpointId, applied.checkpointId);
            assert.equal(rolled.canRollback, false);
            const restoredContent = await readFile(targetFile, "utf-8");
            assert.equal(restoredContent, originalContent);
        }
        finally {
            await rm(tmpRoot, { recursive: true, force: true });
        }
    });
});
describe("SandboxedCommandRunner", () => {
    it("streams real output, captures non-zero exit codes, and enforces timeout", async () => {
        const tmpRoot = await mkdtemp(path.join(os.tmpdir(), "forgeide-cmd-"));
        const runner = new SandboxedCommandRunner();
        try {
            const chunks = [];
            const okRes = await runner.run(tmpRoot, { command: "node", args: ["-e", "console.log('forge-ok')"] }, { onOutput: (_stream, chunk) => chunks.push(chunk) });
            assert.equal(okRes.passed, true);
            assert.equal(okRes.exitCode, 0);
            assert.ok(chunks.join("").includes("forge-ok"));
            const failRes = await runner.run(tmpRoot, {
                command: "node",
                args: ["-e", "console.error('boom'); process.exit(3)"],
            });
            assert.equal(failRes.passed, false);
            assert.equal(failRes.exitCode, 3);
            assert.ok(failRes.stderr.includes("boom"));
            const timeoutRes = await runner.run(tmpRoot, { command: "node", args: ["-e", "setTimeout(() => {}, 5000)"] }, { timeoutMs: 120 });
            assert.equal(timeoutRes.passed, false);
            assert.equal(timeoutRes.timedOut, true);
        }
        finally {
            await rm(tmpRoot, { recursive: true, force: true });
        }
    });
});
