const RETRYABLE_STATUSES = new Set([429, 500, 502, 503, 504]);
export class OpenAiCompatClient {
    async completeJson(config, messages, temperature = 0.2) {
        const { result } = await this.completeJsonWithFailover([config], messages, temperature);
        return result;
    }
    async completeJsonWithFailover(providers, messages, temperature = 0.2, onProviderEvent, timeoutMs = 25_000) {
        const configured = providers.filter((p) => p.apiKey.trim().length > 0 && p.baseUrl.trim().length > 0);
        if (configured.length === 0) {
            throw new Error("No LLM provider has an API key configured. Set LLM_API_KEY in .env or request.");
        }
        const failures = [];
        for (let i = 0; i < configured.length; i++) {
            const provider = configured[i];
            const name = provider.providerName || `Provider ${i + 1}`;
            const isFailover = i > 0;
            const url = `${provider.baseUrl.replace(/\/+$/, "")}/chat/completions`;
            const t0 = Date.now();
            try {
                const resp = await fetch(url, {
                    method: "POST",
                    headers: {
                        "Content-Type": "application/json",
                        Authorization: `Bearer ${provider.apiKey.trim()}`,
                    },
                    body: JSON.stringify({
                        model: provider.model,
                        messages,
                        temperature,
                        max_tokens: 2048,
                    }),
                    signal: AbortSignal.timeout(timeoutMs),
                });
                const latencyMs = Math.max(1, Date.now() - t0);
                if (!resp.ok) {
                    const errBody = await resp.text();
                    failures.push(`${name} (${resp.status}): ${errBody.slice(0, 140)}`);
                    onProviderEvent?.({
                        providerName: name,
                        model: provider.model,
                        statusCode: resp.status,
                        latencyMs,
                        isFailover,
                    });
                    if (RETRYABLE_STATUSES.has(resp.status) && i < configured.length - 1) {
                        continue;
                    }
                    if (i < configured.length - 1 && resp.status >= 400) {
                        continue;
                    }
                    throw new Error(`All providers failed: ${failures.join(" | ")}`);
                }
                const data = (await resp.json());
                const raw = data.choices?.[0]?.message?.content?.trim() ?? "";
                const jsonBlock = extractJsonBlock(raw);
                const parsed = JSON.parse(jsonBlock);
                onProviderEvent?.({
                    providerName: name,
                    model: provider.model,
                    statusCode: resp.status,
                    latencyMs,
                    isFailover,
                });
                return { result: parsed, activeProvider: provider, latencyMs };
            }
            catch (err) {
                const latencyMs = Math.max(1, Date.now() - t0);
                const msg = err instanceof Error ? err.message : String(err);
                if (!failures.some((f) => f.startsWith(name))) {
                    failures.push(`${name} (network/timeout): ${msg.slice(0, 140)}`);
                }
                onProviderEvent?.({
                    providerName: name,
                    model: provider.model,
                    statusCode: 0,
                    latencyMs,
                    isFailover,
                });
                if (i === configured.length - 1) {
                    throw new Error(`All providers failed: ${failures.join(" | ")}`);
                }
            }
        }
        throw new Error(`All providers failed: ${failures.join(" | ")}`);
    }
}
function extractJsonBlock(raw) {
    const fenced = /```(?:json)?\s*([\s\S]*?)```/i.exec(raw);
    if (fenced?.[1])
        return fenced[1].trim();
    const firstBrace = raw.indexOf("{");
    const lastBrace = raw.lastIndexOf("}");
    if (firstBrace >= 0 && lastBrace > firstBrace) {
        return raw.slice(firstBrace, lastBrace + 1);
    }
    return raw;
}
