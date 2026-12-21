package com.forge.ai.data.remote

data class ShellExecResult(val ok: Boolean, val exitCode: Int, val stdout: String, val stderr: String, val durationMs: Long)
