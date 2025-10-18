package com.example.MosquesApi.controller

import com.example.MosquesApi.dto.PrayerDayOut
import com.example.MosquesApi.dto.MosqueDetail
import com.example.MosquesApi.dto.MosqueListItem
import com.example.MosquesApi.repo.MosqueRepository
import com.example.MosquesApi.repo.PrayerTimeRepository
import com.example.MosquesApi.service.ScrapeService
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import jakarta.servlet.http.HttpServletRequest
import kotlinx.coroutines.runBlocking
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.util.DigestUtils
import org.springframework.web.bind.annotation.*
import java.time.Duration
import java.time.LocalDate


//@RestController
//@RequestMapping("/")
//class MosqueController(
//    private val mosques: MosqueRepository,
//    private val times: PrayerTimeRepository,
//    private val scrape: ScrapeService
//) {
//    private val mapper = jacksonObjectMapper()
//
//    @GetMapping("/health")
//    fun health() = mapOf("ok" to true)
//
//    @GetMapping("/mosques")
//    suspend fun list(): List<MosqueListItem> =
//        mosques.findAll().map { m -> MosqueListItem(m.id, m.name, m.address, m.lat, m.lng) }
//
//    @GetMapping("/mosques/{id}")
//    suspend fun get(
//        @PathVariable id: String,
//        request: org.springframework.http.server.reactive.ServerHttpRequest
//    ): ResponseEntity<MosqueDetail> {
//        val today = LocalDate.now()
//        val cached = times.findByMosqueIdAndDate(id, today)
//        val body = if (cached != null) {
//            val payload: Map<String, Any> = mapper.readValue(cached.payload, Map::class.java) as Map<String, Any>
//            MosqueDetail(
//                id = payload["id"] as String,
//                name = payload["name"] as String,
//                address = payload["address"] as String?,
//                location = payload["location"] as? Map<String, Double>,
//                source = payload["source"] as Map<String, String>,
//                updated_at = payload["updated_at"] as String?,
//                prayers = payload["prayers"] as Map<String, Any>,
//                notes = payload["notes"] as? Map<String, Map<String, String>>
//            )
//        } else scrape.scrapeOne(id)
//
//        val etag = Integer.toHexString(body.hashCode())
//        if (request.headers.ifNoneMatch.contains(etag)) {
//            return ResponseEntity.status(304).eTag(etag).build()
//        }
//        return ResponseEntity.ok()
//            .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofMinutes(5)))
//            .eTag(etag)
//            .body(body)
//    }
//
//    @PostMapping("/mosques/{id}/refresh")
//    suspend fun refresh(@PathVariable id: String): Map<String, Any> {
//        val detail = scrape.scrapeOne(id)
//        return mapOf("refreshed" to true, "mosque" to id, "prayers" to detail.prayers.size)
//    }
//
//    @GetMapping("/mosques/{id}/days/{date}")
//    suspend fun historical(@PathVariable id: String, @PathVariable date: String): ResponseEntity<PrayerDayOut> {
//        val d = runCatching { LocalDate.parse(date) }.getOrElse { return ResponseEntity.badRequest().build() }
//        val row = times.findByMosqueIdAndDate(id, d) ?: return ResponseEntity.notFound().build()
//        val payload: Map<String, Any> = mapper.readValue(row.payload, Map::class.java) as Map<String, Any>
//        return ResponseEntity.ok(PrayerDayOut(date = d.toString(), payload = payload, updated_at = row.updatedAt?.toString()))
//    }
//}


@RestController
@RequestMapping("/")
class MosqueController(
    private val mosques: MosqueRepository,
    private val times: PrayerTimeRepository,
    private val scrape: ScrapeService,
    private val mapper: ObjectMapper
) {
    @GetMapping("/health")
    fun health() = mapOf("ok" to true)

    @GetMapping("/mosques")
    fun list(): List<MosqueListItem> =
        mosques.findAll().map { m ->
            MosqueListItem(
                id = m.id,
                name = m.name,
                address = m.address,
                lat = m.lat,
                lng = m.lng
            )
        }

    @GetMapping("/mosques/{id}")
    fun getToday(
        @PathVariable id: String,
        request: HttpServletRequest
    ): ResponseEntity<MosqueDetail> {
        val today = LocalDate.now()
        // serve from DB if present, otherwise scrape (scrapeOne persists)
        val body: MosqueDetail = times.findByMosqueIdAndDate(id, today)?.payload
            ?: scrape.scrapeOne(id)

        val etag = "\"" + DigestUtils.md5DigestAsHex(mapper.writeValueAsBytes(body)) + "\""
        val ifNoneMatch = request.getHeader("If-None-Match")?.split(",")?.map { it.trim() } ?: emptyList()
        if (etag in ifNoneMatch) return ResponseEntity.status(304).eTag(etag).build()

        return ResponseEntity.ok()
            .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)))
            .eTag(etag)
            .body(body)
    }

    @PostMapping("/mosques/{id}/refresh")
    fun refresh(@PathVariable id: String): Map<String, Any> {
        val detail = scrape.scrapeOne(id) // forces a fresh scrape + persist
        return mapOf("refreshed" to true, "mosque" to id, "prayers_present" to (detail.prayers))
    }

    @GetMapping("/mosques/{id}/days/{date}")
    fun historical(
        @PathVariable id: String,
        @PathVariable date: String
    ): ResponseEntity<PrayerDayOut> {
        val d = runCatching { LocalDate.parse(date) }.getOrElse { return ResponseEntity.badRequest().build() }
        val row = times.findByMosqueIdAndDate(id, d) ?: return ResponseEntity.notFound().build()
        return ResponseEntity.ok(
            PrayerDayOut(
                date = d,
                payload = row.payload,          // typed JSONB snapshot
                updatedAt = row.updatedAt
            )
        )
    }
}
