"""Isolated sandbox runner supporting Docker containers and E2B microVMs."""

from __future__ import annotations

import os
import tempfile
from dataclasses import dataclass
from pathlib import Path
from typing import Tuple


class SandboxUnavailableError(RuntimeError):
    """Raised when the configured sandbox runtime is unreachable."""


@dataclass
class SandboxResult:
    stdout: str
    stderr: str
    exit_code: int


class SandboxRunner:
    """Executes Python and shell commands strictly inside Docker or E2B isolation."""

    def __init__(
        self,
        mode: str = "docker",
        docker_image: str = "forge-ai-sandbox:latest",
        timeout_sec: int = 30,
        e2b_api_key: str = "",
    ) -> None:
        self.mode = mode.lower().strip() or "docker"
        self.docker_image = docker_image
        self.timeout_sec = timeout_sec
        self.e2b_api_key = e2b_api_key.strip()
        self.workspace_dir = Path(tempfile.mkdtemp(prefix="forge_ws_"))

    def check_health(self) -> Tuple[bool, str]:
        """Verify whether the active sandbox backend is genuinely reachable."""
        if self.mode == "docker":
            try:
                import docker  # type: ignore

                client = docker.from_env()
                client.ping()
                return True, f"Docker reachable (image: {self.docker_image})"
            except Exception as exc:
                return False, f"Docker unavailable: {exc}"

        if self.mode == "e2b":
            if not self.e2b_api_key:
                return False, "E2B_API_KEY is not configured"
            try:
                import e2b_code_interpreter  # noqa: F401
                return True, "E2B SDK configured with API key"
            except Exception as exc:
                return False, f"E2B SDK unavailable: {exc}"

        return False, f"Unsupported SANDBOX_MODE '{self.mode}'"

    def resolve_workspace_path(self, rel_path: str) -> Path:
        """Resolve a relative path strictly inside the scoped workspace."""
        cleaned = rel_path.strip().lstrip("/")
        if not cleaned or cleaned in (".", ".."):
            raise ValueError(f"Invalid workspace path: '{rel_path}'")
        root = self.workspace_dir.resolve()
        target = (root / cleaned).resolve()
        if target != root and root not in target.parents:
            raise ValueError(f"Path traversal blocked: '{rel_path}'")
        return target

    def run_python(self, code: str) -> SandboxResult:
        """Run Python code inside the isolated sandbox."""
        if self.mode == "e2b":
            return self._run_e2b_python(code)
        if self.mode == "docker":
            script_path = self.resolve_workspace_path("_forge_run.py")
            script_path.write_text(code, encoding="utf-8")
            try:
                return self._run_docker_cmd(["python3", "/workspace/_forge_run.py"])
            finally:
                script_path.unlink(missing_ok=True)
        raise SandboxUnavailableError(f"Unsupported SANDBOX_MODE: {self.mode}")

    def run_shell(self, command: str) -> SandboxResult:
        """Run a bash/node/sqlite command inside the isolated sandbox."""
        if self.mode == "e2b":
            return self._run_e2b_shell(command)
        if self.mode == "docker":
            return self._run_docker_cmd(["/bin/bash", "-lc", command])
        raise SandboxUnavailableError(f"Unsupported SANDBOX_MODE: {self.mode}")

    def _run_docker_cmd(self, cmd: list[str]) -> SandboxResult:
        try:
            import docker  # type: ignore

            client = docker.from_env()
        except Exception as exc:
            raise SandboxUnavailableError(f"Docker unavailable: {exc}") from exc

        container = None
        try:
            container = client.containers.run(
                image=self.docker_image,
                command=cmd,
                detach=True,
                working_dir="/workspace",
                volumes={str(self.workspace_dir.resolve()): {"bind": "/workspace", "mode": "rw"}},
                mem_limit="512m",
                nano_cpus=1_000_000_000,
                network_disabled=True,
                user="10001:10001",
                security_opt=["no-new-privileges:true"],
            )
            exit_info = container.wait(timeout=self.timeout_sec)
            logs = container.logs(stdout=True, stderr=True).decode("utf-8", errors="replace")
            code = int(exit_info.get("StatusCode", 1))
            return SandboxResult(
                stdout=logs if code == 0 else "",
                stderr="" if code == 0 else logs,
                exit_code=code,
            )
        except Exception as exc:
            raise SandboxUnavailableError(f"Docker execution failed: {exc}") from exc
        finally:
            if container is not None:
                try:
                    container.remove(force=True)
                except Exception:
                    pass

    def _run_e2b_python(self, code: str) -> SandboxResult:
        if not self.e2b_api_key:
            raise SandboxUnavailableError("E2B_API_KEY is missing.")
        try:
            from e2b_code_interpreter import Sandbox  # type: ignore

            with Sandbox(api_key=self.e2b_api_key, timeout=self.timeout_sec) as sbx:
                execution = sbx.run_code(code)
                out = "\n".join(execution.logs.stdout or [])
                err = "\n".join(execution.logs.stderr or [])
                if execution.error:
                    err = f"{err}\n{execution.error.name}: {execution.error.value}".strip()
                return SandboxResult(
                    stdout=out,
                    stderr=err,
                    exit_code=1 if execution.error else 0,
                )
        except Exception as exc:
            raise SandboxUnavailableError(f"E2B execution failed: {exc}") from exc

    def _run_e2b_shell(self, command: str) -> SandboxResult:
        if not self.e2b_api_key:
            raise SandboxUnavailableError("E2B_API_KEY is missing.")
        try:
            from e2b_code_interpreter import Sandbox  # type: ignore

            with Sandbox(api_key=self.e2b_api_key, timeout=self.timeout_sec) as sbx:
                res = sbx.commands.run(command, timeout=self.timeout_sec)
                return SandboxResult(
                    stdout=res.stdout or "",
                    stderr=res.stderr or "",
                    exit_code=int(res.exit_code or 0),
                )
        except Exception as exc:
            raise SandboxUnavailableError(f"E2B shell failed: {exc}") from exc
