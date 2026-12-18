import { FileChunk, IndexedSymbol } from "./merkleIndex.js";

interface VectorEntry {
  chunk: FileChunk;
  symbols: IndexedSymbol[];
  normVector: Map<string, number>;
}

export interface RetrievedChunk {
  chunk: FileChunk;
  score: number;
  matchedSymbols: string[];
}

export class SemanticVectorStore {
  private readonly entries = new Map<string, VectorEntry>();

  clear(): void {
    this.entries.clear();
  }

  upsert(chunk: FileChunk, symbols: IndexedSymbol[]): void {
    const symbolText = symbols.map((s) => s.name).join(" ");
    const combined = `${chunk.filePath} ${symbolText} ${chunk.text}`;
    this.entries.set(chunk.id, {
      chunk,
      symbols,
      normVector: toNormalizedTrigrams(combined),
    });
  }

  search(query: string, tokenBudget: number, topK = 12): {
    results: RetrievedChunk[];
    tokensUsed: number;
  } {
    const queryVec = toNormalizedTrigrams(query);
    const queryTerms = query
      .toLowerCase()
      .split(/[^a-z0-9_]+/)
      .filter((t) => t.length >= 2);

    const scored: RetrievedChunk[] = [];
    for (const entry of this.entries.values()) {
      let score = cosineSimilarity(queryVec, entry.normVector);
      const matchedSymbols = entry.symbols
        .filter((s) => queryTerms.some((term) => s.name.toLowerCase().includes(term)))
        .map((s) => s.name);

      if (matchedSymbols.length > 0) {
        score += 0.25 * Math.min(3, matchedSymbols.length);
      }
      if (score > 0.02) {
        scored.push({ chunk: entry.chunk, score, matchedSymbols });
      }
    }

    scored.sort((a, b) => b.score - a.score);

    const selected: RetrievedChunk[] = [];
    let tokensUsed = 0;
    for (const item of scored.slice(0, topK)) {
      if (tokensUsed + item.chunk.estimatedTokens > tokenBudget) continue;
      selected.push(item);
      tokensUsed += item.chunk.estimatedTokens;
    }

    return { results: selected, tokensUsed };
  }
}

function toNormalizedTrigrams(text: string): Map<string, number> {
  const counts = new Map<string, number>();
  const clean = text.toLowerCase().replace(/\s+/g, " ").trim();
  if (clean.length < 3) {
    if (clean.length > 0) counts.set(clean, 1);
    return counts;
  }
  for (let i = 0; i <= clean.length - 3; i++) {
    const tri = clean.slice(i, i + 3);
    counts.set(tri, (counts.get(tri) ?? 0) + 1);
  }
  let magSq = 0;
  for (const v of counts.values()) magSq += v * v;
  const mag = Math.sqrt(magSq) || 1;
  for (const [k, v] of counts) counts.set(k, v / mag);
  return counts;
}

function cosineSimilarity(a: Map<string, number>, b: Map<string, number>): number {
  let dot = 0;
  for (const [k, va] of a) {
    const vb = b.get(k);
    if (vb !== undefined) dot += va * vb;
  }
  return dot;
}
