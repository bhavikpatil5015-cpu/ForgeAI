import http from "node:http";
import { OrchestratorConfig } from "../orchestrator/orchestrator.js";
export declare function startControlPlaneServer(port: number, config: OrchestratorConfig): http.Server;
