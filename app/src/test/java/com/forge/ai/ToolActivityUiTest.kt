package com.forge.ai

import com.forge.ai.domain.model.ToolExecutionLog
import com.forge.ai.domain.model.ToolStatus
import com.forge.ai.ui.components.formatShortModelLabel
import com.forge.ai.ui.components.formatToolDuration
import com.forge.ai.ui.components.groupConsecutiveToolLogs
import com.forge.ai.ui.components.humanizeToolLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class ToolActivityUiTest {

    @Test
    fun `humanizes workspace and mcp tool labels cleanly`() {
        assertEquals("Listed workspace files", humanizeToolLabel("Workspace · list_files", "{}"))
        assertEquals(
            "Extracted app.zip",
            humanizeToolLabel("Workspace · unzip_archive", """{"zip_path":"uploads/app.zip"}""")
        )
        assertEquals(
            "Read README.md",
            humanizeToolLabel("Workspace · read_file", """{"path":"docs/README.md"}""")
        )
        assertEquals(
            "Searched \"failover\"",
            humanizeToolLabel("Workspace · search_in_files", """{"query":"failover"}""")
        )
        assertEquals(
            "DeepWiki · facebook/react",
            humanizeToolLabel("DeepWiki · ask_wiki_question", """{"repoName":"facebook/react"}""")
        )
    }

    @Test
    fun `groups consecutive identical tool calls and formats model label`() {
        val logs = listOf(
            ToolExecutionLog(toolName = "Workspace · list_files", argumentsJson = "{}", status = ToolStatus.SUCCESS, durationMs = 4),
            ToolExecutionLog(toolName = "Workspace · list_files", argumentsJson = "{}", status = ToolStatus.SUCCESS, durationMs = 5),
            ToolExecutionLog(toolName = "Workspace · list_files", argumentsJson = "{}", status = ToolStatus.SUCCESS, durationMs = 3),
            ToolExecutionLog(
                toolName = "Workspace · read_file",
                argumentsJson = """{"path":"Main.kt"}""",
                status = ToolStatus.SUCCESS,
                durationMs = 12
            )
        )
        val grouped = groupConsecutiveToolLogs(logs)
        assertEquals(2, grouped.size)
        assertEquals("Listed workspace files", grouped[0].label)
        assertEquals(3, grouped[0].count)
        assertEquals(12L, grouped[0].totalDurationMs)
        assertEquals("Read Main.kt", grouped[1].label)
        assertEquals(1, grouped[1].count)

        assertEquals("20 ms", formatToolDuration(20))
        assertEquals("8.7s", formatToolDuration(8700))
        assertEquals("openrouter/free", formatShortModelLabel("openrouter/free"))
        assertEquals("glm-5.3", formatShortModelLabel("z-ai/glm-5.3:free"))
        assertEquals("flint-v1.1", formatShortModelLabel("recursive/flint-v1.1:free"))
    }
}
