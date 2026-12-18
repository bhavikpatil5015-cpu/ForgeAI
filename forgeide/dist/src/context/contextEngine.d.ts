import { MerkleDiffSummary } from "./merkleIndex.js";
import { RetrievedChunk } from "./vectorStore.js";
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
export declare class SemanticContextEngine {
    private readonly merkle;
    private readonly vectors;
    getIndexedFiles(): IndexedFileSummary[];
    indexWorkspace(rootDir: string): Promise<MerkleDiffSummary>;
    retrieve(query: string, tokenBudget?: number): ContextRetrievalResult;
}
