package com.forge.ai.domain.tools

import com.forge.ai.domain.agent.SkillManager
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class UseSkillTool(
    private val skillManager: SkillManager,
    private val grants:Set<String> = emptySet()
) : AgentTool {
    override val name: String = "use_skill"
    override val description: String =
        "Autonomously list available SKILL.md agent skills (action=list) or load a skill's instructions (action=load, skill_id=...) to apply its expertise."

    override val parametersSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("action") {
                put("type", "string")
                put("description", "One of: list, load")
            }
            putJsonObject("skill_id") {
                put("type", "string")
                put("description", "Skill ID or name to load (required for action=load)")
            }
        }
        put("required", buildJsonArray { add(JsonPrimitive("action")) })
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val action = args["action"]?.jsonPrimitive?.contentOrNull?.lowercase()?.trim().orEmpty()
        val allSkills = skillManager.skills.value

        return when (action) {
            "list" -> {
                if (allSkills.isEmpty()) ToolResult("No skills installed.")
                else ToolResult(allSkills.joinToString("\n") { s ->
                    val status = if (s.enabled) "enabled" else "disabled"
                    "- ${s.id} (${s.name}, $status): ${s.description}"
                })
            }
            "load" -> {
                val query = args["skill_id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val match = allSkills.singleOrNull {
                    it.id.equals(query, ignoreCase = true) || it.name.equals(query, ignoreCase = true)
                } ?: return ToolResult("Skill '$query' not found or ambiguous. Call action=list to see available IDs.", isError = true)

                val chain=skillManager.resolve(match.id,grants)
                if (chain.isEmpty()) ToolResult("Skill disabled, incompatible or permission missing",true)
                else ToolResult(SkillManager.formatForSystemPrompt(chain))
            }
            else -> ToolResult("Invalid action '$action'. Use 'list' or 'load'.", isError = true)
        }
    }
}
