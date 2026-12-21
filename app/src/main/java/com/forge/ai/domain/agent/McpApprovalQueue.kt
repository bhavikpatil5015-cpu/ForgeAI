package com.forge.ai.domain.agent

import com.forge.ai.domain.model.McpPendingApproval
import kotlinx.coroutines.CompletableDeferred

/** Keeps approvals scoped to their request and session, including concurrent agent runs. */
class McpApprovalQueue {
    private val pending = linkedMapOf<String, Pair<McpPendingApproval, CompletableDeferred<Boolean>>>()

    @Synchronized fun enqueue(request: McpPendingApproval): CompletableDeferred<Boolean> {
        require(request.requestId !in pending)
        return CompletableDeferred<Boolean>().also { pending[request.requestId] = request to it }
    }

    @Synchronized fun current(): McpPendingApproval? = pending.values.firstOrNull()?.first

    @Synchronized fun resolve(requestId: String, approved: Boolean): Boolean {
        val first = pending.entries.firstOrNull() ?: return false
        if (first.key != requestId) return false
        pending.remove(requestId)?.second?.complete(approved)
        return true
    }

    @Synchronized fun cancel(requestId: String) {
        pending.remove(requestId)?.second?.cancel()
    }
}
