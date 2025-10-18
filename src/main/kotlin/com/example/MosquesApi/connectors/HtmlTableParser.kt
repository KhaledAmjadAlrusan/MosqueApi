package com.example.MosquesApi.connectors

import org.jsoup.Jsoup


object HtmlTableParser {
    private fun isJumuahKey(s: String): Boolean =
        s.contains("jumu", true) || s.contains("jumma", true) ||
                s.contains("juma", true)  || s.contains("friday", true)

    private val jumIdx = Regex("""\b(jum(?:u?ah?|mah?)|friday)(?:\s*(\d+))?""", RegexOption.IGNORE_CASE)

    private fun pack(athan: String? = null, iqama: String? = null, time: String? = null) =
        listOfNotNull(
            athan?.let { "athan" to it.trim() },
            iqama?.let { "iqama" to it.trim() },
            time?.let  { "time"  to it.trim() }
        ).toMap()

    fun parse(html: String): Map<String, Any?> {
        val doc = Jsoup.parse(html)
        val table = doc.selectFirst("table") ?: return mapOf("prayers" to emptyMap<String, Any>())
        val mapping = linkedMapOf<String, Any?>()
        val jumuah = mutableListOf<Map<String, String>>()

        table.select("tr").forEach { tr ->
            val cells = tr.select("th,td").map { it.text().trim() }
            if (cells.size < 2) return@forEach
            val key = cells[0]

            when {
                key.equals("sunrise", true) -> mapping["Sunrise"] = pack(time = cells[1])
                isJumuahKey(key) -> {
                    // Support rows like "Jummah", "Jummah 1", "Friday Prayer 2"
                    val khutbah = cells.getOrNull(1)
                    val iqama   = cells.getOrNull(2)
                    val slot = listOfNotNull(
                        khutbah?.let { "khutbah" to it },
                        iqama?.let   { "iqama"   to it }
                    ).toMap()
                    if (slot.isNotEmpty()) jumuah += slot
                }
                else -> {
                    val name = key.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                    mapping[name] = pack(cells.getOrNull(1), cells.getOrNull(2))
                }
            }
        }

        if (jumuah.isNotEmpty()) mapping["Jumuah"] = jumuah
        return mapOf("prayers" to mapping)
    }
}
