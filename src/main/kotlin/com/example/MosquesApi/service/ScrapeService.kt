package com.example.MosquesApi.service

import com.example.MosquesApi.connectors.AwqatParser
import com.example.MosquesApi.connectors.HtmlTableParser
import com.example.MosquesApi.connectors.MacNetCentreParser
import com.example.MosquesApi.domain.PrayerTime
import com.example.MosquesApi.dto.*
import com.example.MosquesApi.repo.MosqueRepository
import com.example.MosquesApi.repo.PrayerTimeRepository
import com.example.MosquesApi.repo.SourceRepository
import com.example.MosquesApi.utils.PrayerAliases.canonicalizePrayersTree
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
import java.time.format.DateTimeFormatterBuilder
import java.util.*
import kotlin.collections.LinkedHashMap
import kotlin.collections.LinkedHashSet


@Service
class ScrapeService(
    private val client: RestClient,
    private val mosques: MosqueRepository,
    private val sources: SourceRepository,
    private val times: PrayerTimeRepository,
    private val llm: LlmExtractor
) {
    private val log = org.slf4j.LoggerFactory.getLogger(javaClass)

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
            "awqat"  -> AwqatParser.parse(html)
            "macnet" -> MacNetCentreParser.parse(html)
            else     -> HtmlTableParser.parse(html)
        }

//        val scraped = (parsed["prayers"] as? Map<String, Any?>).orEmpty()
//
//        // Optional LLM fallback if scrape is weak
//        val useLlm = scraped.isEmpty() || scraped.size < 3
//        val llmParsed = if (useLlm) llm.extractFromHtml(html) else null
//        val llmMap = (llmParsed?.get("prayers") as? Map<String, Any?>).orEmpty()
//
//
        //-------------------------------------

        val scrapedRaw = (parsed["prayers"] as? Map<String, Any?>).orEmpty()
        val scrapedCanon = canonicalizePrayersTree(scrapedRaw)
        val scraped = filterEmptyEntries(scrapedCanon)

        val useLlm = needsLlm(scraped)
        log.info("scrapeOne id={} connector={} needsLlm={}", mosque.id, source.connector, useLlm)

        val llmParsed = if (useLlm) llm.extractFromHtml(html) else null
        val llmMapRaw = (llmParsed?.get("prayers") as? Map<String, Any?>).orEmpty()
        val llmCanon = canonicalizePrayersTree(llmMapRaw)
        val llmMap = filterEmptyEntries(llmCanon)

// Merge: prefer scraped when it has data; otherwise take LLM
        val merged = LinkedHashMap<String, Any?>().apply {
            putAll(llmMap)
            putAll(scraped) // scraped overwrites LLM only when non-empty after filter
        }

// If still missing core after merge, keep LLM result for missing keys
        CORE_KEYS.forEach { k ->
            if (k !in merged && k in llmMap) merged[k] = llmMap[k]
        }

        //-------------------------------------

        // Merge: scraped values take precedence over LLM
//        val merged: MutableMap<String, Any?> = llmMap.toMutableMap().apply { putAll(scraped) }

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


    // Strict: require minutes; keep am/pm optional
    private val STRICT_TIME = Regex("""\b(\d{1,2})[:.](\d{2})\s*([ap]m)?\b""", RegexOption.IGNORE_CASE)

    // Prebuild formatters with English locale + case-insensitive
    private val FMT_EN = listOf(
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("h:mm a").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("hh:mm a").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("H:mm").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("HH:mm").toFormatter(Locale.ENGLISH)
    )

    private fun extractFirstTime(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val m = STRICT_TIME.find(raw.trim()) ?: return null
        val h = m.groupValues[1]
        val mm = m.groupValues[2]
        val ampm = m.groupValues[3]
        return if (ampm.isNotBlank()) "$h:$mm ${ampm.uppercase()}" else "$h:$mm"
    }

    private fun parseHmSafe(raw: String?): LocalTime? {
        val s = extractFirstTime(raw) ?: return null
        // normalize common weird spaces
        val norm = s.replace('\u00A0',' ').replace('\u202F',' ')
        for (f in FMT_EN) {
            runCatching { return LocalTime.parse(norm, f) }
        }
        // optional: one-shot log to help debugging
        log.debug("parseHmSafe: failed to parse '{}'", norm)
        return null
    }

    // Make Sunrise optional by not listing it as required
    private val REQUIRED_KEYS = setOf("Fajr","Dhuhr","Asr","Maghrib","Isha")
    private val OPTIONAL_KEYS = setOf("Sunrise")

    private val CORE_KEYS = REQUIRED_KEYS + OPTIONAL_KEYS

    private fun anyTimePresent(v: Any?): Boolean {
        val m = v as? Map<*, *> ?: return false
        return listOf("athan","iqama","time").any { (m[it] as? String)?.isNotBlank() == true }
    }

    private fun needsLlm(m: Map<String, Any?>): Boolean {
        if (m.isEmpty()) return true
        if (REQUIRED_KEYS.any { it !in m }) return true
        if (REQUIRED_KEYS.any { k -> !anyTimePresent(m[k]) }) return true
        // OPTIONAL_KEYS are ignored (present or empty doesn’t matter)
        return false
    }

    private fun filterEmptyEntries(m: Map<String, Any?>): Map<String, Any?> =
        m.filter { (k, v) ->
            if (k == "Jumuah") {
                val list = v as? List<*>
                list != null && list.any { it is Map<*, *> && anyTimePresent(it) }
            } else {
                anyTimePresent(v)
            }
        }
}
