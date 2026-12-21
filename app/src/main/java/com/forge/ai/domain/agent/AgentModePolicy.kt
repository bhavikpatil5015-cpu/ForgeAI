package com.forge.ai.domain.agent

import com.forge.ai.domain.model.ForgeMode

object AgentModePolicy {
    fun modeForSend(agentModeEnabled: Boolean): ForgeMode =
        if (agentModeEnabled) ForgeMode.AGENT else ForgeMode.ASSISTANT
}
