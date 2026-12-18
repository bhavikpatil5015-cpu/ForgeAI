export interface IndexedSymbol {
    name: string;
    kind: "function" | "class" | "interface" | "type";
    line: number;
}
export interface FileChunk {
    id: string;
    filePath: string;
    startLine: number;
    endLine: number;
    text: string;
    estimatedTokens: number;
}
export interface MerkleFileEntry {
    filePath: string;
    sha256: string;
    symbols: IndexedSymbol[];
    chunks: FileChunk[];
}
export interface MerkleDiffSummary {
    rootHash: string;
    totalFiles: number;
    added: number;
    modified: number;
    removed: number;
}
export declare class IncrementalMerkleIndex {
    private readonly entries;
    private currentRootHash;
    get rootHash(): string;
    getAllEntries(): MerkleFileEntry[];
    syncWorkspace(rootDir: string): Promise<MerkleDiffSummary>;
    private computeRootHash;
    private walkFiles;
}
export declare function sha256(input: string): string;
export declare function extractSymbols(content: string): IndexedSymbol[];
export declare function chunkFile(filePath: string, content: string, linesPerChunk?: number): FileChunk[];
