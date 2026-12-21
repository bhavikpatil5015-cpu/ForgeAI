package com.forge.ai.domain.cortex

import com.forge.ai.domain.agent.KadoRoutingPolicy
import kotlinx.serialization.json.*

class ToolSelector {
    fun select(r: CortexRequest, intent: Intent): Set<String> {
        if (!r.tools || !r.projectOpen && KadoRoutingPolicy.isCoding(r.prompt)) return emptySet()
        val s = normalized(r.prompt)
        val query = terms(s)
        if (Regex("""\b(do not|don.t|never|without|मत)\s+(use|run|call|delete|write|edit|remove|modify)\b""").containsMatchIn(s)) return emptySet()
        val allowed = mutableSetOf<String>()
        if (r.projectOpen && r.agent && (intent==Intent.Coding ||
            Regex("""\b(project|workspace|refactor|patch|edit|debug)\b|\.(kts?|java|py|dart|ts|js|css|html|json|xml|md)\b""").containsMatchIn(s))) {
            allowed += listOf("list_files", "read_file", "search_in_files")
            if (Regex("""\b(fix|implement|refactor|patch|edit|write|change|replace|update|create|add|modify|save)\b""").containsMatchIn(s))
                allowed += listOf("write_file","apply_patch")
        }
        if (r.agent && Regex("""\b(?:create|edit|write|modify|save|patch|read|open|list|update|add)\b""").containsMatchIn(s) &&
            Regex("""\S+\.(?:md|csv|txt|json|xml|html|css|yaml|yml|log|zip)\b""").containsMatchIn(s) && "https://" !in s)
            allowed+=listOf("list_files","read_file")
        if (r.agent && ("skill" in query || "skills" in query)) allowed += "use_skill"
        if (r.web && r.agent && intent == Intent.Research) allowed += listOf("web_search", "fetch_url")
        if (r.web && r.agent && Regex("""\b(browser|navigate|click|screenshot|webpage|scroll|tab|browse|open https)\b""").containsMatchIn(s)) {
            allowed += listOf("browser_navigate","browser_snapshot","browser_scroll","browser_extract","browser_tab")
            if (Regex("""\b(click|press|follow|tap)\b""").containsMatchIn(s)) allowed += "browser_click"
            if (Regex("""\b(type|fill|select|enter)\b""").containsMatchIn(s)) allowed += "browser_type"
        }
        if (r.agent && (intent == Intent.ToolExecution && "mcp" !in query && "browser" !in query && "skill" !in query || Regex("""\b(workspace|files?|folders?|directories|directory|project|archive|zip|documents?|repository|dependencies|manifest|readme|diff)\b""").containsMatchIn(s))) {
            allowed += listOf("list_files", "read_file")
            val actions = mapOf(
                "search|find" to "search_in_files", "structure|tree" to "get_project_structure",
                "dependencies" to "inspect_dependencies", "diff" to "get_file_diff",
                "delete|remove|हटाओ" to "delete_file", "rename" to "rename_file",
                "write|edit|save|update|modify|replace|लिखो|likho" to "write_file", "patch" to "apply_patch",
                "restore" to "restore_file_version", "unzip|extract" to "unzip_archive",
                "zip|compress" to "create_zip"
            )
            actions.forEach { (pattern, name) -> if (Regex("""\b($pattern)\b""").containsMatchIn(s)) allowed += name }
            if (Regex("""\b(create|make|banao)\b""").containsMatchIn(s)) allowed += when {
                "folder" in s || "directory" in s -> "create_directory"
                "project" in s -> "create_project"
                else -> "write_file"
            }
        }
        if ("read_file" in allowed && Regex("""\b(inspect|explore|locate|audit|analyze|review)\b""").containsMatchIn(s))
            allowed+=listOf("search_in_files","get_project_structure")
        if (r.agent && "read_file" in allowed) {
            if (Regex("""\b(create|make|build|banao|add|write|modify|update|edit|change|replace|patch|likho)\b""").containsMatchIn(s))
                allowed += listOf("write_file","create_directory","apply_patch","search_in_files","get_file_diff")
            if (Regex("""\b(unzip|extract|archive|compress|zip)\b""").containsMatchIn(s)) allowed+=listOf("unzip_archive","create_zip")
        }
        val remote = r.remoteNames.filter { (name, original) ->
            val parts = terms(original)
            val exact = normalized(name) in s || normalized(original) in query ||
                ('_' in original && normalized(original) in s)
            val overlap = parts.intersect(query).size
            val hint=r.hints[name].orEmpty()
            val semantic = "mcp" in query && terms(hint).intersect(query - "mcp").size>=2
            val relevant = exact || semantic || overlap >= 2 || (overlap > 0 && "mcp" in query)
            val network = Regex("web|fetch|browse|search", RegexOption.IGNORE_CASE).containsMatchIn("$original $hint")
            relevant && ("mcp" in query || normalized(name) in s || normalized(original) in s) && (r.web || !network) && (r.agent || intent == Intent.ToolExecution || "mcp" in query || normalized(name) in s)
        }
        return allowed.intersect(r.localNames) + remote.keys
    }

    companion object {
        fun permitted(name:String, tools:Boolean, agent:Boolean, web:Boolean):Boolean =
            tools && agent && name!="run_shell" && (web || !(name.startsWith("mcp_") ||
                name.startsWith("browser_") || name.startsWith("web_") || name.startsWith("map_") || name=="fetch_url"))

        private fun accepts(value:JsonElement, schema:JsonObject,depth:Int):Boolean {
            if(depth>8 || schema["enum"]?.jsonArray?.contains(value)==false) return false
            val type=schema["type"]?.jsonPrimitive?.contentOrNull
            return when(type) {
                "object" -> value is JsonObject && fields(value,schema,depth+1)
                "array" -> value is JsonArray && value.size<=512 && value.all {
                    accepts(it,schema["items"] as? JsonObject ?: buildJsonObject {},depth+1)
                }
                "string" -> value is JsonPrimitive && value.isString &&
                    value.content.length in (schema["minLength"]?.jsonPrimitive?.intOrNull ?: 0)..(schema["maxLength"]?.jsonPrimitive?.intOrNull ?: Int.MAX_VALUE)
                "number","integer" -> value is JsonPrimitive && !value.isString &&
                    (type!="integer" || value.longOrNull!=null) && value.doubleOrNull?.let {
                        it.isFinite() && it >= (schema["minimum"]?.jsonPrimitive?.doubleOrNull ?: -Double.MAX_VALUE) &&
                            it <= (schema["maximum"]?.jsonPrimitive?.doubleOrNull ?: Double.MAX_VALUE)
                    }==true
                "boolean" -> value is JsonPrimitive && !value.isString && value.booleanOrNull!=null
                "null" -> value==JsonNull
                else -> type==null
            }
        }
        private fun fields(args:JsonObject,schema:JsonObject,depth:Int):Boolean {
            val properties=schema["properties"] as? JsonObject
            return args.size<=128 && schema["required"]?.jsonArray.orEmpty().all { it.jsonPrimitive.content in args } &&
                args.all { (k,v) ->
                    val field=properties?.get(k) as? JsonObject
                    if(field==null) schema["additionalProperties"]!=JsonPrimitive(false) else accepts(v,field,depth)
                }
        }
        fun valid(raw: String, schema: JsonObject): Boolean = runCatching {
            raw.length<=131072 && fields(Json.parseToJsonElement(raw).jsonObject,schema,0)
        }.getOrDefault(false)
    }
}
