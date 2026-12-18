package com.forge.ai

import com.forge.ai.domain.agent.SkillManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SkillManagerTest {

    @Test
    fun `parses YAML frontmatter and markdown body cleanly`() {
        val raw = """
            ---
            name: custom-audit
            description: Audits Kotlin files for bugs.
            triggers: kotlin, audit, bug
            ---
            1. Check nullability.
            2. Verify tests.
        """.trimIndent()

        val parsed = SkillManager.parseSkillMarkdown("custom-audit", raw)
        assertNotNull(parsed)
        assertEquals("custom-audit", parsed?.name)
        assertEquals("Audits Kotlin files for bugs.", parsed?.description)
        assertEquals(listOf("kotlin", "audit", "bug"), parsed?.triggers)
        assertTrue(parsed?.body?.contains("Check nullability.") == true)
    }

    @Test
    fun `seeds three starter skills without overwriting user edits`() {
        val tempDir = Files.createTempDirectory("forge_skills_test").toFile()
        try {
            val manager = SkillManager(tempDir)
            val ids = manager.skills.value.map { it.id }.toSet()
            assertEquals(setOf("repo-zip-audit", "android-compose-fix", "code-review"), ids)

            val editedFile = File(tempDir, "code-review/SKILL.md")
            editedFile.writeText(
                """
                ---
                name: code-review
                description: Custom user review skill
                triggers: review, diff
                ---
                Always check edge cases first.
                """.trimIndent()
            )

            val reloaded = SkillManager(tempDir)
            val review = reloaded.skills.value.first { it.id == "code-review" }
            assertEquals("Custom user review skill", review.description)
            assertTrue(review.body.contains("Always check edge cases first."))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `toggle persists and keyword matching caps at 2 enabled skills`() {
        val tempDir = Files.createTempDirectory("forge_skills_match_test").toFile()
        try {
            val manager = SkillManager(tempDir)
            val matchedAll = manager.matchSkills("Please unzip this android repo and review the compose bug")
            assertEquals(2, matchedAll.size)

            assertTrue(manager.matchSkills("What is the capital of France?").isEmpty())

            val firstId = matchedAll.first().id
            manager.toggleSkill(firstId)
            val reloaded = SkillManager(tempDir)
            assertFalse(reloaded.skills.value.first { it.id == firstId }.enabled)

            val matchedAfterDisable = reloaded.matchSkills("Please unzip this android repo and review the compose bug")
            assertFalse(matchedAfterDisable.any { it.id == firstId })
            assertTrue(matchedAfterDisable.size <= 2)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
