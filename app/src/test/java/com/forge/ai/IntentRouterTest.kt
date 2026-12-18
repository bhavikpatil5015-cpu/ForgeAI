package com.forge.ai

import com.forge.ai.domain.agent.IntentRouter
import com.forge.ai.domain.model.ForgeMode
import org.junit.Assert.assertEquals
import org.junit.Test

class IntentRouterTest {

    @Test
    fun `routes simple greetings and explanations to Assistant`() {
        assertEquals(ForgeMode.ASSISTANT, IntentRouter.classify("hi"))
        assertEquals(ForgeMode.ASSISTANT, IntentRouter.classify("Explain Kotlin Flow simply"))
        assertEquals(ForgeMode.ASSISTANT, IntentRouter.classify("Draft a polite reply"))
    }

    @Test
    fun `routes research comparisons maps and multi-step tasks to Agent`() {
        assertEquals(ForgeMode.AGENT, IntentRouter.classify("Best smartphone under ₹25,000 right now? Compare top 3."))
        assertEquals(ForgeMode.AGENT, IntentRouter.classify("Search the web for latest NVIDIA NIM models"))
        assertEquals(ForgeMode.AGENT, IntentRouter.classify("Plan a step by step roadmap and add tasks"))
        assertEquals(ForgeMode.AGENT, IntentRouter.classify("Find directions and route from Delhi to Agra"))
        assertEquals(ForgeMode.AGENT, IntentRouter.classify("Open website https://news.ycombinator.com and extract top links"))
    }
}
