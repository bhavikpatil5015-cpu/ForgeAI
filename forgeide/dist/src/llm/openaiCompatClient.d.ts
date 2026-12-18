export interface LlmConfig {
    providerName?: string;
    apiKey: string;
    baseUrl: string;
    model: string;
}
export interface ChatMessage {
    role: "system" | "user" | "assistant";
    content: string;
}
export interface ProviderAttemptEvent {
    providerName: string;
    model: string;
    statusCode: number;
    latencyMs: number;
    isFailover: boolean;
}
export declare class OpenAiCompatClient {
    completeJson<T>(config: LlmConfig, messages: ChatMessage[], temperature?: number): Promise<T>;
    completeJsonWithFailover<T>(providers: LlmConfig[], messages: ChatMessage[], temperature?: number, onProviderEvent?: (event: ProviderAttemptEvent) => void, timeoutMs?: number): Promise<{
        result: T;
        activeProvider: LlmConfig;
        latencyMs: number;
    }>;
}
