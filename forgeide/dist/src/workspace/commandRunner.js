import { spawn } from "node:child_process";
import { access, realpath } from "node:fs/promises";
import path from "node:path";
const ALLOWED_COMMANDS = new Set([
    "pnpm",
    "npm",
    "npx",
    "node",
    "tsc",
    "pytest",
    "cargo",
    "go",
]);
async function fileExists(filePath) {
    try {
        await access(filePath);
        return true;
    }
    catch {
        return false;
    }
}
export async function resolvePresetCommand(workspaceRoot, preset) {
    switch (preset) {
        case "pnpm_test":
            return { command: "pnpm", args: ["test"] };
        case "npm_test":
            return { command: "npm", args: ["test"] };
        case "tsc_check":
            return { command: "npx", args: ["tsc", "--noEmit"] };
        case "auto": {
            if (await fileExists(path.join(workspaceRoot, "pnpm-lock.yaml"))) {
                return { command: "pnpm", args: ["test"] };
            }
            if (await fileExists(path.join(workspaceRoot, "package-lock.json"))) {
                return { command: "npm", args: ["test"] };
            }
            if (await fileExists(path.join(workspaceRoot, "package.json"))) {
                return { command: "pnpm", args: ["test"] };
            }
            if (await fileExists(path.join(workspaceRoot, "tsconfig.json"))) {
                return { command: "npx", args: ["tsc", "--noEmit"] };
            }
            return { command: "npm", args: ["test"] };
        }
    }
}
export class SandboxedCommandRunner {
    async runPreset(workspaceRoot, preset, options = {}) {
        const spec = await resolvePresetCommand(workspaceRoot, preset);
        return this.run(workspaceRoot, spec, options);
    }
    async run(workspaceRoot, spec, options = {}) {
        const baseCmd = path.basename(spec.command);
        if (!ALLOWED_COMMANDS.has(baseCmd)) {
            throw new Error(`Command '${spec.command}' is not in the verification allowlist`);
        }
        const cwd = await realpath(path.resolve(workspaceRoot));
        const timeoutMs = options.timeoutMs ?? 60_000;
        const maxOutputBytes = options.maxOutputBytes ?? 256 * 1024;
        const commandLabel = `${spec.command} ${spec.args.join(" ")}`.trim();
        const t0 = performance.now();
        let stdout = "";
        let stderr = "";
        let totalBytes = 0;
        let truncated = false;
        let timedOut = false;
        let cancelled = false;
        return new Promise((resolve, reject) => {
            const child = spawn(spec.command, spec.args, {
                cwd,
                shell: false,
                env: { ...process.env },
            });
            const killChild = () => {
                if (!child.killed) {
                    child.kill("SIGTERM");
                    setTimeout(() => {
                        if (!child.killed)
                            child.kill("SIGKILL");
                    }, 1000).unref();
                }
            };
            const timer = setTimeout(() => {
                timedOut = true;
                killChild();
            }, timeoutMs);
            const onAbort = () => {
                cancelled = true;
                killChild();
            };
            if (options.signal) {
                if (options.signal.aborted) {
                    onAbort();
                }
                else {
                    options.signal.addEventListener("abort", onAbort, { once: true });
                }
            }
            const appendChunk = (stream, buf) => {
                if (truncated)
                    return;
                const remaining = maxOutputBytes - totalBytes;
                if (remaining <= 0) {
                    truncated = true;
                    const notice = "\n[output truncated at cap]\n";
                    stderr += notice;
                    options.onOutput?.("stderr", notice);
                    return;
                }
                const slice = buf.length > remaining ? buf.subarray(0, remaining) : buf;
                totalBytes += slice.length;
                const text = slice.toString("utf-8");
                if (stream === "stdout")
                    stdout += text;
                else
                    stderr += text;
                options.onOutput?.(stream, text);
                if (buf.length > remaining) {
                    truncated = true;
                    const notice = "\n[output truncated at cap]\n";
                    stderr += notice;
                    options.onOutput?.("stderr", notice);
                }
            };
            child.stdout.on("data", (chunk) => appendChunk("stdout", chunk));
            child.stderr.on("data", (chunk) => appendChunk("stderr", chunk));
            child.on("error", (err) => {
                clearTimeout(timer);
                options.signal?.removeEventListener("abort", onAbort);
                reject(err);
            });
            child.on("close", (code) => {
                clearTimeout(timer);
                options.signal?.removeEventListener("abort", onAbort);
                const durationMs = Math.max(1, Math.round(performance.now() - t0));
                const exitCode = code ?? (timedOut || cancelled ? 1 : 0);
                resolve({
                    commandLabel,
                    exitCode,
                    passed: !timedOut && !cancelled && exitCode === 0,
                    durationMs,
                    timedOut,
                    cancelled,
                    stdout,
                    stderr,
                });
            });
        });
    }
}
