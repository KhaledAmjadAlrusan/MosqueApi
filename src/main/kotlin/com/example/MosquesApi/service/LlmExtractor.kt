package com.example.MosquesApi.service

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.time.Duration
import java.time.LocalDate
import com.openai.client.okhttp.OpenAIOkHttpClient
import com.openai.models.ChatModel
import com.openai.models.chat.completions.ChatCompletionCreateParams
import com.openai.models.chat.completions.ChatCompletionUserMessageParam
import com.openai.models.responses.ResponseCreateParams
import com.openai.models.responses.ResponseOutputMessage
import com.openai.models.responses.ResponseOutputText


@Component
class LlmExtractor(
    private val redis: StringRedisTemplate,
    @Value("\${OPENAI_API_KEY:}") private val apiKey: String?,
    @Value("\${app.llm.model:gpt-4o-mini}") private val model: String,
    @Value("\${app.llm.cacheTtlSec:21600}") private val cacheTtlSec: Long,
    @Value("\${app.llm.monthlyBudgetUsd:10}") private val monthlyBudget: Double,
    @Value("\${app.llm.costPer1kInput:0.15}") private val costIn: Double,
    @Value("\${app.llm.costPer1kOutput:0.60}") private val costOut: Double,
) {
    private val mapper = jacksonObjectMapper()

    private fun monthKey(): String =
        "llm_spend:" + LocalDate.now().withDayOfMonth(1).toString()

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }

    fun extractFromHtml(html: String): Map<String, Any?>? {
        if (apiKey.isNullOrBlank()) return null

        val htmlSlice = html.take(120_000) // keep payload small & deterministic
        val cacheKey = "llm_cache:$model:${sha256(htmlSlice)}"
        redis.opsForValue().get(cacheKey)?.let { return runCatching { mapper.readValue<Map<String, Any?>>(it) }.getOrNull() }

        // soft guard (quick check)
        val spent = redis.opsForValue().get(monthKey())?.toDoubleOrNull() ?: 0.0
        if (spent >= monthlyBudget) return null


        val prompt = """
Extract mosque prayer times from the HTML below.
Return STRICT JSON only with this shape (omit unknowns, never invent):
{
  "prayers": {
    "Fajr":   {"athan":"HH:mm","iqama":"HH:mm"},
    "Sunrise":{"time":"HH:mm"},
    "Dhuhr":  {"athan":"HH:mm","iqama":"HH:mm"},
    "Asr":    {"athan":"HH:mm","iqama":"HH:mm"},
    "Maghrib":{"athan":"HH:mm","iqama":"HH:mm"},
    "Isha":   {"athan":"HH:mm","iqama":"HH:mm"},
    "Jumuah": [{"khutbah":"HH:mm","iqama":"HH:mm"}]
  },
  "notes": { "tomorrow_iqama": {"Maghrib":"HH:mm"} } // optional
}
Rules:
- Output JSON ONLY (no prose).
- If a time is missing/unclear, omit that field.
- Do not guess or normalize weird strings; keep as seen.

HTML:
$htmlSlice
        """.trimIndent()

        val client = OpenAIOkHttpClient.builder().apiKey(apiKey).build()

        val params = ChatCompletionCreateParams.builder()
            .model(ChatModel.of(model)) // e.g., "gpt-4o-mini" or "gpt-4.1-mini"
            .addMessage(
                ChatCompletionUserMessageParam.builder()
                    .content(prompt)
                    .build()
            )
            .temperature(0.0)
            .build()

        val cc = client.chat().completions().create(params)

// Text safely across 4.x variants:
        val firstChoice = cc.choices()[0]
        val contentParts = firstChoice.message().content()
        val content = contentParts.get()
//            .map { p -> p }
//            .joinToString("")
// If your version lacks asTextContentOrNull():
// val content = contentParts[0].asTextContent().text()

// Usage (may be null depending on settings)
//        val usage = cc.usage()
//        val inputT  = usage?.promptTokens()?.toDouble() ?: 0.0
//        val outputT = usage?.completionTokens()?.toDouble() ?: 0.0

        val data = runCatching { mapper.readValue<Map<String, Any?>>(content) }.getOrNull() ?: return null

        // Usage-based cost (falls back to estimate if usage is missing)
//        val usage = resp.usage()
//        val inTok  = usage?.inputTokens()?.toDouble() ?: 1000.0
        val inTok  = 1000.0
//        val outTok = usage?.outputTokens()?.toDouble() ?: 500.0
        val outTok = 500.0
        val cost = (inTok / 1000.0) * costIn + (outTok / 1000.0) * costOut

        // Atomic budget check + store
        val newTotal = (redis.opsForValue().increment(monthKey(), cost) ?: cost)
        if (newTotal > monthlyBudget) {
            redis.opsForValue().increment(monthKey(), -cost)
            return null
        }
        redis.expire(monthKey(), Duration.ofDays(35))

        // Cache result
        redis.opsForValue().set(cacheKey, mapper.writeValueAsString(data), Duration.ofSeconds(cacheTtlSec))
        return data
    }
}
