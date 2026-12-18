import { FileChunk, IndexedSymbol } from "./merkleIndex.js";
export interface RetrievedChunk {
    chunk: FileChunk;
    score: number;
    matchedSymbols: string[];
}
export declare class SemanticVectorStore {
    private readonly entries;
    clear(): void;
    upsert(chunk: FileChunk, symbols: IndexedSymbol[]): void;
    search(query: string, tokenBudget: number, topK?: number): {
        results: RetrievedChunk[];
        tokensUsed: number;
    };
}
