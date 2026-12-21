package com.forge.ai

import com.forge.ai.ui.screens.matchesSetting
import com.forge.ai.ui.components.splitMarkdownSegments
import com.forge.ai.ui.components.stripThinkingTags
import org.junit.Assert.*
import org.junit.Test
import com.forge.ai.domain.model.ToolExecutionLog
import com.forge.ai.domain.model.ToolStatus
import com.forge.ai.ui.screens.nearTail
import com.forge.ai.ui.screens.cleanTextForSpeech
import com.forge.ai.ui.components.operationLabel
import com.forge.ai.ui.components.statusLabel
import com.forge.ai.ui.components.moreLinesLabel

class Phase24UiTest {
    @Test fun timeline() {
        val read=ToolExecutionLog(toolName="Workspace · read_file",argumentsJson="{}")
        assertEquals("Reading file",operationLabel(read))
        assertEquals("Unconfirmed",statusLabel(read.status,false))
        assertEquals("Running",statusLabel(read.status,true))
        assertEquals("Blocked",statusLabel(ToolStatus.BLOCKED,false))
        assertEquals("Cancelled",statusLabel(ToolStatus.CANCELLED,false))
        assertEquals("Failed",statusLabel(ToolStatus.ERROR,false))
        assertEquals("Completed",statusLabel(ToolStatus.SUCCESS,false))
        assertEquals("MCP · Docs · read_file",operationLabel(read.copy(toolName="Docs · read_file")))
        val write=read.copy(toolName="Workspace · write_file",argumentsJson="""{"path":"a.txt"}""")
        assertEquals("Writing file",operationLabel(write))
        assertEquals("Created file",operationLabel(write.copy(status=ToolStatus.SUCCESS)))
        assertEquals("Editing file",operationLabel(write.copy(argumentsJson="""{"expected_revision":"abc"}""")))
    }
    @Test fun outputAndScrolling() {
        assertNull(moreLinesLabel(12,false))
        assertEquals("Show all 78 lines (66 more)",moreLinesLabel(78,false))
        assertEquals("Show fewer lines",moreLinesLabel(78,true))
        assertFalse(nearTail(4,6,1500,64))
        assertFalse(nearTail(2,6,0,64))
        assertTrue(nearTail(4,6,32,64))
        assertEquals("Visible",cleanTextForSpeech("Visible<think>hidden"))
    }
    @Test fun settingsSearch() {
        assertTrue(matchesSetting("  CORTEX  auto ","Intelligence","Forge Cortex","Auto off on"))
        assertTrue(matchesSetting("server","Capabilities","MCP & Connections","Servers OAuth approvals"))
        assertFalse(matchesSetting("language","Intelligence","Forge Cortex","Auto off on"))
        assertTrue(matchesSetting("","Application","About","version"))
    }
    @Test fun visibleAnswer() {
        assertEquals("Answer",stripThinkingTags("<think>private</think>Answer"))
        assertEquals("",stripThinkingTags("<think>unfinished"))
    }
    @Test fun tableInText() {
        val blocks=splitMarkdownSegments("Intro\n\n| Name | Size |\n| --- | --- |\n| A | 7 |\n\nEnd")
        assertTrue(blocks.any { it.first && "Size" in it.second })
        assertTrue(blocks.last().second.contains("End"))
    }
}
