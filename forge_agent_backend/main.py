"""FastAPI SSE Server for Forge AI Autonomous Agent Backend."""

from __future__ import annotations

import json
import os
from typing import Dict, List, Optional

from dotenv import load_dotenv
from fastapi import FastAPI, Header
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, Field

from agent.engine import ForgeBackendEngine

load_dotenv()

app = FastAPI(title="Forge AI Agent Backend", version="1.0.0")

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)

engine = ForgeBackendEngine(
    default_api_key=os.getenv("NVIDIA_API_KEY", ""),
    default_base_url=os.getenv("NVIDIA_BASE_URL", "https://integrate.api.nvidia.com/v1"),
    default_model=os.getenv("DEFAULT_MODEL", "nvidia/nemotron-3.5-lightning-30b-a3b"),
    sandbox_mode=os.getenv("SANDBOX_MODE", "docker"),
    e2b_api_key=os.getenv("E2B_API_KEY", ""),
)


class ChatHistoryItem(BaseModel):
    role: str
    content: str


class StreamChatRequest(BaseModel):
    message: str = Field(..., min_length=1)
    history: List[ChatHistoryItem] = Field(default_factory=list)
    model_id: Optional[str] = None
    base_url: Optional[str] = None
    api_key: Optional[str] = None


@app.get("/health")
def health() -> dict:
    """Report genuine backend status and sandbox reachability."""
    runner = engine.make_sandbox_runner()
    sandbox_ok, sandbox_detail = runner.check_health()
    return {
        "status": "ok" if sandbox_ok else "degraded",
        "sandbox_mode": engine.sandbox_mode,
        "sandbox_reachable": sandbox_ok,
        "sandbox_detail": sandbox_detail,
        "default_model": engine.default_model,
    }


@app.post("/v1/chat/stream")
async def stream_chat(
    req: StreamChatRequest,
    x_nvidia_api_key: Optional[str] = Header(default=None),
) -> StreamingResponse:
    """Stream Assistant or smolagents CodeAgent events over SSE."""
    effective_key = req.api_key or x_nvidia_api_key
    history_dicts: List[Dict[str, str]] = [
        {"role": h.role, "content": h.content} for h in req.history
    ]

    async def event_generator():
        async for event in engine.stream_chat(
            message=req.message,
            history=history_dicts,
            api_key=effective_key,
            base_url=req.base_url,
            model_id=req.model_id,
        ):
            yield f"data: {json.dumps(event, ensure_ascii=False)}\n\n"

    return StreamingResponse(event_generator(), media_type="text/event-stream")


if __name__ == "__main__":
    import uvicorn

    port = int(os.getenv("PORT", "8000"))
    uvicorn.run("main:app", host="0.0.0.0", port=port, reload=False)
