package com.example.MosquesApi.web

import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component

@Component
class RateLimitWebFilter(
    @Value("\${app.rateLimit.capacity:60}") private val capacity: Long,
    @Value("\${app.rateLimit.refillPerMinute:60}") private val refill: Long
) : org.springframework.web.server.WebFilter {
    private val buckets = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private val lastRefill = java.util.concurrent.ConcurrentHashMap<String, Long>()

    override fun filter(exchange: org.springframework.web.server.ServerWebExchange, chain: org.springframework.web.server.WebFilterChain) =
        reactor.core.publisher.Mono.defer {
            val ip = exchange.request.remoteAddress?.address?.hostAddress ?: "unknown"
            val nowMin = System.currentTimeMillis() / 60000
            lastRefill.compute(ip) { _, last -> if (last == null || last < nowMin) nowMin else last }
            val bucket = buckets.computeIfAbsent(ip) { java.util.concurrent.atomic.AtomicLong(capacity) }
            if (lastRefill[ip]!! == nowMin) {
                // same minute
            } else {
                bucket.updateAndGet { current -> kotlin.math.min(capacity, current + refill) }
                lastRefill[ip] = nowMin
            }
            if (bucket.getAndDecrement() > 0) chain.filter(exchange)
            else reactor.core.publisher.Mono.fromRunnable {
                exchange.response.statusCode = org.springframework.http.HttpStatus.TOO_MANY_REQUESTS
            }
        }
}
