import { IncrementalMerkleIndex, MerkleDiffSummary } from "./merkleIndex.js";
import { RetrievedChunk, SemanticVectorStore } from "./vectorStore.js";

export interface ContextRetrievalResult {
  filesIndexed: number;
  chunksSelected: number;
  tokensUsed: number;
  latencyMs: number;
  chunks: RetrievedChunk[];
}

export interface IndexedFileSummary {
  filePath: string;
  sha256: string;
  symbolsCount: number;
  chunksCount: number;
}

export class SemanticContextEngine {
  private readonly merkle = new IncrementalMerkleIndex();
  private readonly vectors = new SemanticVectorStore();

  getIndexedFiles(): IndexedFileSummary[] {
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

  async indexWorkspace(rootDir: string): Promise<MerkleDiffSummary> {
    const diff = await this.merkle.syncWorkspace(rootDir);
    if (diff.added > 0 || diff.modified > 0 || diff.removed > 0) {
      this.vectors.clear();
      for (const entry of this.merkle.getAllEntries()) {
        for (const chunk of entry.chunks) {
          const chunkSymbols = entry.symbols.filter(
            (s) => s.line >= chunk.startLine && s.line <= chunk.endLine
          );
          this.vectors.upsert(chunk, chunkSymbols);
        }
      }
    }
    return diff;
  }

  retrieve(query: string, tokenBudget = 3000): ContextRetrievalResult {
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
