package com.example.MosquesApi.repo

import com.example.MosquesApi.domain.*
import org.springframework.data.jpa.repository.JpaRepository
import java.time.LocalDate


interface MosqueRepository : JpaRepository<Mosque, String>
interface SourceRepository : JpaRepository<Source, Long> {
    fun findFirstByMosqueIdAndEnabledTrue(mosqueId: String): Source?
    fun findAllByMosqueIdAndEnabledTrueOrderByIdAsc(mosqueId: String): List<Source>

}
interface PrayerTimeRepository : JpaRepository<PrayerTime, Long> { fun findByMosqueIdAndDate(mosqueId: String, date: LocalDate): PrayerTime? }
interface RunLogRepository : JpaRepository<RunLog, Long>