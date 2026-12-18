import http from "node:http";
import { readFile } from "node:fs/promises";
import path from "node:path";
import { WebSocketServer, WebSocket } from "ws";
import { ClientIdeMessageSchema } from "../contracts/schemas.js";
import { SemanticContextEngine } from "../context/contextEngine.js";
import { MultiAgentOrchestrator } from "../orchestrator/orchestrator.js";
import { PathTraversalError, resolveWorkspacePath } from "../security/pathGuard.js";
export function startControlPlaneServer(port, config) {
    const sharedContext = new SemanticContextEngine();
    const webRoot = path.resolve(process.cwd(), "web");
    const server = http.createServer(async (req, res) => {
        const reqUrl = new URL(req.url ?? "/", "http://localhost");
        const pathname = reqUrl.pathname;
        if (req.method === "GET" && pathname === "/health") {
            res.writeHead(200, { "Content-Type": "application/json" });
            res.end(JSON.stringify({ status: "ok", service: "forge-ide-control-plane" }));
            return;
        }
        if (req.method === "GET" && pathname === "/providers/status") {
            const providers = config.architectProviders.map((p, idx) => ({
                name: p.providerName || `Provider ${idx + 1}`,
                baseUrl: p.baseUrl,
                model: p.model,
                configured: p.apiKey.trim().length > 0,
            }));
            res.writeHead(200, { "Content-Type": "application/json" });
            res.end(JSON.stringify({ providers }));
            return;
        }
        if (req.method === "GET" && pathname === "/api/files") {
            await sharedContext.indexWorkspace(config.workspaceRoot);
            res.writeHead(200, { "Content-Type": "application/json" });
            res.end(JSON.stringify({ files: sharedContext.getIndexedFiles() }));
            return;
        }
        if (req.method === "GET" && pathname === "/api/file") {
            const rel = reqUrl.searchParams.get("path") ?? "";
            try {
                const target = await resolveWorkspacePath(config.workspaceRoot, rel);
                const content = await readFile(target, "utf-8");
                res.writeHead(200, { "Content-Type": "application/json" });
                res.end(JSON.stringify({ path: rel, content: content.slice(0, 100_000) }));
            }
            catch (err) {
                if (err instanceof PathTraversalError) {
                    res.writeHead(err.statusCode, { "Content-Type": "application/json" });
                    res.end(JSON.stringify({ error: err.message }));
                    return;
                }
                res.writeHead(404, { "Content-Type": "application/json" });
                res.end(JSON.stringify({ error: "File not found" }));
            }
            return;
        }
        // Serve Web IDE static assets
        if (req.method === "GET") {
            const assetMap = {
                "/": { file: "index.html", type: "text/html; charset=utf-8" },
                "/index.html": { file: "index.html", type: "text/html; charset=utf-8" },
                "/styles.css": { file: "styles.css", type: "text/css; charset=utf-8" },
                "/app.js": { file: "app.js", type: "application/javascript; charset=utf-8" },
            };
            const asset = assetMap[pathname];
            if (asset) {
                try {
                    const data = await readFile(path.join(webRoot, asset.file), "utf-8");
                    res.writeHead(200, { "Content-Type": asset.type });
                    res.end(data);
                    return;
                }
                catch {
                    res.writeHead(404);
                    res.end("Web IDE asset not found");
                    return;
                }
            }
        }
        res.writeHead(404);
        res.end();
    });
    const wss = new WebSocketServer({ server, path: "/ws/ide" });
    wss.on("connection", (ws) => {
        const orchestrator = new MultiAgentOrchestrator(config);
        const emit = (event) => {
            if (ws.readyState === WebSocket.OPEN) {
                ws.send(JSON.stringify(event));
            }
        };
        ws.on("message", async (raw) => {
            try {
                const parsed = ClientIdeMessageSchema.parse(JSON.parse(raw.toString("utf-8")));
                switch (parsed.type) {
                    case "index_workspace":
                        await orchestrator.indexWorkspace();
                        break;
                    case "run_task":
                        await orchestrator.runTask(parsed.prompt, parsed.tokenBudget, emit, parsed.apiKey, parsed.baseUrl);
                        break;
                    case "clarification_response":
                        await orchestrator.resumeWithClarification(parsed.requestId, parsed.answer, emit);
                        break;
                    case "diff_decision":
                        await orchestrator.handleDiffDecision(parsed.nodeId, parsed.filePath, parsed.decision, emit);
                        break;
                    case "rollback":
                        await orchestrator.handleRollback(emit);
                        break;
                    case "run_verification":
                        void orchestrator.runVerification(parsed.preset, emit);
                        break;
                    case "cancel_verification":
                        orchestrator.cancelVerification();
                        break;
                    case "cancel":
                        orchestrator.cancel(emit);
                        break;
                }
            }
            catch (err) {
                const message = err instanceof Error ? err.message : "Invalid IDE message";
                emit({ type: "error", message });
            }
        });
    });
    server.listen(port);
    return server;
}
