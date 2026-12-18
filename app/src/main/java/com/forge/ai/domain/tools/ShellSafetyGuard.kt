package com.forge.ai.domain.tools

enum class ShellSafetyTier {
    SAFE_AUTO,
    CONFIRM_REQUIRED,
    BLOCKED
}

data class ShellSafetyResult(
    val tier: ShellSafetyTier,
    val reason: String
)

object ShellSafetyGuard {

    private val BLOCKED_PATTERNS = listOf(
        Regex("(^|\\s)sudo(\\s|$)"),
        Regex("(^|\\s)su(\\s|$)"),
        Regex("rm\\s+-[a-zA-Z]*r[a-zA-Z]*f[a-zA-Z]*\\s+(/|~|\\*)"),
        Regex("rm\\s+-[a-zA-Z]*f[a-zA-Z]*r[a-zA-Z]*\\s+(/|~|\\*)"),
        Regex("(^|\\s)mkfs(\\.\\w+)?(\\s|$)"),
        Regex("(^|\\s)dd\\s+"),
        Regex("(^|\\s)(shutdown|reboot|poweroff|halt)(\\s|$)"),
        Regex("chmod\\s+777\\s+/"),
        Regex(":\\(\\)\\s*\\{"),
        Regex("(curl|wget)\\b[^|]*\\|\\s*(sh|bash|zsh)"),
        Regex("(/system/|/data/data/|/etc/passwd|/etc/shadow|/proc/|/sys/)")
    )

    private val CHAIN_OPERATORS = Regex("[;&|`]|\\$\\(")

    fun classify(rawCommand: String): ShellSafetyResult {
        val cmd = rawCommand.trim()
        if (cmd.isEmpty()) {
            return ShellSafetyResult(ShellSafetyTier.BLOCKED, "Empty command")
        }

        for (pattern in BLOCKED_PATTERNS) {
            if (pattern.containsMatchIn(cmd)) {
                return ShellSafetyResult(ShellSafetyTier.BLOCKED, "Blocked dangerous or out-of-workspace system command")
            }
        }

        if (CHAIN_OPERATORS.containsMatchIn(cmd)) {
            return ShellSafetyResult(ShellSafetyTier.CONFIRM_REQUIRED, "Chained shell command requires confirmation")
        }

        val tokens = cmd.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val base = tokens.firstOrNull()?.substringAfterLast('/') ?: ""

        val isSafeReadOnly = when (base) {
            "ls", "pwd", "cat", "head", "tail", "wc", "grep", "which" -> true
            "unzip" -> tokens.contains("-l")
            "find" -> tokens.none { it == "-delete" || it == "-exec" || it == "-execdir" || it == "-ok" }
            "python", "python3", "node" -> tokens.size == 2 && (tokens[1] == "--version" || tokens[1] == "-V" || tokens[1] == "-v")
            "git" -> tokens.getOrNull(1) in setOf("status", "diff", "log", "branch")
            else -> false
        }

        return if (isSafeReadOnly) {
            ShellSafetyResult(ShellSafetyTier.SAFE_AUTO, "Read-only command")
        } else {
            ShellSafetyResult(ShellSafetyTier.CONFIRM_REQUIRED, "Mutating or script command requires confirmation")
        }
    }
}
