package com.example.MosquesApi.service

import com.example.MosquesApi.utils.PrayerAliases
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.time.Duration
import java.time.LocalDate
import com.openai.client.okhttp.OpenAIOkHttpClient
import com.openai.errors.OpenAIException
import com.openai.models.ChatModel
import com.openai.models.chat.completions.ChatCompletionCreateParams
import com.openai.models.chat.completions.ChatCompletionSystemMessageParam
import com.openai.models.chat.completions.ChatCompletionUserMessageParam
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.select.Elements


@Component
class LlmExtractor(
    private val redis: StringRedisTemplate,
    @Value("\${app.llm.enabled:true}") private val enabled: Boolean,
    @Value("\${openai.apiKey:}") private val apiKey: String?,
    @Value("\${app.llm.model:gpt-4o-mini}") private val model: String,
    @Value("\${app.llm.cacheTtlSec:21600}") private val cacheTtlSec: Long,
    @Value("\${app.llm.monthlyBudgetUsd:10}") private val monthlyBudget: Double,
    @Value("\${app.llm.costPer1kInput:0.15}") private val costIn: Double,
    @Value("\${app.llm.costPer1kOutput:0.60}") private val costOut: Double,
) {
    private val mapper = jacksonObjectMapper()
    private val log = org.slf4j.LoggerFactory.getLogger(javaClass)

    private fun monthKey(): String = "llm_spend:" + LocalDate.now().withDayOfMonth(1)
    private fun cooldownKey(): String = "llm_cooldown:${LocalDate.now()}"
    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    fun extractFromHtml(html: String): Map<String, Any?>? {
        if (!enabled) return null
        if (apiKey.isNullOrBlank()) return null
        if (redis.hasKey(cooldownKey()) == true) { // back off after 429
            log.warn("LLM on cooldown; skipping call")
            return null
        }

        val htmlSlice = reduceHtmlForLlm(html, maxChars = 8000) // tiny & relevant
        val cacheKey = "llm_cache:$model:${sha256(htmlSlice)}"
        val lockKey  = "llm_lock:$model:${sha256(htmlSlice)}"

// De-dupe concurrent calls for same input (5m TTL)
        if (redis.opsForValue().setIfAbsent(lockKey, "1", Duration.ofMinutes(5)) != true) {
            log.info("LLM call suppressed by inflight lock")
            return redis.opsForValue().get(cacheKey)?.let { runCatching { mapper.readValue<Map<String, Any?>>(it) }.getOrNull() }
        }

        // budget soft guard
        val spent = redis.opsForValue().get(monthKey())?.toDoubleOrNull() ?: 0.0
        if (spent >= monthlyBudget) {
            log.warn("LLM monthly budget exhausted (spent=${"%.2f".format(spent)})")
            return null
        }


        val prompt = """
            Extract all daily prayer times from the HTML below.
            Return ONLY valid JSON in this exact structure:
            {
              "prayers": {
                "Fajr": {"athan":"HH:mm","iqama":"HH:mm"},
                "Sunrise": {"time":"HH:mm"},
                "Dhuhr": {"athan":"HH:mm","iqama":"HH:mm"},
                "Asr": {"athan":"HH:mm","iqama":"HH:mm"},
                "Maghrib": {"athan":"HH:mm","iqama":"HH:mm"},
                "Isha": {"athan":"HH:mm","iqama":"HH:mm"},
                "Jumuah": [{"khutbah":"HH:mm","iqama":"HH:mm"}]
              }
            }
            Rules:
            - Use exact prayer names as keys.
            - Extract both **athan** and **iqama** if visible; omit only missing ones.
            - If there are multiple Jumuah times, include all in the array.
            - Do NOT guess or normalize times.
            - Do NOT round or format times — keep exactly as seen (e.g., "1:25 pm").
            - Output JSON only — no text or code fences.

            HTML:
            {${ htmlSlice }}
        """.trimIndent()

        val system = ChatCompletionSystemMessageParam.builder()
            .content(prompt).build()

        return try {
            val client = OpenAIOkHttpClient.builder().apiKey(apiKey).build()
            val params = ChatCompletionCreateParams.builder()
                .model(ChatModel.of(model))
                .addMessage(system)
                .temperature(0.0)
                .build()

            val cc = client.chat().completions().create(params)

            // 4.5.0: content is Optional<String>
            val content = cc.choices().firstOrNull()?.message()?.content()?.orElse(null) ?: return null

            val json = extractJsonBlock(content) ?: run {
                log.warn("LLM returned no JSON block; raw preview={}", content.take(200))
                return null
            }

            val data: Map<String, Any?> = try {
                // safest: read tree first to ensure valid JSON, then convert
                val node = mapper.readTree(json)
                mapper.convertValue(node, object : com.fasterxml.jackson.core.type.TypeReference<Map<String, Any?>>() {})
            } catch (e: Exception) {
                log.warn("Failed to parse LLM JSON; preview={}", json.take(200), e)
                return null
            }


            // naive usage estimate (keep simple & safe)
            val cost = (1000.0 / 1000.0) * costIn + (500.0 / 1000.0) * costOut
            val newTotal = (redis.opsForValue().increment(monthKey(), cost) ?: cost)
            if (newTotal > monthlyBudget) {
                redis.opsForValue().increment(monthKey(), -cost)
                log.warn("LLM would exceed budget; discarding result")
                return null
            }
            redis.expire(monthKey(), Duration.ofDays(35))

            // cache
            redis.opsForValue().set(cacheKey, mapper.writeValueAsString(data), Duration.ofSeconds(cacheTtlSec))
            data
        } catch (e: OpenAIException) {
                log.warn("OpenAI error: ${e.message}")
                redis.opsForValue().set(cooldownKey(), "1", Duration.ofMinutes(15))

            null
        } catch (e: Exception) {
            log.warn("LLM call failed", e)
            null
        } finally {
            redis.delete(lockKey)
        }
    }

    private val JSON_OBJECT_REGEX = Regex("(?s)\\{.*\\}") // first {...} block, dotall

    private fun extractJsonBlock(raw: String): String? {
        val trimmed = raw.trim()
            .removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()
        // if still not pure JSON, capture the first {...}
        return when {
            trimmed.startsWith("{") && trimmed.endsWith("}") -> trimmed
            else -> JSON_OBJECT_REGEX.find(trimmed)?.value
        }
    }


    // at top of the file:
    private val PRAYER_WORDS: Regex = PrayerAliases.htmlScanRegex()

    // 1) Build alternations WITHOUT flags or outer (?...)
    private fun expandApostrophes(s: String): List<String> =
        if (s.contains('\'' ) || s.contains('’')) listOf(
            s.replace('’', '\''),
            s.replace('\'', '’')
        ).distinct() else listOf(s)

    // tokens -> (?:\Qtok1\E|\Qtok2\E|...)
    private fun buildAlternation(tokens: Collection<String>): String {
        val variants = tokens
            .flatMap { expandApostrophes(it) }
            .distinct()
            .map { java.util.regex.Pattern.quote(it) }
        return "(?:" + variants.joinToString("|") + ")"
    }

    private fun prayerAlternation(): String {
        // Prefer exposing getters on PrayerAliases; if not, use what's available
        val all = mutableSetOf<String>()
        all += PrayerAliases.CANONICAL_PRAYERS
        PrayerAliases.CANONICAL_PRAYERS.forEach { canon ->
            all += PrayerAliases.aliasesFor(canon) // <-- add this helper in PrayerAliases to avoid reflection
        }
        return buildAlternation(all)
    }

    private fun fieldAlternation(): String {
        val fields = mutableSetOf<String>().apply {
            addAll(PrayerAliases.CANONICAL_FIELDS)
            PrayerAliases.CANONICAL_FIELDS.forEach { f -> addAll(PrayerAliases.fieldAliasesFor(f)) } // helper
            addAll(listOf(
                "Prayer Times","Salah","Salat","Timetable",
                "Jamaat Times","Friday Prayer","First Khutbah","Second Khutbah","Khutbah Time",
                "Call to prayer","Begins","Start","Time","time"
            ))
        }
        return buildAlternation(fields)
    }


    // Heuristic: bubble up to a reasonable container
    private fun ascendToBlock(el: Element): Element {
        var cur = el
        repeat(5) {
            val p = cur.parent() ?: return@repeat
            if (p.tagName() in setOf("table","section","article","div","main")) cur = p
        }
        return cur
    }

    // Return just: \QFajr\E|\QSunrise\E|...  (no (?i), no (?: ... ))
    private fun prayerAlternationBody(): String =
        PrayerAliases.allPrayerTerms()      // your canonical+aliases flattened set
            .map { Regex.escape(it).replace("'", "['’]") }
            .sortedByDescending { it.length }
            .joinToString("|")

    private fun fieldAlternationBody(): String =
        PrayerAliases.allFieldTerms()       // iqama/athan/“Prayer Times” etc.
            .map { Regex.escape(it).replace("'", "['’]") }
            .sortedByDescending { it.length }
            .joinToString("|")


    fun reduceHtmlForLlm(html: String, maxChars: Int = 8000): String {
        val doc = Jsoup.parse(html)

        // strip noise
        doc.select("script, style, link, noscript, svg, iframe, canvas, meta, input, button").remove()
        doc.select("[aria-hidden=true], [role=presentation]").remove()
        doc.outputSettings().prettyPrint(false)

        val pBody = prayerAlternationBody()
        val fBody = fieldAlternationBody()

        val likely = Elements().apply {
            addAll(doc.select(".dpt-wrapper-container, .x-board, table.customStyles"))

            // FIX: remove the extra ')' at the end
            addAll(doc.select("table:has(th${matchesCi(pBody)}), table:has(td${matchesCi(pBody)})"))

            addAll(doc.select("section${matchesCi(fBody)}, div${matchesCi(fBody)}, article${matchesCi(fBody)}"))
        }


        // 2) if still empty, scan all text nodes and bubble up
// 2) fallback scan: use pBody/fBody, not fAlt
        if (likely.isEmpty()) {
            val pRegex = Regex("(?i)(?:$pBody)")
            val fRegex = Regex("(?i)(?:$fBody)")

            val hits = doc.select("*")
                .asSequence()
                .filter { el ->
                    val t = el.text()
                    PRAYER_WORDS.containsMatchIn(t) || pRegex.containsMatchIn(t) || fRegex.containsMatchIn(t)
                }
                .map { ascendToBlock(it) }
                .distinctBy { it.cssSelector() }
                .toList()
            likely.addAll(hits)
        }


        // 3) score candidates
        data class Cand(val el: Element, val score: Int, val len: Int)

// 3) scoring: use pBody/fBody consistently
        val prayerRegex = Regex("(?i)(?:$pBody)")
        val fieldRegex  = Regex("(?i)(?:$fBody)")

        fun score(el: Element): Int {
            var s = 0
            val txt = el.text()

            s += 10 * prayerRegex.findAll(txt).count()
            s +=  4 * fieldRegex.findAll(txt).count()

            if (el.selectFirst("table") != null) s += 6

            // use pBody here (not pAlt)
            if (el.select("th:matches((?i)$pBody), td:matches((?i)$pBody)").isNotEmpty()) s += 8

            // and fBody here (not fAlt)
            el.selectFirst("h1:matches((?i)$fBody), h2:matches((?i)$fBody), h3:matches((?i)$fBody)")?.let { h ->
                if (h.parent()?.selectFirst("table") != null) s += 6
            }

            val len = el.outerHtml().length
            s += when { len < 1500 -> 3; len < 4000 -> 1; else -> 0 }
            return s
        }


        val candidates = likely
            .asSequence()
            .map { ascendToBlock(it) }
            .distinctBy { it.cssSelector() }
            .map { Cand(it, score(it), it.outerHtml().length) }
            .sortedWith(compareByDescending<Cand> { it.score }.thenBy { it.len })
            .toList()

        // 4) pack winners into maxChars
        val pieces = mutableListOf<String>()
        var used = 0
        for (c in candidates) {
            val s = c.el.outerHtml()
            if (used + s.length > maxChars) continue
            pieces += s
            used += s.length
            if (used >= maxChars) break
        }

        // fallback if scoring picked only huge nodes
        if (pieces.isEmpty()) {
            // take top 1–2 and hard-truncate
            val head = candidates.take(2).joinToString("\n") { it.el.outerHtml() }
            return "<body>${head.take(maxChars)}</body>"
        }

        return "<body>${pieces.joinToString("\n")}</body>"
    }
    private fun matchesCi(regexBody: String) = ":matches((?i)$regexBody)"


}
