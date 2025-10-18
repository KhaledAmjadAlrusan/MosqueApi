package com.example.MosquesApi.domain

import com.example.MosquesApi.dto.MosqueDetail
import jakarta.persistence.*
import org.hibernate.annotations.CreationTimestamp
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.annotations.UpdateTimestamp
import org.hibernate.type.SqlTypes
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime


@Entity
@Table(
    name = "prayer_time",
    uniqueConstraints = [UniqueConstraint(columnNames = ["mosque_id", "date"])],
    indexes = [Index(name = "idx_prayer_time_mosque_date", columnList = "mosque_id,date")]
)
class PrayerTime(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,

    @Column(name = "mosque_id", nullable = false, length = 64)
    var mosqueId: String = "",

    @Column(nullable = false)
    var date: LocalDate = LocalDate.now(),

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", columnDefinition = "jsonb", nullable = false)
    var payload: MosqueDetail,

    @UpdateTimestamp
    @Column(name = "updated_at")
    var updatedAt: Instant? = null
)


@Entity
@Table(name = "mosque")
class Mosque(
    @Id @Column(length = 64) var id: String = "",
    @Column(nullable = false, length = 200) var name: String = "",
    @Column(length = 300) var address: String? = null,
    var lat: Double? = null,
    var lng: Double? = null,
    @Column(length = 64) var timezone: String = "America/Vancouver"
)


@Entity
@Table(name = "run_log", indexes = [Index(name = "idx_runlog_mosque", columnList = "mosque_id")])
class RunLog(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
    @Column(name = "mosque_id", length = 64) var mosqueId: String = "",
    @Column(nullable = false, length = 16) var status: String = "success",
    @Column(columnDefinition = "text") var message: String? = null,
    @CreationTimestamp @Column(name = "started_at") var startedAt: OffsetDateTime? = null,
    @UpdateTimestamp @Column(name = "finished_at") var finishedAt: OffsetDateTime? = null
)


@Entity
@Table(
    name = "source",
    indexes = [Index(name = "idx_source_mosque", columnList = "mosque_id")],
    uniqueConstraints = [UniqueConstraint(name = "uq_source_mosque_url", columnNames = ["mosque_id","url"])]
)
class Source(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
    @Column(name = "mosque_id", nullable = false, length = 64) var mosqueId: String = "",
    @Column(nullable = false, length = 32) var kind: String = "html",
    @Column(nullable = false, length = 500) var url: String = "",
    @Column(nullable = false, length = 64) var connector: String = "awqat",

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "recipe_json", columnDefinition = "jsonb")
    var recipeJson: Map<String, Any?>? = null,

    @Column(nullable = false) var enabled: Boolean = true
)
