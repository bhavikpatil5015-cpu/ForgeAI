import { createHash } from "node:crypto";
import { readdir, readFile, stat } from "node:fs/promises";
import path from "node:path";
const IGNORED_DIRS = new Set([
    "node_modules",
    ".git",
    ".forgeide",
    "dist",
    "build",
    ".gradle",
    "__pycache__",
    ".venv",
]);
const SOURCE_EXTENSIONS = new Set([
    ".ts", ".tsx", ".js", ".jsx", ".mjs", ".py", ".kt", ".java", ".rs", ".go", ".sql", ".md", ".json",
]);
export class IncrementalMerkleIndex {
    entries = new Map();
    currentRootHash = "";
    get rootHash() {
        return this.currentRootHash;
    }
    getAllEntries() {
        return Array.from(this.entries.values());
    }
    async syncWorkspace(rootDir) {
        const discovered = await this.walkFiles(rootDir, rootDir);
        const seen = new Set();
        let added = 0;
        let modified = 0;
        let removed = 0;
        for (const relPath of discovered) {
            seen.add(relPath);
            const absPath = path.join(rootDir, relPath);
            const content = await readFile(absPath, "utf-8");
            const hash = sha256(content);
            const existing = this.entries.get(relPath);
            if (!existing) {
                this.entries.set(relPath, {
                    filePath: relPath,
                    sha256: hash,
                    symbols: extractSymbols(content),
                    chunks: chunkFile(relPath, content),
                });
                added++;
            }
            else if (existing.sha256 !== hash) {
                this.entries.set(relPath, {
                    filePath: relPath,
                    sha256: hash,
                    symbols: extractSymbols(content),
                    chunks: chunkFile(relPath, content),
                });
                modified++;
            }
        }
        for (const oldPath of Array.from(this.entries.keys())) {
            if (!seen.has(oldPath)) {
                this.entries.delete(oldPath);
                removed++;
            }
        }
        this.currentRootHash = this.computeRootHash();
        return {
            rootHash: this.currentRootHash,
            totalFiles: this.entries.size,
            added,
            modified,
            removed,
        };
    }
    computeRootHash() {
        const sorted = Array.from(this.entries.values()).sort((a, b) => a.filePath.localeCompare(b.filePath));
        const combined = sorted.map((e) => `${e.filePath}:${e.sha256}`).join("\n");
        return sha256(combined);
    }
    async walkFiles(rootDir, currentDir) {
        const out = [];
        const items = await readdir(currentDir, { withFileTypes: true });
        for (const item of items) {
            if (IGNORED_DIRS.has(item.name))
                continue;
            const fullPath = path.join(currentDir, item.name);
            if (item.isDirectory()) {
                out.push(...(await this.walkFiles(rootDir, fullPath)));
            }
            else if (item.isFile()) {
                const ext = path.extname(item.name).toLowerCase();
                if (!SOURCE_EXTENSIONS.has(ext))
                    continue;
                const info = await stat(fullPath);
                if (info.size <= 256 * 1024) {
                    out.push(path.relative(rootDir, fullPath));
                }
            }
        }
        return out;
    }
}
export function sha256(input) {
    return createHash("sha256").update(input, "utf-8").digest("hex");
}
export function extractSymbols(content) {
    const symbols = [];
    const lines = content.split("\n");
    const patterns = [
        { regex: /\b(?:export\s+)?(?:async\s+)?function\s+([A-Za-z0-9_]+)/, kind: "function" },
        { regex: /\b(?:export\s+)?class\s+([A-Za-z0-9_]+)/, kind: "class" },
        { regex: /\b(?:export\s+)?interface\s+([A-Za-z0-9_]+)/, kind: "interface" },
        { regex: /\b(?:export\s+)?type\s+([A-Za-z0-9_]+)\s*=/, kind: "type" },
        { regex: /^\s*(?:async\s+)?def\s+([A-Za-z0-9_]+)\s*\(/, kind: "function" },
        { regex: /\b(?:fun|suspend\s+fun)\s+([A-Za-z0-9_]+)/, kind: "function" },
    ];
    lines.forEach((line, idx) => {
        for (const { regex, kind } of patterns) {
            const m = regex.exec(line);
            if (m?.[1]) {
                symbols.push({ name: m[1], kind, line: idx + 1 });
                break;
            }
        }
    });
    return symbols;
}
export function chunkFile(filePath, content, linesPerChunk = 45) {
    const lines = content.split("\n");
    const chunks = [];
    for (let i = 0; i < lines.length; i += linesPerChunk) {
        const slice = lines.slice(i, i + linesPerChunk).join("\n");
        const estimatedTokens = Math.max(1, Math.ceil(slice.length / 4));
        chunks.push({
            id: `${filePath}:${i + 1}`,
            filePath,
            startLine: i + 1,
            endLine: Math.min(lines.length, i + linesPerChunk),
            text: slice,
            estimatedTokens,
        });
    }
    return chunks;
}
