export declare class PathTraversalError extends Error {
    readonly statusCode: 400 | 403;
    constructor(message: string, statusCode?: 400 | 403);
}
/**
 * Resolves a user-supplied relative path strictly inside `workspaceRoot`.
 * Rejects null bytes, absolute paths, `..` traversal, and symlink escapes.
 */
export declare function resolveWorkspacePath(workspaceRoot: string, userPath: string): Promise<string>;
