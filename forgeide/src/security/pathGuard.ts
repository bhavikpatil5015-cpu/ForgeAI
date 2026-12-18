import { lstat, realpath } from "node:fs/promises";
import path from "node:path";

export class PathTraversalError extends Error {
  constructor(
    message: string,
    public readonly statusCode: 400 | 403 = 403
  ) {
    super(message);
    this.name = "PathTraversalError";
  }
}

function isWithinRoot(rootReal: string, targetPath: string): boolean {
  return targetPath === rootReal || targetPath.startsWith(rootReal + path.sep);
}

/**
 * Resolves a user-supplied relative path strictly inside `workspaceRoot`.
 * Rejects null bytes, absolute paths, `..` traversal, and symlink escapes.
 */
export async function resolveWorkspacePath(
  workspaceRoot: string,
  userPath: string
): Promise<string> {
  if (!userPath || !userPath.trim()) {
    throw new PathTraversalError("Path must not be empty", 400);
  }
  if (userPath.includes("\0")) {
    throw new PathTraversalError("Null byte in path is not allowed", 400);
  }
  if (path.isAbsolute(userPath)) {
    throw new PathTraversalError("Absolute paths are not allowed", 403);
  }

  const rootResolved = path.resolve(workspaceRoot);
  const rootReal = await realpath(rootResolved);
  const candidate = path.resolve(rootReal, userPath);

  if (!isWithinRoot(rootReal, candidate)) {
    throw new PathTraversalError("Path escapes workspace root", 403);
  }

  // Verify the target itself (if it exists) or its deepest existing ancestor does not escape via symlink.
  let probe = candidate;
  while (true) {
    try {
      await lstat(probe);
      const realProbe = await realpath(probe);
      if (!isWithinRoot(rootReal, realProbe)) {
        throw new PathTraversalError("Symlink escapes workspace root", 403);
      }
      if (probe === candidate) {
        return realProbe;
      }
      const remainder = path.relative(probe, candidate);
      const finalPath = path.resolve(realProbe, remainder);
      if (!isWithinRoot(rootReal, finalPath)) {
        throw new PathTraversalError("Resolved path escapes workspace root", 403);
      }
      return finalPath;
    } catch (err) {
      if (err instanceof PathTraversalError) throw err;
      const code = (err as NodeJS.ErrnoException).code;
      if (code !== "ENOENT") {
        throw new PathTraversalError("Unable to validate workspace path", 403);
      }
      const parent = path.dirname(probe);
      if (parent === probe) {
        throw new PathTraversalError("Path escapes workspace root", 403);
      }
      probe = parent;
    }
  }
}
