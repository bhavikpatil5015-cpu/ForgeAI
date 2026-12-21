package com.forge.ai.domain.agent

import com.forge.ai.domain.model.InferenceFunctionCall
import com.forge.ai.domain.model.InferenceToolCall
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

object ToolCallJsonRescue {
    private val json = Json { ignoreUnknownKeys = true }
    private val FENCE_REGEX = Regex("```(?:json)?\\s*\\r?\\n([\\s\\S]*?)```", RegexOption.IGNORE_CASE)

    fun rescueToolCallsFromText(
        content: String,
        availableToolNames: Set<String>
    ): List<InferenceToolCall> {
        if (content.isBlank() || availableToolNames.isEmpty()) return emptyList()

        val candidates = mutableListOf<String>()
        FENCE_REGEX.findAll(content).forEach { m ->
            candidates.add(m.groupValues[1].trim())
        }
        val trimmed = content.trim()
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            candidates.add(trimmed)
        } else {
            // Also probe inline JSON object if present
            val firstBrace = trimmed.indexOf('{')
            val lastBrace = trimmed.lastIndexOf('}')
            if (firstBrace >= 0 && lastBrace > firstBrace) {
                candidates.add(trimmed.substring(firstBrace, lastBrace + 1))
            }
        }

        val rescued = mutableListOf<InferenceToolCall>()
        for (raw in candidates.distinct()) {
            val element = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: continue
            when (element) {
                is JsonObject -> {
                    val arrayCalls = element["tool_calls"]?.let { runCatching { it.jsonArray }.getOrNull() }
                    if (arrayCalls != null) {
                        arrayCalls.forEach { item ->
                            runCatching { item.jsonObject }.getOrNull()?.let { obj ->
                                parseSingleCall(obj, availableToolNames)?.let(rescued::add)
                            }
                        }
                    } else {
                        parseSingleCall(element, availableToolNames)?.let(rescued::add)
                    }
                }
                is JsonArray -> {
                    element.forEach { item ->
                        runCatching { item.jsonObject }.getOrNull()?.let { obj ->
                            parseSingleCall(obj, availableToolNames)?.let(rescued::add)
                        }
                    }
                }
                else -> Unit
            }
            if (rescued.isNotEmpty()) break
        }
        return rescued
    }

    private fun parseSingleCall(
        obj: JsonObject,
        availableToolNames: Set<String>
    ): InferenceToolCall? {
        val rawName = obj["name"]?.jsonPrimitive?.contentOrNull
            ?: obj["tool"]?.jsonPrimitive?.contentOrNull
            ?: obj["function"]?.let { runCatching { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }.getOrNull() }
            ?: return null

        val resolvedName = resolveToolName(rawName.trim(), availableToolNames) ?: return null
        val argsElement = obj["arguments"]
            ?: obj["args"]
            ?: obj["parameters"]
            ?: obj["function"]?.let { runCatching { it.jsonObject["arguments"] }.getOrNull() }

        val argsJson = when {
            argsElement == null -> "{}"
            argsElement is JsonObject -> argsElement.toString()
            else -> argsElement.jsonPrimitive.contentOrNull?.takeIf { it.trim().startsWith("{") } ?: "{}"
        }

        return InferenceToolCall(
            id = "rescue_${UUID.randomUUID().toString().take(8)}",
            type = "function",
            function = InferenceFunctionCall(name = resolvedName, arguments = argsJson)
        )
    }

    private fun resolveToolName(rawName: String, availableToolNames: Set<String>): String? {
        if (rawName in availableToolNames) return rawName
        return availableToolNames.firstOrNull { it.endsWith("_$rawName") || it.endsWith("__$rawName") }
    }
}
