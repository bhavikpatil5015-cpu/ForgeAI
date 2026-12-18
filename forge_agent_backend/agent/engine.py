"""Forge AI orchestration engine: Assistant streaming + smolagents CodeAgent."""

from __future__ import annotations

import asyncio
import json
import queue
import threading
from typing import Any, AsyncGenerator, Dict, List

import httpx
from smolagents import CodeAgent, OpenAIServerModel

from agent.router import classify_intent
from agent.sandbox_runner import SandboxRunner
from agent.tools import (
    FetchWebpageTool,
    ReadWorkspaceFileTool,
    RunPythonTool,
    RunShellTool,
    WebSearchTool,
    WriteWorkspaceFileTool,
)

AGENT_SYSTEM_INSTRUCTIONS = """
Autonomous Multi-Tool Execution Rules:
1. Action & Tool Choice: Turn natural language prompts into concrete tool calls. Execute safe, stateless inspections (web_search, fetch_webpage, read_file) immediately without asking permission.
2. Sandboxed Safety: Run all Python/Bash/Node/SQLite execution exclusively via run_python or run_shell.
3. Step-by-Step Error Recovery: If a tool call or script fails, inspect the error, correct the syntax or arguments, and retry automatically up to 2 times before giving up. Verify output before concluding.
4. Output Formatting: Return a concise, clean Markdown summary. Never dump raw trace logs or stack traces in the final answer.
""".strip()


class ForgeBackendEngine:
    """Routes requests to direct NVIDIA NIM streaming or smolagents CodeAgent."""

    def __init__(
        self,
        default_api_key: str,
        default_base_url: str,
        default_model: str,
        sandbox_mode: str,
        e2b_api_key: str,
    ) -> None:
        self.default_api_key = default_api_key
        self.default_base_url = default_base_url.rstrip("/")
        self.default_model = default_model
        self.sandbox_mode = sandbox_mode
        self.e2b_api_key = e2b_api_key

    def make_sandbox_runner(self) -> SandboxRunner:
        return SandboxRunner(
            mode=self.sandbox_mode,
            e2b_api_key=self.e2b_api_key,
        )

    async def stream_chat(
        self,
        message: str,
        history: List[Dict[str, str]],
        api_key: str | None = None,
        base_url: str | None = None,
        model_id: str | None = None,
    ) -> AsyncGenerator[Dict[str, Any], None]:
        eff_key = (api_key or self.default_api_key).strip()
        eff_url = (base_url or self.default_base_url).strip().rstrip("/")
        eff_model = (model_id or self.default_model).strip()

        if not eff_key:
            yield {"type": "error", "message": "NVIDIA API key is missing on backend and request."}
            return

        mode = classify_intent(message)
        yield {"type": "mode", "mode": mode}

        if mode == "assistant":
            async for event in self._stream_assistant(message, history, eff_key, eff_url, eff_model):
                yield event
        else:
            async for event in self._run_smolagent(message, history, eff_key, eff_url, eff_model):
                yield event

    async def _stream_assistant(
        self,
        message: str,
        history: List[Dict[str, str]],
        api_key: str,
        base_url: str,
        model: str,
    ) -> AsyncGenerator[Dict[str, Any], None]:
        messages = [
            {
                "role": "system",
                "content": "You are a helpful, concise assistant. Give direct, well-structured Markdown answers.",
            }
        ]
        for item in history[-12:]:
            role = item.get("role", "user")
            content = item.get("content", "")
            if role in ("user", "assistant") and content:
                messages.append({"role": role, "content": content})
        messages.append({"role": "user", "content": message})

        payload = {
            "model": model,
            "messages": messages,
            "temperature": 0.4,
            "max_tokens": 2048,
            "stream": True,
        }
        headers = {
            "Authorization": f"Bearer {api_key}",
            "Accept": "text/event-stream",
        }

        try:
            async with httpx.AsyncClient(timeout=120.0) as client:
                async with client.stream(
                    "POST", f"{base_url}/chat/completions", json=payload, headers=headers
                ) as resp:
                    if resp.status_code >= 400:
                        body = await resp.aread()
                        yield {
                            "type": "error",
                            "message": f"NVIDIA NIM HTTP {resp.status_code}: {body.decode('utf-8', 'replace')[:240]}",
                        }
                        return

                    async for line in resp.aiter_lines():
                        if not line.startswith("data:"):
                            continue
                        data = line[5:].strip()
                        if not data or data == "[DONE]":
                            if data == "[DONE]":
                                break
                            continue
                        try:
                            chunk = json.loads(data)
                            delta = chunk["choices"][0]["delta"]
                            token = delta.get("content")
                            if token:
                                yield {"type": "token", "text": token}
                        except Exception:
                            continue

            yield {"type": "done", "sources": []}
        except Exception as exc:
            yield {"type": "error", "message": f"Assistant stream failed: {exc}"}

    async def _run_smolagent(
        self,
        message: str,
        history: List[Dict[str, str]],
        api_key: str,
        base_url: str,
        model: str,
    ) -> AsyncGenerator[Dict[str, Any], None]:
        event_queue: queue.Queue[Dict[str, Any]] = queue.Queue()
        sources: List[str] = []
        runner = self.make_sandbox_runner()

        def emit_step(status_label: str, title: str, status: str) -> None:
            event_queue.put({"type": "status", "label": status_label})
            event_queue.put({"type": "step", "title": title, "status": status})

        def worker() -> None:
            try:
                event_queue.put({"type": "status", "label": "Thinking..."})
                llm = OpenAIServerModel(
                    model_id=model,
                    api_base=base_url,
                    api_key=api_key,
                )
                tools = [
                    RunPythonTool(runner, emit_step),
                    RunShellTool(runner, emit_step),
                    ReadWorkspaceFileTool(runner, emit_step),
                    WriteWorkspaceFileTool(runner, emit_step),
                    WebSearchTool(sources, emit_step),
                    FetchWebpageTool(sources, emit_step),
                ]
                agent = CodeAgent(
                    tools=tools,
                    model=llm,
                    max_steps=8,
                    additional_authorized_imports=[],
                )
                context_snippet = "\n".join(
                    f"{m.get('role', 'user')}: {m.get('content', '')}" for m in history[-4:]
                )
                full_task = (
                    f"{AGENT_SYSTEM_INSTRUCTIONS}\n\n"
                    f"Recent context:\n{context_snippet}\n\n"
                    f"User request:\n{message}"
                )

                last_err: Exception | None = None
                for attempt in range(3):
                    try:
                        result = agent.run(full_task)
                        final_text = str(result).strip()
                        event_queue.put({"type": "token", "text": final_text})
                        event_queue.put({"type": "done", "sources": sources})
                        return
                    except Exception as exc:
                        last_err = exc
                        if attempt < 2:
                            emit_step("Verifying result...", f"Retry {attempt + 1}", "running")
                            full_task = (
                                f"{full_task}\n\nPrevious attempt failed with: {exc}. "
                                "Fix the error and complete the task cleanly."
                            )
                event_queue.put({"type": "error", "message": f"Agent error after retries: {last_err}"})
            except Exception as exc:
                event_queue.put({"type": "error", "message": f"Agent failed: {exc}"})

        thread = threading.Thread(target=worker, daemon=True)
        thread.start()

        while thread.is_alive() or not event_queue.empty():
            try:
                item = event_queue.get_nowait()
                yield item
                if item.get("type") in ("done", "error"):
                    break
            except queue.Empty:
                await asyncio.sleep(0.05)
