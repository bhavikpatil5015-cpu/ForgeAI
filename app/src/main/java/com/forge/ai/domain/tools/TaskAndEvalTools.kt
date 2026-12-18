package com.forge.ai.domain.tools

import com.forge.ai.data.local.WorkspaceRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.time.Instant
import java.util.UUID

class ManageTasksTool(
    private val workspace: WorkspaceRepository
) : AgentTool {
    override val name: String = "manage_tasks"
    override val description: String =
        "Create, list, or toggle completion of tasks on the Forge Task Board."

    override val parametersSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("action") {
                put("type", "string")
                put("description", "One of: add, list, toggle")
            }
            putJsonObject("title") {
                put("type", "string")
                put("description", "Task title (required for 'add')")
            }
            putJsonObject("details") {
                put("type", "string")
                put("description", "Optional task details (for 'add')")
            }
            putJsonObject("task_id") {
                put("type", "string")
                put("description", "Task ID (required for 'toggle')")
            }
        }
        put("required", buildJsonArray { add(JsonPrimitive("action")) })
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val action = args["action"]?.jsonPrimitive?.contentOrNull?.lowercase()?.trim().orEmpty()
        return when (action) {
            "add" -> {
                val title = args["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (title.isBlank()) return ToolResult("'title' is required for action=add.", isError = true)
                val details = args["details"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val created = workspace.addTask(title, details)
                ToolResult("Added task [${created.id}]: ${created.title}")
            }
            "list" -> {
                val tasks = workspace.tasks.value
                if (tasks.isEmpty()) ToolResult("No tasks on the Task Board.")
                else ToolResult(tasks.joinToString("\n") { task ->
                    val box = if (task.isCompleted) "[x]" else "[ ]"
                    "$box (${task.id}) ${task.title}" + if (task.details.isNotBlank()) " — ${task.details}" else ""
                })
            }
            "toggle" -> {
                val id = args["task_id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val updated = workspace.toggleTask(id)
                    ?: return ToolResult("Task '$id' not found.", isError = true)
                val state = if (updated.isCompleted) "completed" else "open"
                ToolResult("Marked task [${updated.id}] '${updated.title}' as $state.")
            }
            else -> ToolResult("Unknown action '$action'. Use add, list, or toggle.", isError = true)
        }
    }
}

class UtilityRunnerTool : AgentTool {
    private val prettyJson = Json { prettyPrint = true }

    override val name: String = "run_utility"
    override val description: String =
        "Run deterministic utilities: math expression evaluation (op=math), JSON formatting/validation (op=format_json), or timestamp/UUID generation (op=now_uuid)."

    override val parametersSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("op") {
                put("type", "string")
                put("description", "Operation: math, format_json, or now_uuid")
            }
            putJsonObject("input") {
                put("type", "string")
                put("description", "Math expression or JSON string")
            }
        }
        put("required", buildJsonArray { add(JsonPrimitive("op")) })
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val op = args["op"]?.jsonPrimitive?.contentOrNull?.lowercase()?.trim().orEmpty()
        val input = args["input"]?.jsonPrimitive?.contentOrNull.orEmpty()

        return when (op) {
            "math" -> runCatching {
                val result = MathExpressionEvaluator.evaluate(input)
                ToolResult("$input = $result")
            }.getOrElse { err ->
                ToolResult("Math error: ${err.message}", isError = true)
            }
            "format_json" -> runCatching {
                val element = Json.parseToJsonElement(input)
                ToolResult(prettyJson.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), element))
            }.getOrElse { err ->
                ToolResult("Invalid JSON: ${err.message}", isError = true)
            }
            "now_uuid" -> {
                ToolResult("UTC: ${Instant.now()}\nUUID: ${UUID.randomUUID()}")
            }
            else -> ToolResult("Unsupported op '$op'. Use math, format_json, or now_uuid.", isError = true)
        }
    }
}

object MathExpressionEvaluator {
    fun evaluate(expression: String): Double {
        val expr = expression.replace("\\s+".toRegex(), "")
        require(expr.isNotEmpty()) { "Empty expression" }
        return Parser(expr).parse()
    }

    private class Parser(private val str: String) {
        private var pos = -1
        private var ch = 0

        private fun nextChar() {
            ch = if (++pos < str.length) str[pos].code else -1
        }

        private fun eat(charToEat: Int): Boolean {
            if (ch == charToEat) {
                nextChar()
                return true
            }
            return false
        }

        fun parse(): Double {
            nextChar()
            val x = parseExpression()
            if (pos < str.length) throw IllegalArgumentException("Unexpected character: ${ch.toChar()}")
            return x
        }

        private fun parseExpression(): Double {
            var x = parseTerm()
            while (true) {
                when {
                    eat('+'.code) -> x += parseTerm()
                    eat('-'.code) -> x -= parseTerm()
                    else -> return x
                }
            }
        }

        private fun parseTerm(): Double {
            var x = parseFactor()
            while (true) {
                when {
                    eat('*'.code) -> x *= parseFactor()
                    eat('/'.code) -> {
                        val denom = parseFactor()
                        require(denom != 0.0) { "Division by zero" }
                        x /= denom
                    }
                    eat('%'.code) -> x %= parseFactor()
                    else -> return x
                }
            }
        }

        private fun parseFactor(): Double {
            if (eat('+'.code)) return parseFactor()
            if (eat('-'.code)) return -parseFactor()

            val startPos = pos
            val x: Double
            if (eat('('.code)) {
                x = parseExpression()
                require(eat(')'.code)) { "Missing closing ')'" }
            } else if (ch in '0'.code..'9'.code || ch == '.'.code) {
                while (ch in '0'.code..'9'.code || ch == '.'.code) nextChar()
                x = str.substring(startPos, pos).toDouble()
            } else {
                throw IllegalArgumentException("Unexpected token at position $pos")
            }

            return if (eat('^'.code)) Math.pow(x, parseFactor()) else x
        }
    }
}
