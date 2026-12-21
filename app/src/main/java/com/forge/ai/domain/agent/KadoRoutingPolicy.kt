package com.forge.ai.domain.agent

object KadoRoutingPolicy {
    private val coding = Regex(
        """\b(?:write|generate|create|implement|refactor|debug|fix|review|build)\b.{0,70}\b(?:code|script|app|software|function|class|tests?|repository|compiler|stack trace|bug)\b""",
        RegexOption.IGNORE_CASE
    )

    fun isCoding(prompt: String): Boolean = coding.containsMatchIn(prompt)

    const val UNSUPPORTED_CODING = "Kado Agent Mode supports general tasks. Autonomous software development is unavailable."
}
