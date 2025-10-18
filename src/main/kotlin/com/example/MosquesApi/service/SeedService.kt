package com.example.MosquesApi.service

import com.example.MosquesApi.domain.Mosque
import com.example.MosquesApi.domain.Source
import com.example.MosquesApi.repo.MosqueRepository
import com.example.MosquesApi.repo.SourceRepository
import jakarta.annotation.PostConstruct
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component


@Component
class SeedService(
    private val mosques: MosqueRepository,
    private val sources: SourceRepository
) {
    @PostConstruct
    fun seed() {
        // ensure mosques exist
        mosques.findById("ul-haqq").orElseGet {
            mosques.save(Mosque(id="ul-haqq", name="Masjid Ul Haqq",
                address="4162 Welwyn St, Vancouver, BC"))
        }
        mosques.findById("mac-vancouver").orElseGet {
            mosques.save(Mosque(id="mac-vancouver", name="MAC Centre Vancouver",
                address="2122 Kingsway, Vancouver, BC"))
        }

        // ensure sources exist (upsert-ish)
        fun ensureSource(mosqueId: String, url: String, connector: String="awqat") {
            val exists = sources.findFirstByMosqueIdAndEnabledTrue(mosqueId) != null
            if (!exists) {
                sources.save(Source(
                    mosqueId = mosqueId,
                    kind = "html",
                    url = url,
                    connector = connector,
                    enabled = true
                ))
            }
        }
        ensureSource("ul-haqq", "https://awqat.net/Masjids/BCHaqq/haqq.html")
        ensureSource("mac-vancouver", "https://www.awqat.net/Masjids/BCMAC/macvancouver.html")
    }
}
