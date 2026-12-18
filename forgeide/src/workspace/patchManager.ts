import { execFile } from "node:child_process";
import { mkdir, readFile, rm, unlink, writeFile } from "node:fs/promises";
import path from "node:path";
import { promisify } from "node:util";
import { SpeculativeDiff } from "../contracts/schemas.js";
import { resolveWorkspacePath } from "../security/pathGuard.js";

const execFileAsync = promisify(execFile);

interface UnifiedHunk {
  oldStart: number;
  oldCount: number;
  newStart: number;
  newCount: number;
  lines: string[];
}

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

function parseUnifiedDiff(unifiedDiff: string): {
  isDelete: boolean;
  hunks: UnifiedHunk[];
} {
  const rawLines = unifiedDiff.replace(/\r\n/g, "\n").split("\n");
  let isDelete = false;
  const hunks: UnifiedHunk[] = [];
  let current: UnifiedHunk | null = null;

  for (const line of rawLines) {
    if (line.startsWith("+++ /dev/null")) {
      isDelete = true;
      continue;
    }
    if (line.startsWith("--- ") || line.startsWith("+++ ") || line.startsWith("diff --git") || line.startsWith("index ")) {
      continue;
    }

    const hunkMatch = /^@@\s+-(\d+)(?:,(\d+))?\s+\+(\d+)(?:,(\d+))?\s+@@/.exec(line);
    if (hunkMatch) {
      if (current) hunks.push(current);
      current = {
        oldStart: Number(hunkMatch[1]),
        oldCount: hunkMatch[2] !== undefined ? Number(hunkMatch[2]) : 1,
        newStart: Number(hunkMatch[3]),
        newCount: hunkMatch[4] !== undefined ? Number(hunkMatch[4]) : 1,
        lines: [],
      };
      continue;
    }

    if (current) {
      if (line.startsWith(" ") || line.startsWith("+") || line.startsWith("-")) {
        current.lines.push(line);
      } else if (line === "\\ No newline at end of file") {
        // Ignore git no-newline marker
      }
    }
  }

  if (current) hunks.push(current);
  return { isDelete, hunks };
}

function matchHunkAt(fileLines: string[], expectedOld: string[], startIndex: number): boolean {
  if (startIndex < 0 || startIndex + expectedOld.length > fileLines.length) {
    return false;
  }
  for (let i = 0; i < expectedOld.length; i++) {
    if (fileLines[startIndex + i] !== expectedOld[i]) {
      return false;
    }
  }
  return true;
}

function applyHunksToContent(originalText: string, hunks: UnifiedHunk[]): string {
  if (hunks.length === 0) {
    throw new Error("Unified diff contains no valid @@ hunks");
  }

  const hadTrailingNewline = originalText.endsWith("\n");
  const lines = originalText === "" ? [] : originalText.replace(/\r\n/g, "\n").split("\n");
  if (hadTrailingNewline && lines.length > 0 && lines[lines.length - 1] === "") {
    lines.pop();
  }

  let offset = 0;
  for (const hunk of hunks) {
    const expectedOld: string[] = [];
    const replacementNew: string[] = [];

    for (const l of hunk.lines) {
      const prefix = l[0];
      const body = l.slice(1);
      if (prefix === " ") {
        expectedOld.push(body);
        replacementNew.push(body);
      } else if (prefix === "-") {
        expectedOld.push(body);
      } else if (prefix === "+") {
        replacementNew.push(body);
      }
    }

    if (hunk.oldStart === 0 && expectedOld.length === 0) {
      // Pure addition to empty/new file
      lines.splice(0, 0, ...replacementNew);
      offset += replacementNew.length;
      continue;
    }

    const preferredIdx = Math.max(0, hunk.oldStart - 1 + offset);
    let matchIdx = -1;

    if (matchHunkAt(lines, expectedOld, preferredIdx)) {
      matchIdx = preferredIdx;
    } else {
      // Search outward for moved lines
      for (let delta = 1; delta <= lines.length; delta++) {
        if (matchHunkAt(lines, expectedOld, preferredIdx - delta)) {
          matchIdx = preferredIdx - delta;
          break;
        }
        if (matchHunkAt(lines, expectedOld, preferredIdx + delta)) {
          matchIdx = preferredIdx + delta;
          break;
        }
      }
    }

    if (matchIdx === -1) {
      throw new Error(`Hunk failed to match context at line ${hunk.oldStart}`);
    }

    lines.splice(matchIdx, expectedOld.length, ...replacementNew);
    offset += replacementNew.length - expectedOld.length;
  }

  return lines.join("\n") + (lines.length > 0 ? "\n" : "");
}

async function detectGitHead(workspaceRoot: string): Promise<{ isGitRepo: boolean; gitHead?: string }> {
  try {
    const { stdout } = await execFileAsync("git", ["rev-parse", "--verify", "HEAD"], {
      cwd: workspaceRoot,
    });
    return { isGitRepo: true, gitHead: stdout.trim() };
  } catch {
    return { isGitRepo: false };
  }
}

export class PatchManager {
  private readonly checkpoints: CheckpointRecord[] = [];

  hasRollback(): boolean {
    return this.checkpoints.length > 0;
  }

  async applyApprovedDiff(workspaceRoot: string, diff: SpeculativeDiff): Promise<ApplyDiffResult> {
    const resolvedTarget = await resolveWorkspacePath(workspaceRoot, diff.filePath);

    let existed = false;
    let originalBytes: Buffer | null = null;
    try {
      originalBytes = await readFile(resolvedTarget);
      existed = true;
    } catch (err) {
      if ((err as NodeJS.ErrnoException).code !== "ENOENT") {
        throw err;
      }
    }

    const { isDelete, hunks } = parseUnifiedDiff(diff.unifiedDiff);
    const originalText = originalBytes ? originalBytes.toString("utf-8") : "";
    const nextText = isDelete ? null : applyHunksToContent(originalText, hunks);

    const checkpointId = `chk-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
    const backupDir = path.join(path.resolve(workspaceRoot), ".forgeide", "backups", checkpointId);
    await mkdir(backupDir, { recursive: true });

    if (originalBytes !== null) {
      const backupFilePath = path.join(backupDir, "0.bak");
      await writeFile(backupFilePath, originalBytes);
    }
    await writeFile(
      path.join(backupDir, "manifest.json"),
      JSON.stringify({ checkpointId, filePath: diff.filePath, existed }, null, 2),
      "utf-8"
    );

    const gitInfo = await detectGitHead(workspaceRoot);
    this.checkpoints.push({
      checkpointId,
      createdAt: new Date().toISOString(),
      isGitRepo: gitInfo.isGitRepo,
      gitHead: gitInfo.gitHead,
      files: [{ filePath: diff.filePath, existed, originalBytes }],
      backupDir,
    });

    if (isDelete) {
      if (existed) {
        await unlink(resolvedTarget);
      }
    } else if (nextText !== null) {
      await mkdir(path.dirname(resolvedTarget), { recursive: true });
      await writeFile(resolvedTarget, nextText, "utf-8");
    }

    return {
      checkpointId,
      changedFiles: [diff.filePath],
      isGitRepo: gitInfo.isGitRepo,
      gitHead: gitInfo.gitHead,
      canRollback: this.hasRollback(),
    };
  }

  async rollbackLastChange(workspaceRoot: string): Promise<RollbackResult> {
    const checkpoint = this.checkpoints.pop();
    if (!checkpoint) {
      throw new Error("No applied changes available to roll back");
    }

    const restoredFiles: string[] = [];
    for (const entry of checkpoint.files) {
      const resolvedTarget = await resolveWorkspacePath(workspaceRoot, entry.filePath);
      if (entry.existed && entry.originalBytes !== null) {
        await mkdir(path.dirname(resolvedTarget), { recursive: true });
        await writeFile(resolvedTarget, entry.originalBytes);
      } else {
        await rm(resolvedTarget, { force: true });
      }
      restoredFiles.push(entry.filePath);
    }

    await rm(checkpoint.backupDir, { recursive: true, force: true });

    return {
      checkpointId: checkpoint.checkpointId,
      restoredFiles,
      canRollback: this.hasRollback(),
    };
  }
}
