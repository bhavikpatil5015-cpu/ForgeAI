export type VerificationPreset = "auto" | "pnpm_test" | "npm_test" | "tsc_check";
export interface CommandSpec {
    command: string;
    args: string[];
}
export interface CommandRunOptions {
    timeoutMs?: number;
    maxOutputBytes?: number;
    signal?: AbortSignal;
    onOutput?: (stream: "stdout" | "stderr", chunk: string) => void;
}
export interface CommandRunResult {
    commandLabel: string;
    exitCode: number;
    passed: boolean;
    durationMs: number;
    timedOut: boolean;
    cancelled: boolean;
    stdout: string;
    stderr: string;
}
export declare function resolvePresetCommand(workspaceRoot: string, preset: VerificationPreset): Promise<CommandSpec>;
export declare class SandboxedCommandRunner {
    runPreset(workspaceRoot: string, preset: VerificationPreset, options?: CommandRunOptions): Promise<CommandRunResult>;
    run(workspaceRoot: string, spec: CommandSpec, options?: CommandRunOptions): Promise<CommandRunResult>;
}
