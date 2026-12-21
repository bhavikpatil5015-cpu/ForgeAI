package com.forge.ai.domain.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.util.UUID

@Serializable
enum class McpApprovalMode {
    AUTO,
    ASK_BEFORE_RUNNING
}

@Serializable
data class McpServerConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val encryptedToken: String = "",
    val enabled: Boolean = false,
    val approvalMode: McpApprovalMode = McpApprovalMode.ASK_BEFORE_RUNNING,
    val requiresAuth: Boolean = false,
    val isBuiltIn: Boolean = false,
    val oauthExpiresMs:Long=0,
    val encryptedRefresh:String="",
    val publicClient:String="",
    val tokenEndpoint:String=""
)

@Serializable
data class McpToolSchema(
    val serverId: String,
    val serverName: String,
    val name: String,
    val description: String,
    val inputSchemaJson: JsonObject,
    val method: String = "tools/call",
    val target: String = ""
)

data class McpServerRuntimeStatus(
    val serverId: String,
    val connected: Boolean = false,
    val toolCount: Int = 0,
    val latencyMs: Long = 0L,
    val lastError: String? = null,
    val sessionId: String? = null,
    val cachedUntilMs: Long = 0L
)

data class McpPendingApproval(
    val serverName: String,
    val toolName: String,
    val argumentsJson: String,
    val requestId: String = java.util.UUID.randomUUID().toString(),
    val agentSessionId: String = ""
)
