package com.forge.ai.domain.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class SkillCategory(val label: String) {
    RESEARCH("Research"),
    DESIGN("Design"),
    OFFICE("Office"),
    MARKETING("Marketing"),
    EXPERT("Expert")
}

@Serializable
data class ForgeSkill(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val roleBadge: String,
    val category: SkillCategory,
    val description: String,
    val instructions: String,
    val isEnabled: Boolean = false,
    val isCustom: Boolean = false
)
