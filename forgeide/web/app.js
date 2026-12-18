const wsDot = document.getElementById("ws-dot");
const wsLabel = document.getElementById("ws-label");
const phaseBadge = document.getElementById("phase-badge");
const providerPill = document.getElementById("provider-pill");
const fileListEl = document.getElementById("file-list");
const previewWrap = document.getElementById("file-preview-wrap");
const previewPath = document.getElementById("preview-path");
const previewCode = document.getElementById("file-preview-code");
const dagContainer = document.getElementById("dag-container");
const diffContainer = document.getElementById("diff-container");
const eventStream = document.getElementById("event-stream");
const contextMeta = document.getElementById("context-meta");
const clarBox = document.getElementById("clarification-box");
const clarQuestion = document.getElementById("clarification-question");
const clarOptions = document.getElementById("clarification-options");
const clarInput = document.getElementById("clarification-input");
const clarSend = document.getElementById("clarification-send");
const taskForm = document.getElementById("task-form");
const taskPrompt = document.getElementById("task-prompt");
const rollbackBtn = document.getElementById("rollback-btn");
const runVerifyBtn = document.getElementById("run-verify-btn");
const cancelVerifyBtn = document.getElementById("cancel-verify-btn");
const verifyPreset = document.getElementById("verify-preset");
const verifyStatusBadge = document.getElementById("verify-status-badge");
const verifyOutput = document.getElementById("verify-output");

let socket = null;
let currentDagNodes = new Map();
let activeClarificationId = null;

// Mobile panel switching
document.querySelectorAll(".tab-btn").forEach((btn) => {
  btn.addEventListener("click", () => {
    document.querySelectorAll(".tab-btn").forEach((b) => b.classList.remove("active"));
    document.querySelectorAll(".panel").forEach((p) => p.classList.remove("active-panel"));
    btn.classList.add("active");
    document.getElementById(`panel-${btn.dataset.panel}`).classList.add("active-panel");
  });
});

document.getElementById("close-preview-btn").addEventListener("click", () => {
  previewWrap.classList.add("hidden");
});

document.getElementById("refresh-files-btn").addEventListener("click", () => {
  loadWorkspaceFiles();
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({ type: "index_workspace" }));
  }
});

document.getElementById("cancel-run-btn").addEventListener("click", () => {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({ type: "cancel" }));
  }
});

rollbackBtn.addEventListener("click", () => {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({ type: "rollback" }));
  }
});

runVerifyBtn.addEventListener("click", () => {
  if (!socket || socket.readyState !== WebSocket.OPEN) return;
  verifyOutput.textContent = "";
  verifyStatusBadge.textContent = "running";
  verifyStatusBadge.className = "badge badge-running";
  runVerifyBtn.disabled = true;
  cancelVerifyBtn.disabled = false;
  socket.send(JSON.stringify({ type: "run_verification", preset: verifyPreset.value }));
});

cancelVerifyBtn.addEventListener("click", () => {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({ type: "cancel_verification" }));
  }
});

async function loadProviderStatus() {
  try {
    const res = await fetch("/providers/status");
    const data = await res.json();
    const active = (data.providers || []).find((p) => p.configured);
    providerPill.textContent = active
      ? `Provider: ${active.name} (${active.model.split("/").pop()})`
      : "Provider: No API key";
  } catch {
    providerPill.textContent = "Provider: Offline";
  }
}

async function loadWorkspaceFiles() {
  try {
    const res = await fetch("/api/files");
    const data = await res.json();
    fileListEl.innerHTML = "";
    for (const f of data.files || []) {
      const row = document.createElement("div");
      row.className = "file-row";
      row.innerHTML = `<span class="mono">${escapeHtml(f.filePath)}</span><span class="file-hash">${escapeHtml(f.sha256.slice(0, 6))}</span>`;
      row.addEventListener("click", () => openFilePreview(f.filePath, row));
      fileListEl.appendChild(row);
    }
  } catch {
    fileListEl.innerHTML = `<div class="empty-hint">Failed to load workspace files.</div>`;
  }
}

async function openFilePreview(filePath, rowEl) {
  document.querySelectorAll(".file-row").forEach((r) => r.classList.remove("active"));
  rowEl.classList.add("active");
  try {
    const res = await fetch(`/api/file?path=${encodeURIComponent(filePath)}`);
    const data = await res.json();
    previewPath.textContent = data.path;
    previewCode.textContent = data.content || "";
    previewWrap.classList.remove("hidden");
  } catch {
    previewWrap.classList.add("hidden");
  }
}

function connectWs() {
  const proto = location.protocol === "https:" ? "wss:" : "ws:";
  socket = new WebSocket(`${proto}//${location.host}/ws/ide`);

  socket.addEventListener("open", () => {
    wsDot.className = "dot dot-ok";
    wsLabel.textContent = "Connected";
  });

  socket.addEventListener("close", () => {
    wsDot.className = "dot dot-warn";
    wsLabel.textContent = "Reconnecting...";
    setTimeout(connectWs, 2000);
  });

  socket.addEventListener("message", (ev) => {
    const msg = JSON.parse(ev.data);
    handleServerEvent(msg);
  });
}

function handleServerEvent(ev) {
  switch (ev.type) {
    case "phase_changed":
      phaseBadge.textContent = ev.to;
      appendConsole(`Phase: ${ev.from} → ${ev.to} (${ev.reason})`);
      break;
    case "provider_status": {
      const tag = ev.isFailover ? " [FAILOVER]" : "";
      providerPill.textContent = `Provider: ${ev.providerName}${tag} • ${ev.latencyMs}ms`;
      if (ev.statusCode >= 400 || ev.statusCode === 0) {
        appendConsole(`Provider ${ev.providerName} returned ${ev.statusCode || "timeout"} — trying next...`);
      }
      break;
    }
    case "context_retrieved":
      contextMeta.textContent = `${ev.chunksSelected} chunks · ${ev.tokensUsed} tok · ${ev.latencyMs}ms`;
      break;
    case "dag_created":
      currentDagNodes.clear();
      for (const n of ev.dag.nodes) currentDagNodes.set(n.id, n);
      renderDag();
      break;
    case "node_updated":
      currentDagNodes.set(ev.node.id, ev.node);
      renderDag();
      break;
    case "diff_proposed":
      renderDiff(ev.diff);
      break;
    case "diff_decision_ack":
      appendConsole(`Diff ${ev.decision.toUpperCase()}: ${ev.filePath} (${ev.nodeId})`);
      break;
    case "diff_applied":
      rollbackBtn.disabled = !ev.canRollback;
      appendConsole(`Applied patch to ${ev.changedFiles.join(", ")} (checkpoint ${ev.checkpointId})`, "passed");
      loadWorkspaceFiles();
      break;
    case "rollback_ack":
      rollbackBtn.disabled = !ev.canRollback;
      appendConsole(`Rolled back ${ev.restoredFiles.join(", ")} (checkpoint ${ev.checkpointId})`);
      loadWorkspaceFiles();
      break;
    case "verification_output":
      verifyOutput.textContent += ev.text;
      verifyOutput.scrollTop = verifyOutput.scrollHeight;
      if (ev.done) {
        runVerifyBtn.disabled = false;
        cancelVerifyBtn.disabled = true;
        verifyStatusBadge.textContent = ev.passed ? `passed (${ev.durationMs}ms)` : `failed (exit ${ev.exitCode})`;
        verifyStatusBadge.className = `badge ${ev.passed ? "badge-passed" : "badge-failed"}`;
      }
      break;
    case "clarification_required":
      showClarification(ev.request);
      break;
    case "verification_result":
      appendConsole(
        `${ev.report.passed ? "VERIFIED" : "FAILED"} (exit ${ev.report.exitCode}): ${ev.report.summary}`,
        ev.report.passed ? "passed" : "failed"
      );
      break;
    case "error":
      appendConsole(`Error: ${ev.message}`, "failed");
      break;
  }
}

function renderDag() {
  dagContainer.innerHTML = "";
  for (const node of currentDagNodes.values()) {
    const el = document.createElement("div");
    el.className = "dag-node";
    el.innerHTML = `
      <div class="dag-node-top">
        <strong>${escapeHtml(node.id)} · ${escapeHtml(node.title)}</strong>
        <span class="badge badge-${escapeHtml(node.status)}">${escapeHtml(node.status)}</span>
      </div>
      <div class="muted-meta">Agent: ${escapeHtml(node.assignedAgent)} · Retries: ${node.retries} · Files: ${escapeHtml((node.targetFiles || []).join(", ") || "—")}</div>
    `;
    dagContainer.appendChild(el);
  }
}

function renderDiff(diff) {
  const card = document.createElement("div");
  card.className = "diff-card";
  card.innerHTML = `
    <div class="dag-node-top">
      <span class="mono">${escapeHtml(diff.filePath)}</span>
      <span class="badge">conf ${Math.round((diff.confidence || 0) * 100)}%</span>
    </div>
    <pre class="code-view">${escapeHtml(diff.unifiedDiff)}</pre>
    <div class="diff-actions">
      <button class="approve-btn">Approve</button>
      <button class="reject-btn">Reject</button>
    </div>
  `;
  card.querySelector(".approve-btn").addEventListener("click", () => {
    socket.send(JSON.stringify({ type: "diff_decision", nodeId: diff.nodeId, filePath: diff.filePath, decision: "approve" }));
  });
  card.querySelector(".reject-btn").addEventListener("click", () => {
    socket.send(JSON.stringify({ type: "diff_decision", nodeId: diff.nodeId, filePath: diff.filePath, decision: "reject" }));
  });
  diffContainer.prepend(card);
}

function showClarification(req) {
  activeClarificationId = req.requestId;
  clarQuestion.textContent = req.question;
  clarOptions.innerHTML = "";
  for (const opt of req.options || []) {
    const btn = document.createElement("button");
    btn.className = "ghost-btn";
    btn.textContent = opt;
    btn.addEventListener("click", () => submitClarification(opt));
    clarOptions.appendChild(btn);
  }
  clarBox.classList.remove("hidden");
}

function submitClarification(answer) {
  if (!activeClarificationId || !answer.trim()) return;
  socket.send(JSON.stringify({
    type: "clarification_response",
    requestId: activeClarificationId,
    answer: answer.trim(),
  }));
  clarBox.classList.add("hidden");
  clarInput.value = "";
  activeClarificationId = null;
}

clarSend.addEventListener("click", () => submitClarification(clarInput.value));

taskForm.addEventListener("submit", (e) => {
  e.preventDefault();
  const prompt = taskPrompt.value.trim();
  if (!prompt || !socket || socket.readyState !== WebSocket.OPEN) return;
  diffContainer.innerHTML = "";
  appendConsole(`You: ${prompt}`);
  socket.send(JSON.stringify({ type: "run_task", prompt, tokenBudget: 3000 }));
  taskPrompt.value = "";
});

function appendConsole(text, variant = "") {
  const card = document.createElement("div");
  card.className = `event-card ${variant ? "badge-" + variant : ""}`;
  card.textContent = text;
  eventStream.appendChild(card);
  eventStream.scrollTop = eventStream.scrollHeight;
}

function escapeHtml(str) {
  return String(str)
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;");
}

loadProviderStatus();
loadWorkspaceFiles();
connectWs();
