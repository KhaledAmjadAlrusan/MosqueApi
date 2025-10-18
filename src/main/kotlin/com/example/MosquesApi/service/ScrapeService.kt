package com.example.MosquesApi.service

import com.example.MosquesApi.connectors.AwqatParser
import com.example.MosquesApi.connectors.HtmlTableParser
import com.example.MosquesApi.domain.PrayerTime
import com.example.MosquesApi.dto.*
import com.example.MosquesApi.repo.MosqueRepository
import com.example.MosquesApi.repo.PrayerTimeRepository
import com.example.MosquesApi.repo.SourceRepository
import jakarta.transaction.Transactional
import org.springframework.http.HttpStatus
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.web.client.RestClient
import org.springframework.web.server.ResponseStatusException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime


@Service
class ScrapeService(
    private val client: RestClient,
    private val mosques: MosqueRepository,
    private val sources: SourceRepository,
    private val times: PrayerTimeRepository,
    private val llm: LlmExtractor
) {
    /** Synchronous fetch using RestClient */
    fun fetchHtml(url: String): String {
        val entity = client.get().uri(url).retrieve().toEntity(String::class.java)
        val body = entity.body
        if (entity.statusCode != HttpStatus.OK || body.isNullOrBlank()) {
            error("Failed to fetch HTML from $url (status=${entity.statusCode})")
        }
        return body
    }

    @Transactional
    fun scrapeOne(mosqueId: String): MosqueDetail {
        val mosque = mosques.findById(mosqueId).orElseThrow { IllegalArgumentException("Unknown mosque: $mosqueId") }
        val source = sources.findFirstByMosqueIdAndEnabledTrue(mosque.id)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "No enabled source for ${mosque.id}")

        val html = fetchHtml(source.url)

        // Parse
        val parsed = when (source.connector) {
            "awqat" -> AwqatParser.parse(html)
            else    -> HtmlTableParser.parse(html)
        }
        val scraped = (parsed["prayers"] as? Map<String, Any?>).orEmpty()

        // Optional LLM fallback if scrape is weak
        val useLlm = scraped.isEmpty() || scraped.size < 3
        val llmParsed = if (useLlm) llm.extractFromHtml(html) else null
        val llmMap = (llmParsed?.get("prayers") as? Map<String, Any?>).orEmpty()

        // Merge: scraped values take precedence over LLM
        val merged: MutableMap<String, Any?> = llmMap.toMutableMap().apply { putAll(scraped) }

        // Build typed DTOs
        val prayers = toDailyPrayers(merged)
        val detail = MosqueDetail(
            id = mosque.id,
            name = mosque.name,
            address = mosque.address,
            location = if (mosque.lat != null && mosque.lng != null) Coordinates(mosque.lat!!, mosque.lng!!) else null,
            source = SourceInfo(type = source.kind, url = source.url, connector = source.connector),
            updatedAt = Instant.now(),
            prayers = prayers,
            notes = (parsed["notes"] ?: llmParsed?.get("notes")) as? Map<String, Map<String, String>>
        )

        // Upsert today’s snapshot
        val today = LocalDate.now()
        val existing = times.findByMosqueIdAndDate(mosque.id, today)
        if (existing == null) {
            times.save(PrayerTime(mosqueId = mosque.id, date = today, payload = detail, updatedAt = Instant.now()))
        } else {
            existing.payload = detail
            existing.updatedAt = Instant.now()
            times.save(existing)
        }

        return detail
    }

    /** Nightly warm-up (sync) */
    @Scheduled(cron = "0 12 4 * * *", zone = "America/Vancouver")
    fun nightlyWarm() {
        mosques.findAll().shuffled().forEach { m ->
            runCatching { scrapeOne(m.id) }
        }
    }

    // --- helpers ---

    private fun toDailyPrayers(src: Map<String, Any?>): DailyPrayers {
        fun tp(v: Any?) = (v as? Map<*, *>)?.let {
            TimePair(
                athan = (it["athan"] as? String)?.let(::parseHm),
                iqama = (it["iqama"] as? String)?.let(::parseHm)
            )
        }
        fun st(v: Any?) = (v as? Map<*, *>)?.get("time")?.let { (it as? String)?.let(::parseHm) }

        // prefer canonical "Jumuah", but accept variants
        val jKeys = listOf("Jumuah", "Jummah", "Juma", "Friday", "Friday Prayer")
        val jList =
            (jKeys.firstNotNullOfOrNull { k -> src[k] as? List<*> })?.mapNotNull { it as? Map<*, *> }?.map {
                JumuahSlot(
                    khutbah = (it["khutbah"] as? String)?.let(::parseHm),
                    iqama   = (it["iqama"] as? String)?.let(::parseHm)
                )
            }?: emptyList()

        return DailyPrayers(
            fajr = tp(src["Fajr"]),
            sunrise = st(src["Sunrise"]),
            dhuhr = tp(src["Dhuhr"]),
            asr = tp(src["Asr"]),
            maghrib = tp(src["Maghrib"]),
            isha = tp(src["Isha"]),
            jumuah = jList
        )
    }


    /** Accepts "HH:mm" (24h). If sources use "h:mm a", extend here. */
    private fun parseHm(s: String): LocalTime =
        LocalTime.parse(s.trim().replace(".", ":"))
}
