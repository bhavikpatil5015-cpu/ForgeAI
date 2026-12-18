"""Real smolagents tools backed by isolated SandboxRunner, DuckDuckGo, and httpx."""

from __future__ import annotations

import re
from typing import Callable, List, Optional

import httpx
from bs4 import BeautifulSoup
from duckduckgo_search import DDGS
from smolagents import Tool

from agent.sandbox_runner import SandboxRunner

StepCallback = Optional[Callable[[str, str, str], None]]


class RunPythonTool(Tool):
    name = "run_python"
    description = "Execute Python 3 code inside an isolated sandbox container and return stdout/stderr."
    inputs = {
        "code": {"type": "string", "description": "Python code to execute inside /workspace"}
    }
    output_type = "string"

    def __init__(self, runner: SandboxRunner, on_step: StepCallback = None) -> None:
        super().__init__()
        self.runner = runner
        self.on_step = on_step

    def forward(self, code: str) -> str:
        if self.on_step:
            self.on_step("Running code...", "run_python", "running")
        res = self.runner.run_python(code)
        status = "done" if res.exit_code == 0 else "error"
        if self.on_step:
            self.on_step("Verifying result...", "run_python", status)
        if res.exit_code != 0:
            return f"Exit {res.exit_code} Error:\n{res.stderr or res.stdout}"
        return res.stdout.strip() or "(Executed successfully with no output)"


class RunShellTool(Tool):
    name = "run_shell"
    description = "Execute bash, node, or sqlite3 commands inside the isolated sandbox /workspace."
    inputs = {
        "command": {"type": "string", "description": "Shell command to run inside /workspace"}
    }
    output_type = "string"

    def __init__(self, runner: SandboxRunner, on_step: StepCallback = None) -> None:
        super().__init__()
        self.runner = runner
        self.on_step = on_step

    def forward(self, command: str) -> str:
        if self.on_step:
            self.on_step("Running code...", "run_shell", "running")
        res = self.runner.run_shell(command)
        status = "done" if res.exit_code == 0 else "error"
        if self.on_step:
            self.on_step("Verifying result...", "run_shell", status)
        if res.exit_code != 0:
            return f"Exit {res.exit_code} Error:\n{res.stderr or res.stdout}"
        return res.stdout.strip() or "(Command completed with no output)"


class ReadWorkspaceFileTool(Tool):
    name = "read_file"
    description = "Read a text file strictly from the sandboxed /workspace directory."
    inputs = {
        "path": {"type": "string", "description": "Relative path inside /workspace"}
    }
    output_type = "string"

    def __init__(self, runner: SandboxRunner, on_step: StepCallback = None) -> None:
        super().__init__()
        self.runner = runner
        self.on_step = on_step

    def forward(self, path: str) -> str:
        if self.on_step:
            self.on_step("Checking sources...", f"read_file({path})", "running")
        target = self.runner.resolve_workspace_path(path)
        if not target.exists() or not target.is_file():
            if self.on_step:
                self.on_step("Checking sources...", f"read_file({path})", "error")
            return f"Error: File '{path}' does not exist in /workspace."
        content = target.read_text(encoding="utf-8", errors="replace")
        if self.on_step:
            self.on_step("Checking sources...", f"read_file({path})", "done")
        return content[:6000]


class WriteWorkspaceFileTool(Tool):
    name = "write_file"
    description = "Write text content to a file strictly inside the sandboxed /workspace directory."
    inputs = {
        "path": {"type": "string", "description": "Relative path inside /workspace"},
        "content": {"type": "string", "description": "File content to write"},
    }
    output_type = "string"

    def __init__(self, runner: SandboxRunner, on_step: StepCallback = None) -> None:
        super().__init__()
        self.runner = runner
        self.on_step = on_step

    def forward(self, path: str, content: str) -> str:
        if self.on_step:
            self.on_step("Running code...", f"write_file({path})", "running")
        target = self.runner.resolve_workspace_path(path)
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
        if self.on_step:
            self.on_step("Verifying result...", f"write_file({path})", "done")
        return f"Saved '{path}' ({len(content)} bytes) to /workspace."


class WebSearchTool(Tool):
    name = "web_search"
    description = "Search the live web and return titles, URLs, and snippets."
    inputs = {
        "query": {"type": "string", "description": "Search query keywords"}
    }
    output_type = "string"

    def __init__(self, sources_out: List[str], on_step: StepCallback = None) -> None:
        super().__init__()
        self.sources_out = sources_out
        self.on_step = on_step

    def forward(self, query: str) -> str:
        if self.on_step:
            self.on_step("Checking sources...", f"web_search: {query[:36]}", "running")
        try:
            with DDGS() as ddgs:
                results = list(ddgs.text(query, max_results=5))
            if not results:
                if self.on_step:
                    self.on_step("Checking sources...", "web_search", "done")
                return f"No results found for '{query}'."
            lines = []
            for idx, item in enumerate(results, 1):
                title = item.get("title", "")
                href = item.get("href", "")
                body = item.get("body", "")
                if href and href not in self.sources_out:
                    self.sources_out.append(href)
                lines.append(f"{idx}. {title}\n   URL: {href}\n   Snippet: {body}")
            if self.on_step:
                self.on_step("Checking sources...", "web_search", "done")
            return "\n".join(lines)
        except Exception as exc:
            if self.on_step:
                self.on_step("Checking sources...", "web_search", "error")
            return f"Web search error: {exc}"


class FetchWebpageTool(Tool):
    name = "fetch_webpage"
    description = "Fetch a webpage URL and return clean extracted readable text."
    inputs = {
        "url": {"type": "string", "description": "Full http:// or https:// URL"}
    }
    output_type = "string"

    def __init__(self, sources_out: List[str], on_step: StepCallback = None) -> None:
        super().__init__()
        self.sources_out = sources_out
        self.on_step = on_step

    def forward(self, url: str) -> str:
        if not url.startswith(("http://", "https://")):
            return "Error: URL must start with http:// or https://"
        if self.on_step:
            self.on_step("Reading page...", url[:48], "running")
        try:
            with httpx.Client(timeout=15.0, follow_redirects=True) as client:
                resp = client.get(url, headers={"User-Agent": "ForgeAI-Agent/1.0"})
                resp.raise_for_status()
            soup = BeautifulSoup(resp.text, "html.parser")
            for tag in soup(["script", "style", "noscript"]):
                tag.decompose()
            text = re.sub(r"\s+", " ", soup.get_text(" ")).strip()
            if url not in self.sources_out:
                self.sources_out.append(url)
            if self.on_step:
                self.on_step("Reading page...", url[:48], "done")
            return text[:6000] if text else "(Empty page)"
        except Exception as exc:
            if self.on_step:
                self.on_step("Reading page...", url[:48], "error")
            return f"Failed to fetch '{url}': {exc}"
