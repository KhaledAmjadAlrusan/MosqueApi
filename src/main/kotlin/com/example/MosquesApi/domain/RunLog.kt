package com.example.MosquesApi.domain

import jakarta.persistence.*
import java.time.OffsetDateTime


//@Entity @Table(name = "run_log")
//class RunLog(
//    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
//    @Column(name = "mosque_id") var mosqueId: String = "",
//    var status: String = "success",
//    @Column(columnDefinition = "text") var message: String? = null,
//    @Column(name = "started_at") var startedAt: OffsetDateTime? = null,
//    @Column(name = "finished_at") var finishedAt: OffsetDateTime? = null
//)