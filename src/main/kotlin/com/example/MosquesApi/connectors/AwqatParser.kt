package com.example.MosquesApi.connectors

import org.jsoup.Jsoup


object AwqatParser {
    private fun isJumuahKey(s: String) = listOf("jumu", "jumma", "juma", "friday","Juma").any { s.contains(it, true) }

    private fun pack(athan: String? = null, iqama: String? = null, time: String? = null) =
        listOfNotNull(
            athan?.let { "athan" to it.trim() },
            iqama?.let { "iqama" to it.trim() },
            time ?.let { "time"  to it.trim() }
        ).toMap()

    fun parse(html: String): Map<String, Any?> {
        val doc = Jsoup.parse(html)
        val mapping = linkedMapOf<String, Any?>()
        val jumuah = mutableListOf<Map<String, String>>()

        // 1) Normal table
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
                isJumuahKey(key) -> {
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

        // 2) Free-text fallback (captures “Juma/Jummah/Friday … 1:30 pm … 2:00 pm”)
        val text = doc.body()?.text().orEmpty()
        val timeRegex = """\b(\d{1,2}[:.]\d{2}|\d{1,2}\s?\d{2})\s*(am|pm)?\b""".toRegex(RegexOption.IGNORE_CASE)
        val jumLine = Regex("""(?i)\b(jum(?:u?ah?|mah?)|friday(?:\s*prayer)?)([^\.]*)""")
        jumLine.findAll(text).forEach { m ->
            val tail = m.groupValues[2]
            val times = timeRegex.findAll(tail).map { it.value.trim() }.toList()
            when (times.size) {
                1 -> jumuah += mapOf("khutbah" to times[0])
                2 -> jumuah += mapOf("khutbah" to times[0], "iqama" to times[1])
                else -> {} // ignore noisy lines
            }
        }

        if (jumuah.isNotEmpty()) mapping["Jumuah"] = jumuah

        // keep your notes logic
        val banner = doc.getElementsContainingOwnText("Tomorrow").firstOrNull()?.text()
        val notes = if (banner != null) mapOf("tomorrow_iqama" to mapOf("Maghrib" to banner.split(" ").last())) else null

        return mapOf("prayers" to mapping, "notes" to notes)
    }
}
