package com.example.MosquesApi.connectors

import org.jsoup.Jsoup


object AwqatParser {
    private fun isJumuahKey(s: String): Boolean =
        s.contains("jumu", true) || s.contains("jumma", true) ||
                s.contains("juma", true)  || s.contains("friday", true)

    private fun pack(athan: String? = null, iqama: String? = null, time: String? = null) =
        listOfNotNull(
            athan?.let { "athan" to it.trim() },
            iqama?.let { "iqama" to it.trim() },
            time?.let  { "time"  to it.trim() }
        ).toMap()

    fun parse(html: String): Map<String, Any?> {
        val doc = Jsoup.parse(html)
        val mapping = linkedMapOf<String, Any?>()
        val jumuah = mutableListOf<Map<String, String>>()  // canonical bucket

        doc.select("tr").forEach { tr ->
            val cells = tr.select("th,td").map { it.text().trim() }
            if (cells.isEmpty()) return@forEach
            val key = cells[0].lowercase()

            when {
                "fajr" in key    -> mapping["Fajr"] = pack(cells.getOrNull(1), cells.getOrNull(2))
                "sunrise" in key -> mapping["Sunrise"] = pack(time = cells.getOrNull(1))
                "dhuhr" in key   -> mapping["Dhuhr"] = pack(cells.getOrNull(1), cells.getOrNull(2))
                "asr" in key     -> mapping["Asr"] = pack(cells.getOrNull(1), cells.getOrNull(2))
                "maghrib" in key -> mapping["Maghrib"] = pack(cells.getOrNull(1), cells.getOrNull(2))
                "isha" in key    -> mapping["Isha"] = pack(cells.getOrNull(1), cells.getOrNull(2))

                // Any Friday/Jum* variant → Jumuah list
                isJumuahKey(key) -> {
                    // Try to capture khutbah time (col 1) and optional iqama (col 2)
                    val khutbah = cells.getOrNull(1)
                    val iqama   = cells.getOrNull(2)
                    val slot = listOfNotNull(
                        khutbah?.let { "khutbah" to it },
                        iqama?.let   { "iqama"   to it }
                    ).toMap()
                    if (slot.isNotEmpty()) jumuah += slot
                }
            }
        }

        if (jumuah.isNotEmpty()) mapping["Jumuah"] = jumuah

        val banner = doc.getElementsContainingOwnText("Tomorrow").firstOrNull()?.text()
        val notes = if (banner != null) mapOf("tomorrow_iqama" to mapOf("Maghrib" to banner.split(" ").last())) else null

        return mapOf("prayers" to mapping, "notes" to notes)
    }
}
