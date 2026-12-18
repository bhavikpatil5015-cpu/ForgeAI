import { IncrementalMerkleIndex } from "./merkleIndex.js";
import { SemanticVectorStore } from "./vectorStore.js";
export class SemanticContextEngine {
    merkle = new IncrementalMerkleIndex();
    vectors = new SemanticVectorStore();
    getIndexedFiles() {
        return this.merkle
            .getAllEntries()
            .map((e) => ({
            filePath: e.filePath,
            sha256: e.sha256.slice(0, 12),
            symbolsCount: e.symbols.length,
            chunksCount: e.chunks.length,
        }))
            .sort((a, b) => a.filePath.localeCompare(b.filePath));
    }
    async indexWorkspace(rootDir) {
        const diff = await this.merkle.syncWorkspace(rootDir);
        if (diff.added > 0 || diff.modified > 0 || diff.removed > 0) {
            this.vectors.clear();
            for (const entry of this.merkle.getAllEntries()) {
                for (const chunk of entry.chunks) {
                    const chunkSymbols = entry.symbols.filter((s) => s.line >= chunk.startLine && s.line <= chunk.endLine);
                    this.vectors.upsert(chunk, chunkSymbols);
                }
            }
        }
        return diff;
    }
    retrieve(query, tokenBudget = 3000) {
        const t0 = performance.now();
        const { results, tokensUsed } = this.vectors.search(query, tokenBudget);
        const latencyMs = Math.max(1, Math.round(performance.now() - t0));
        return {
            filesIndexed: this.merkle.getAllEntries().length,
            chunksSelected: results.length,
            tokensUsed,
            latencyMs,
            chunks: results,
        };
    }
}
