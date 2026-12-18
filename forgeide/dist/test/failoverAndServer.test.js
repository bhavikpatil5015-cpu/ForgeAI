import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { once } from "node:events";
import { OpenAiCompatClient, } from "../src/llm/openaiCompatClient.js";
import { startControlPlaneServer } from "../src/server/wsServer.js";
describe("OpenAiCompatClient failover", () => {
    it("falls back from 429 primary to backup, skipping unconfigured providers", async () => {
        const client = new OpenAiCompatClient();
        const originalFetch = globalThis.fetch;
        const calledUrls = [];
        const events = [];
        globalThis.fetch = (async (input) => {
            const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
            calledUrls.push(url);
            if (url.startsWith("https://primary.example")) {
                return new Response(JSON.stringify({ error: { message: "rate limited" } }), {
                    status: 429,
                    headers: { "content-type": "application/json" },
                });
            }
            if (url.startsWith("https://backup1.example")) {
                return new Response(JSON.stringify({
                    choices: [{ message: { content: JSON.stringify({ status: "ok", count: 2 }) } }],
                }), {
                    status: 200,
                    headers: { "content-type": "application/json" },
                });
            }
            throw new Error(`Unexpected URL called: ${url}`);
        });
        try {
            const providers = [
                {
                    providerName: "Primary",
                    apiKey: "primary-secret-key",
                    baseUrl: "https://primary.example/v1",
                    model: "primary-model",
                },
                {
                    providerName: "Unconfigured",
                    apiKey: "   ",
                    baseUrl: "https://unconfigured.example/v1",
                    model: "skip-model",
                },
                {
                    providerName: "Backup1",
                    apiKey: "backup1-secret-key",
                    baseUrl: "https://backup1.example/v1",
                    model: "backup1-model",
                },
            ];
            const { result, activeProvider } = await client.completeJsonWithFailover(providers, [{ role: "user", content: "Return JSON" }], 0.1, (ev) => events.push(ev));
            assert.deepEqual(result, { status: "ok", count: 2 });
            assert.equal(activeProvider.providerName, "Backup1");
            assert.equal(calledUrls.length, 2);
            assert.ok(calledUrls[0].startsWith("https://primary.example"));
            assert.ok(calledUrls[1].startsWith("https://backup1.example"));
            assert.equal(events.length, 2);
            assert.equal(events[0].statusCode, 429);
            assert.equal(events[1].statusCode, 200);
            assert.equal(events[1].isFailover, true);
        }
        finally {
            globalThis.fetch = originalFetch;
        }
    });
    it("throws a clear error when all configured providers fail", async () => {
        const client = new OpenAiCompatClient();
        const originalFetch = globalThis.fetch;
        globalThis.fetch = (async () => {
            return new Response("upstream error", { status: 503 });
        });
        try {
            const providers = [
                {
                    providerName: "Primary",
                    apiKey: "key-1",
                    baseUrl: "https://primary.example/v1",
                    model: "m1",
                },
                {
                    providerName: "Backup1",
                    apiKey: "key-2",
                    baseUrl: "https://backup1.example/v1",
                    model: "m2",
                },
            ];
            await assert.rejects(() => client.completeJsonWithFailover(providers, [{ role: "user", content: "hi" }]), (err) => err instanceof Error && err.message.length > 0);
        }
        finally {
            globalThis.fetch = originalFetch;
        }
    });
});
describe("Control plane HTTP endpoints", () => {
    it("serves GET /health and GET /providers/status without leaking API keys", async () => {
        const secretPrimary = "SUPER_SECRET_PRIMARY_KEY_12345";
        const secretBackup = "SUPER_SECRET_BACKUP_KEY_67890";
        const server = startControlPlaneServer(0, {
            workspaceRoot: process.cwd(),
            architectProviders: [
                {
                    providerName: "Gemini",
                    apiKey: secretPrimary,
                    baseUrl: "https://generativelanguage.googleapis.com/v1beta/openai",
                    model: "gemini-2.5-flash",
                },
                {
                    providerName: "Groq",
                    apiKey: secretBackup,
                    baseUrl: "https://api.groq.com/openai/v1",
                    model: "llama-3.3-70b-versatile",
                },
                {
                    providerName: "OpenRouter",
                    apiKey: "",
                    baseUrl: "https://openrouter.ai/api/v1",
                    model: "meta-llama/llama-3.3-70b-instruct:free",
                },
            ],
            coderProviders: [],
        });
        try {
            if (!server.listening) {
                await once(server, "listening");
            }
            const { port } = server.address();
            const healthRes = await fetch(`http://127.0.0.1:${port}/health`);
            assert.equal(healthRes.status, 200);
            const healthBody = (await healthRes.json());
            assert.equal(healthBody.status, "ok");
            const statusRes = await fetch(`http://127.0.0.1:${port}/providers/status`);
            assert.equal(statusRes.status, 200);
            const rawStatusText = await statusRes.text();
            assert.ok(!rawStatusText.includes(secretPrimary), "Response leaked primary API key");
            assert.ok(!rawStatusText.includes(secretBackup), "Response leaked backup API key");
            const parsed = JSON.parse(rawStatusText);
            assert.equal(parsed.providers.length, 3);
            assert.equal(parsed.providers[0].configured, true);
            assert.equal(parsed.providers[2].configured, false);
        }
        finally {
            await new Promise((resolve) => server.close(() => resolve()));
        }
    });
});
