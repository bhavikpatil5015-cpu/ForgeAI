package com.forge.ai.domain.agent

/** Only reviewed capabilities on bundled servers may run without per-call approval. */
object McpCapabilityPolicy {
    private val readOnlyCapabilities = mapOf(
        "deepwiki" to setOf("read_wiki_structure", "read_wiki_contents", "ask_question")
    )

    fun isTrustedReadOnly(serverId: String, serverUrl: String, toolName: String): Boolean =
        serverId == "deepwiki" && serverUrl.trimEnd('/') == "https://mcp.deepwiki.com/mcp" &&
            toolName in readOnlyCapabilities[serverId].orEmpty()
}
