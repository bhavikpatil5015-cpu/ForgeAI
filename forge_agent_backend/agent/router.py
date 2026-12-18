"""Lightweight intent router deciding between 'assistant' and 'agent' modes."""

from typing import Literal

_AGENT_KEYWORDS = (
    "search", "latest", "news", "current", "today", "price", "prices", "compare",
    "vs", "under ₹", "under $", "best ", "top 3", "top 5", "find ", "look up",
    "http://", "https://", "website", "url", "link", "fetch",
    "plan", "roadmap", "task", "tasks", "todo", "checklist", "schedule",
    "step by step", "step-by-step", "break down", "summarize pdf", "attached:",
    "file", "save ", "workspace", "calculate", "format json", "research",
    "verify", "sources", "write code", "create script", "generate code",
    "debug", "python", "bash", "sql", "sqlite", "node", "javascript"
)


def classify_intent(message: str) -> Literal["assistant", "agent"]:
    """Route simple Q&A to 'assistant' and multi-step/tool tasks to 'agent'."""
    lower = message.lower().strip()
    if not lower:
        return "assistant"

    if any(kw in lower for kw in _AGENT_KEYWORDS):
        return "agent"

    if len(lower) > 160 and (" and " in lower or " then " in lower or "1." in lower):
        return "agent"

    return "assistant"
