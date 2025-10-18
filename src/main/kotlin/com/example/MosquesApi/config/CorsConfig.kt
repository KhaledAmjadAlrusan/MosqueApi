package com.example.MosquesApi.config

import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.UrlBasedCorsConfigurationSource
import org.springframework.web.filter.CorsFilter


@Configuration
class CorsConfig(
    @Value("\${app.cors-origins:*}") private val corsOrigins: String
) {
    @Bean
    fun corsFilter(): CorsFilter {
        val config = CorsConfiguration()
        if (corsOrigins == "*") {
            config.addAllowedOriginPattern("*")
            config.allowCredentials = false
        } else {
            corsOrigins.split(",").forEach { config.addAllowedOrigin(it.trim()) }
            config.allowCredentials = true
        }
        config.addAllowedHeader("*")
        config.addAllowedMethod("*")
        val source = UrlBasedCorsConfigurationSource()
        source.registerCorsConfiguration("/**", config)
        return CorsFilter(source)
    }
}
