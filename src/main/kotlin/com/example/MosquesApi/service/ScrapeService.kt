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
import java.time.format.DateTimeFormatter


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
        fun timePair(v: Any?): TimePair? {
            val m = v as? Map<*, *> ?: return null
            val a = parseHmSafe(m["athan"] as? String)
            val i = parseHmSafe(m["iqama"] as? String)
            return if (a != null || i != null) TimePair(athan = a, iqama = i) else null
        }
        fun singleTime(v: Any?): LocalTime? {
            val m = v as? Map<*, *> ?: return null
            return parseHmSafe(m["time"] as? String)
        }

        // Build, then de-duplicate by (khutbah, iqama)
        val rawJ = (src["Jumuah"] as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()
        val seen = LinkedHashSet<Pair<LocalTime?, LocalTime?>>()
        rawJ.forEach { m ->
            val khutbah = parseHmSafe(m["khutbah"] as? String)
            val iqama   = parseHmSafe(m["iqama"] as? String)
            if (khutbah != null || iqama != null) seen += (khutbah to iqama)
        }
        val jumuahList = seen
            .sortedWith(compareBy({ it.first ?: LocalTime.MAX }, { it.second ?: LocalTime.MAX }))
            .map { JumuahSlot(khutbah = it.first, iqama = it.second) }

        return DailyPrayers(
            fajr = timePair(src["Fajr"]),
            sunrise = singleTime(src["Sunrise"]),
            dhuhr = timePair(src["Dhuhr"]),
            asr = timePair(src["Asr"]),
            maghrib = timePair(src["Maghrib"]),
            isha = timePair(src["Isha"]),
            jumuah = jumuahList
        )
    }



// --- helpers ---

    private val TIME_TOKEN = Regex(
        pattern = """\b(\d{1,2})([:.](\d{2}))?\s*([ap]m)?\b""",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    /** Pull the first time-like token from any messy text, e.g. "starts 01:30 pm" -> "01:30 pm" */
    private fun extractFirstTime(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val m = TIME_TOKEN.find(raw.lowercase())
        return m?.let {
            val h = it.groupValues[1]
            val mm = it.groupValues[3]
            val ampm = it.groupValues[4]
            when {
                mm.isNotBlank() && ampm.isNotBlank() -> "$h:$mm $ampm"
                mm.isNotBlank()                       -> "$h:$mm"
                ampm.isNotBlank()                     -> "$h:00 $ampm"
                else                                  -> "$h:00"
            }
        }
    }

    /** Parse 12h/24h safely; returns null if unrecognized (no exceptions). */
    private fun parseHmSafe(raw: String?): LocalTime? {
        val s = extractFirstTime(raw) ?: return null
        val candidates = listOf(
            DateTimeFormatter.ofPattern("h:mm a"),
            DateTimeFormatter.ofPattern("hh:mm a"),
            DateTimeFormatter.ofPattern("H:mm"),
            DateTimeFormatter.ofPattern("HH:mm")
        )
        for (f in candidates) {
            runCatching { return LocalTime.parse(s.replace("am","AM").replace("pm","PM"), f) }
        }
        // also accept compact "130 pm" → "1:30 pm"
        val compact = Regex("""^(\d{1,2})(\d{2})\s*([AP]M)$""", RegexOption.IGNORE_CASE).matchEntire(s)
        if (compact != null) {
            val fixed = "${compact.groupValues[1]}:${compact.groupValues[2]} ${compact.groupValues[3].uppercase()}"
            for (f in candidates.take(2)) runCatching { return LocalTime.parse(fixed, f) }
        }
        return null
    }

}
