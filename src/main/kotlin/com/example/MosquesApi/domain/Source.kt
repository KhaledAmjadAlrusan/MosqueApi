package com.example.MosquesApi.domain

import jakarta.persistence.*
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes


//@Entity @Table(name = "source")
//class Source(
//    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
//    @Column(name = "mosque_id") var mosqueId: String = "",
//    var kind: String = "html",
//    var url: String = "",
//    var connector: String = "awqat",
//
//    // Map to postgres jsonb properly
//    @JdbcTypeCode(SqlTypes.JSON)
//    @Column(name = "recipe_json", columnDefinition = "jsonb")
//    var recipeJson: Map<String, Any?>? = null,
//
//    var enabled: Boolean = true
//)
