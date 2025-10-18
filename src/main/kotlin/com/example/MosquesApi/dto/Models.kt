package com.example.MosquesApi.dto

import com.fasterxml.jackson.annotation.JsonFormat
import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.databind.PropertyNamingStrategies
import com.fasterxml.jackson.databind.annotation.JsonNaming
import jakarta.validation.constraints.NotBlank
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
data class Coordinates(
    val lat: Double,
    val lng: Double
)

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
data class SourceInfo(
    val type: String,       // e.g., "html"
    val url: String,
    val connector: String   // e.g., "awqat"
)

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
data class TimePair(
    @JsonFormat(pattern = "HH:mm") val athan: LocalTime? = null,
    @JsonFormat(pattern = "HH:mm") val iqama: LocalTime? = null
)

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
data class JumuahSlot(
    @JsonFormat(pattern = "HH:mm") val khutbah: LocalTime? = null,
    @JsonFormat(pattern = "HH:mm") val iqama: LocalTime? = null
)

/** One day of normalized prayers */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
data class DailyPrayers(
    val fajr: TimePair? = null,
    @JsonFormat(pattern = "HH:mm") val sunrise: LocalTime? = null,
    val dhuhr: TimePair? = null,
    val asr: TimePair? = null,
    val maghrib: TimePair? = null,
    val isha: TimePair? = null,
    val jumuah: List<JumuahSlot> = emptyList()
)

/** List item */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
data class MosqueListItem(
    @NotBlank val id: String,
    @NotBlank val name: String,
    val address: String? = null,
    val lat: Double? = null,
    val lng: Double? = null
)

/** Full detail (for today) */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
data class MosqueDetail(
    val id: String,
    val name: String,
    val address: String? = null,
    val location: Coordinates? = null,
    val source: SourceInfo,
    val updatedAt: Instant,
    val prayers: DailyPrayers,
    val notes: Map<String, Map<String, String>>? = null
)

/** Historical read */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy::class)
data class PrayerDayOut(
    val date: LocalDate,
    val payload: MosqueDetail,  // snapshot of that day
    val updatedAt: Instant?
)