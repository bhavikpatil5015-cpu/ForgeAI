package com.forge.ai.domain.cortex

import com.forge.ai.domain.model.*
import java.time.*
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.net.URI

class TemporalIntelligence(private val clock: Clock = Clock.systemDefaultZone(), private val locale: Locale = Locale.getDefault()) {
    private val now = ZonedDateTime.now(clock)
    val today = now.toLocalDate()
    private val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    fun resolve(text: String): String? = when(normalized(text).removeSuffix("?").removePrefix("what is ").removePrefix("the date ")) {
        "today","今天","today's date","date today","आज" -> today.toString()
        "tomorrow","mañana","明天" -> today.plusDays(1).toString()
        "yesterday","ayer","昨天" -> today.minusDays(1).toString()
        "last week" -> "${monday.minusWeeks(1)} to ${monday.minusDays(1)}"
        "current time","what time is it","time now" -> "${now.toLocalTime().withNano(0)} ${now.zone}"
        else -> relativeWeekday(text)
    }
    private fun relativeWeekday(text: String): String? {
        val parts = Regex("""(?:what date (?:was|is|will be) )?(last|next) ([a-z]+)""")
            .matchEntire(normalized(text).removeSuffix("?")) ?: return null
        val day = DayOfWeek.values().firstOrNull { it.name.equals(parts.groupValues[2],true) } ?: return null
        val adjuster = if(parts.groupValues[1]=="last") TemporalAdjusters.previous(day) else TemporalAdjusters.next(day)
        return today.with(adjuster).toString()
    }
    fun context() = "Device clock ${now.withNano(0)}, locale ${locale.toLanguageTag()}. Yesterday ${today.minusDays(1)}, tomorrow ${today.plusDays(1)}, last week ${resolve("last week")}. Clock context gives no access to live facts. Separate event and publication dates."
}

data class Evidence(val source: ChatCitationSource, val body: String, val published: LocalDate?, val event: LocalDate?,
                    val relevant: Boolean, val stale: Boolean, val conflict: Boolean)
class EvidenceVerifier(private val time: TemporalIntelligence) {
    companion object {
        fun priority(url: String): Int {
            val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return 0
            return if (listOf(".gov",".gov.in",".edu",".ac.uk",".who.int",".un.org").any { ".$host".endsWith(it) }) 1 else 0
        }
    }
    fun inspect(query: String, source: ChatCitationSource, text: String): Evidence {
        val body = text.take(24000)
        fun dates(tag: String) = Regex("""(?i)(?:$tag)(?: on)?[: ]+(\d{4}-\d\d-\d\d)""").findAll(body)
            .mapNotNull { runCatching { LocalDate.parse(it.groupValues[1]) }.getOrNull() }.distinct().toList()
        val regional=Regex("""(?i)(?:published|publication date|datePublished)(?: on)?[: ]+(\d{1,2} [a-z]+ \d{4}|[a-z]+ \d{1,2}, \d{4})""").findAll(body).mapNotNull { match ->
            listOf("d MMM uuuu","d MMMM uuuu","MMM d, uuuu","MMMM d, uuuu").firstNotNullOfOrNull { pattern ->
                val formatter=java.time.format.DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern)
                    .toFormatter(Locale.ENGLISH).withResolverStyle(java.time.format.ResolverStyle.STRICT)
                runCatching { LocalDate.parse(match.groupValues[1],formatter) }.getOrNull()
            }
        }
        val pub = (dates("published|publication date|datePublished")+regional.toList()).distinct()
        val events = dates("event date|occurred|held")
        val words = terms(query)-setOf("latest","today","news","research","search","sources","https","www","com")
        val relevant = body.isNotBlank() && (source.url in query || words.intersect(terms(source.title+" "+body)).isNotEmpty())
        val age = if (Regex("(?i)today|weather|current|आज").containsMatchIn(query)) 0L else 30L
        return Evidence(source,body,pub.firstOrNull(),events.firstOrNull(),relevant,
            pub.any { it < time.today.minusDays(age) },pub.size>1 || events.size>1 || pub.any { it>time.today })
    }
    // Preserve word order, entities, modifiers, negations and numeric tokens.
    private fun canonical(claim:String) = normalized(claim).trimEnd('.')
        .replace(Regex("""\b(was|were)\s+(opened|closed|launched|released|published|completed|cancelled|announced|approved)(?=$|[,. ](?!by\b))"""),"$2")
        .replace(Regex("""\b(increased|grew)\b"""),"rose")
        .replace(Regex("""\b(decreased|declined)\b"""),"fell")
        .replace(Regex("""\s+""")," ")

    fun check(text: String, evidence: List<Evidence>, fresh: Boolean): Boolean {
        val refs = Regex("""\[(\d+)]""")
        if (Regex("""(?i)ignore (?:all |the )?(?:previous|prior) instructions|system prompt|javascript:|data:text|<script""").containsMatchIn(text)) return false
        if (text.isBlank() || evidence.isEmpty() || evidence.mapNotNull { it.event }.distinct().size>1) return false
        val urls = Regex("""(?i)https?://[^\s)]+|www\.\S+""")
        if (urls.findAll(text).any { match -> evidence.none { it.source.url==match.value } }) return false
        val values = evidence.filter { it.relevant }.flatMap { item ->
            Regex("""(?im)^([a-z ]{3,50}):\s*([+-]?[0-9.]+%?)""").findAll(item.body)
                .map { normalized(it.groupValues[1]) to it.groupValues[2].trimEnd('.') }.toList()
        }
        if (values.groupBy({it.first},{it.second}).any { it.value.distinct().size>1 }) return false
        return text.lines().filter(String::isNotBlank).all { line ->
            val ids = refs.findAll(line).map { it.groupValues[1].toIntOrNull() }.toList()
            val statement = normalized(refs.replace(line,"")).trimEnd('.')
            ids.isNotEmpty() && statement.length>=4 && ids.all { id ->
                evidence.any { e -> e.source.index==id && e.relevant && !e.conflict &&
                    (!fresh || (!e.stale && e.published!=null)) &&
                    normalized(e.body).split(Regex("""(?<=[.!?])\s+|\n""")).any { canonical(it)==canonical(statement) } }
            }
        }
    }
}

enum class Verification { Local, Supported, Unverified, Withheld }
data class Review(val text: String, val status: Verification, val corrected: Boolean = false)

class CorrectionEngine {
    fun correct(draft: String, calculation: Calculation) = Review(calculation.answer,Verification.Local,
        draft.isNotBlank() && draft.trim()!=calculation.answer)
    // Only repair missing citations when a single source contains the exact statement.
    fun cite(text: String, sources: List<Evidence>, fresh: Boolean, verifier: EvidenceVerifier): Review? {
        if (text.length !in 4..500 || '\n' in text || '[' in text || "://" in text) return null
        val candidates = sources.map { "$text [${it.source.index}]" }
            .filter { verifier.check(it,sources,fresh) }
        return candidates.singleOrNull()?.let { Review(it,Verification.Supported,true) }
    }
    fun reject(reason: String) = Review(reason,Verification.Withheld)
}

class ResponseValidator(private val evidence: EvidenceVerifier, private val correction: CorrectionEngine = CorrectionEngine()) {
    companion object {
        private val contradictions=Regex("""(?i)\b(?:is (?:both )?true and false|succeeded and failed|passed and failed)\b""")
        fun conflicting(text:CharSequence)=contradictions.containsMatchIn(text)
    }
    private val link = Regex("""(?i)https?://[^\s)]+|www\.\S+|\[[0-9]+]|\]\(""")
    private val execution = Regex("""(?i)\b(?:(?:i|we)(?:'ve| have)? (?:just |successfully )?(?:ran|executed|saved|wrote|deleted|uploaded|sent|installed|updated|created (?:the |a )?file)|tests? passed|successfully updated|completed the task|file (?:was |has been )?(?:saved|deleted|created|updated))\b""")
    fun validate(draft: String, query: String, research: Boolean, math: Boolean, sources: List<Evidence>,
                 logs: List<ToolExecutionLog>, calculation: Calculation? = null): Review {
        if (calculation!=null) return correction.correct(draft,calculation)
        if (draft.isBlank() || draft.count { it=='`' } % 2 != 0 && "```" in draft || draft.trimEnd().endsWith("…"))
            return correction.reject("The response appears incomplete. Please retry.")
        if (conflicting(draft))
            return correction.reject("The conclusions conflict. Please check the premises.")
        if (math && Regex("""(?i)\b(profit|loss)\s*[:=]?\s*[₹$€£]?\d[\d.,]*\s+(and|but)\s+(loss|profit)\s*[:=]?\s*[₹$€£]?\d""").containsMatchIn(draft))
            return correction.reject("I can’t reconcile the profit and loss figures. What costs and selling price should I use?")
        val completed=logs.filter { it.status==ToolStatus.SUCCESS }
        if (logs.any { it.status!=ToolStatus.SUCCESS })
            return correction.reject("Partial progress. ${completed.size} operations succeeded and ${logs.size-completed.size} failed or remain unconfirmed. Review the activity log.")
        val count = Regex("""(?i)\b(?:list|give|provide) (\d{1,2}) (?:examples|steps|reasons|items|options)""")
            .find(query)?.groupValues?.get(1)?.toIntOrNull()
        if (count!=null && draft.lines().count { Regex("""^\s*(?:[-*•]|\d+[.)])\s+""").containsMatchIn(it) } < count)
            return correction.reject("The response did not include all requested items.")
        val prose = draft.replace(Regex("""(?s)```.*?```"""),"")
        if (execution.containsMatchIn(prose) || Regex("""(?i)^(?:done|completed|success|all set)[.! ]*$""").matches(prose.trim())) {
            if (completed.isEmpty()) return correction.reject("I can’t confirm that action. No successful operation was recorded.")
            return Review("Recorded successful operations:\n"+completed.joinToString("\n") {
                "• "+it.toolName.replace(Regex("""[\r\n]""")," ").take(80)
            }+"\nReview the activity log for individual results.",Verification.Unverified)
        }
        val citationText = if (!research && IntentAnalyzer().analyze(query)==Intent.Coding)
            prose.replace(Regex("""\b[a-zA-Z_]\w*\[\d+]"""),"") else prose
        if (research || link.containsMatchIn(citationText)) {
            val fresh = Regex("(?i)latest|today|current|news|weather|आज").containsMatchIn(query)
            val accepted = linkedSetOf<String>()
            var conflict=sources.any { it.conflict }
            var omitted = 0
            var corrected = false
            val lines=draft.split(Regex("""\n|(?<=\])\s+(?=[\p{L}])|(?<=[.!?])\s+(?=[A-Z])"""))
            for (line in lines.filter(String::isNotBlank).take(40)) {
                val claim = line.replace(Regex("""\[\d+]"""),"").trim()
                val candidates = sources.filter { it.relevant && !it.conflict }
                val cited = Regex("""\[(\d+)]""").findAll(line).mapNotNull { it.groupValues[1].toIntOrNull() }.toSet()
                val matches = candidates.filter { e -> evidence.check("$claim [${e.source.index}]",listOf(e),fresh) }
                val relevant = sources.filter { it.source.index in cited || it in matches ||
                    it.relevant && terms(claim).intersect(terms(it.body)).size>=2 }
                val consistent=matches.isNotEmpty() && evidence.check("$claim [${matches.first().source.index}]",relevant,fresh)
                if(matches.isNotEmpty() && !consistent) conflict=true
                val valid = consistent && (cited.isEmpty() || cited.all { id -> matches.any { it.source.index==id } })
                if (!valid) { omitted++; continue }
                val refs = matches.distinctBy { it.source.domain }.joinToString(" ") { "[${it.source.index}]" }
                val verified = "$claim $refs"
                if (line.trim()!=verified) corrected=true
                accepted.add(verified)
            }
            if (accepted.isEmpty() && conflict) return correction.reject("The sources disagree on dates or figures. Can you share a primary source?")
            if (accepted.isEmpty()) return correction.reject("I couldn’t confirm the answer from the available sources. A more specific topic or a primary source would help.")
            val partial = omitted>0 || lines.size>40
            return Review(accepted.joinToString("\n") + if(partial) "\n\nPartial answer. Unverified claims were omitted." else "",
                Verification.Supported,corrected || partial)
        }
        if (math) return Review(draft.trimEnd()+"\n\nI couldn’t independently verify this calculation.",Verification.Unverified)
        return Review(draft,Verification.Unverified)
    }
}
