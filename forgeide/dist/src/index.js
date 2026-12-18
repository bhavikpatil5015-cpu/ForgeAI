import "dotenv/config";
import path from "node:path";
import { startControlPlaneServer } from "./server/wsServer.js";
const port = Number(process.env.PORT ?? "8787");
const workspaceRoot = path.resolve(process.env.WORKSPACE_ROOT ?? ".");
function buildChain(roleModel) {
    return [
        {
            providerName: process.env.LLM_PROVIDER_NAME ?? "Primary",
            apiKey: process.env.LLM_API_KEY ?? "",
            baseUrl: process.env.LLM_BASE_URL ?? "https://integrate.api.nvidia.com/v1",
            model: roleModel,
        },
        {
            providerName: process.env.BACKUP1_PROVIDER_NAME ?? "Groq",
            apiKey: process.env.BACKUP1_API_KEY ?? "",
            baseUrl: process.env.BACKUP1_BASE_URL ?? "https://api.groq.com/openai/v1",
            model: process.env.BACKUP1_MODEL ?? "llama-3.3-70b-versatile",
        },
        {
            providerName: process.env.BACKUP2_PROVIDER_NAME ?? "OpenRouter",
            apiKey: process.env.BACKUP2_API_KEY ?? "",
            baseUrl: process.env.BACKUP2_BASE_URL ?? "https://openrouter.ai/api/v1",
            model: process.env.BACKUP2_MODEL ?? "openrouter/free",
        },
    ];
}
startControlPlaneServer(port, {
    workspaceRoot,
    architectProviders: buildChain(process.env.ARCHITECT_MODEL ?? process.env.LLM_MODEL ?? "moonshotai/kimi-k3.1-pro"),
    coderProviders: buildChain(process.env.CODER_MODEL ?? process.env.LLM_MODEL ?? "qwen/qwen4-35b-a3b"),
});
console.log(`ForgeIDE running at http://localhost:${port} (ws://localhost:${port}/ws/ide)`);
