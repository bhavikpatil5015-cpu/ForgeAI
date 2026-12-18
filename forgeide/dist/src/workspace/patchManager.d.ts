import { SpeculativeDiff } from "../contracts/schemas.js";
export interface FileBackupEntry {
    filePath: string;
    existed: boolean;
    originalBytes: Buffer | null;
}
export interface CheckpointRecord {
    checkpointId: string;
    createdAt: string;
    isGitRepo: boolean;
    gitHead?: string;
    files: FileBackupEntry[];
    backupDir: string;
}
export interface ApplyDiffResult {
    checkpointId: string;
    changedFiles: string[];
    isGitRepo: boolean;
    gitHead?: string;
    canRollback: boolean;
}
export interface RollbackResult {
    checkpointId: string;
    restoredFiles: string[];
    canRollback: boolean;
}
export declare class PatchManager {
    private readonly checkpoints;
    hasRollback(): boolean;
    applyApprovedDiff(workspaceRoot: string, diff: SpeculativeDiff): Promise<ApplyDiffResult>;
    rollbackLastChange(workspaceRoot: string): Promise<RollbackResult>;
}
