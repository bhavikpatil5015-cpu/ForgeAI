#!/usr/bin/env python3
"""
ForgeAI Termux Shell Bridge (Standard Library Only)
Binds strictly to 127.0.0.1:8765, requires Bearer token auth, and confines execution to ~/forge-workspace/.
"""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import hmac
import json
import os
import subprocess
import sys
import time

HOST = "127.0.0.1"
PORT = int(os.environ.get("FORGE_BRIDGE_PORT", "8765"))
TOKEN = os.environ.get("FORGE_BRIDGE_TOKEN", "").strip()
WORKSPACE = os.path.realpath(os.path.expanduser(os.environ.get("FORGE_WORKSPACE", "~/forge-workspace")))
MAX_OUTPUT_CHARS = 32768

os.makedirs(WORKSPACE, exist_ok=True)


class BridgeHandler(BaseHTTPRequestHandler):
    def log_message(self, format, *args):
        return  # Keep stdout clean and never log headers/tokens

    def _send_json(self, status_code: int, payload: dict):
        body = json.dumps(payload).encode("utf-8")
        self.send_response(status_code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _authorized(self) -> bool:
        if not TOKEN:
            return False
        auth = self.headers.get("Authorization", "")
        if not auth.startswith("Bearer "):
            return False
        supplied = auth[7:].strip()
        return hmac.compare_digest(supplied, TOKEN)

    def do_GET(self):
        if self.path != "/health":
            self._send_json(404, {"error": "Not found"})
            return
        if not self._authorized():
            self._send_json(401, {"error": "Unauthorized"})
            return
        self._send_json(200, {"status": "ok", "workspace": WORKSPACE})

    def do_POST(self):
        if self.path != "/exec":
            self._send_json(404, {"error": "Not found"})
            return
        if not self._authorized():
            self._send_json(401, {"error": "Unauthorized"})
            return

        length = int(self.headers.get("Content-Length", "0"))
        if length <= 0 or length > 65536:
            self._send_json(400, {"error": "Invalid payload size"})
            return

        try:
            data = json.loads(self.rfile.read(length).decode("utf-8"))
        except Exception:
            self._send_json(400, {"error": "Invalid JSON"})
            return

        command = str(data.get("command", "")).strip()
        if not command:
            self._send_json(400, {"error": "Missing command"})
            return

        timeout_sec = max(1, min(int(data.get("timeout_sec", 30)), 120))
        t0 = time.monotonic()
        try:
            proc = subprocess.run(
                command,
                shell=True,
                cwd=WORKSPACE,
                capture_output=True,
                text=True,
                timeout=timeout_sec,
            )
            duration_ms = max(1, int((time.monotonic() - t0) * 1000))
            self._send_json(
                200,
                {
                    "exit_code": proc.returncode,
                    "stdout": proc.stdout[:MAX_OUTPUT_CHARS],
                    "stderr": proc.stderr[:MAX_OUTPUT_CHARS],
                    "duration_ms": duration_ms,
                },
            )
        except subprocess.TimeoutExpired as exc:
            duration_ms = max(1, int((time.monotonic() - t0) * 1000))
            self._send_json(
                200,
                {
                    "exit_code": 124,
                    "stdout": (exc.stdout or "")[:MAX_OUTPUT_CHARS] if isinstance(exc.stdout, str) else "",
                    "stderr": f"Command timed out after {timeout_sec}s",
                    "duration_ms": duration_ms,
                },
            )


def main():
    if not TOKEN:
        print("Error: FORGE_BRIDGE_TOKEN environment variable must be set.", file=sys.stderr)
        sys.exit(1)
    server = ThreadingHTTPServer((HOST, PORT), BridgeHandler)
    print(f"ForgeAI Termux Bridge listening on http://{HOST}:{PORT} (workspace: {WORKSPACE})")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        server.shutdown()


if __name__ == "__main__":
    main()
