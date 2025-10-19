package com.example.MosquesApi.connectors

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

object MacNetCentreParser {
    private val TIME_RE = Regex("""\b\d{1,2}:\d{2}\s*(?:am|pm)?\b""", RegexOption.IGNORE_CASE)

    private fun Element.nextTimeAfter(maxHops: Int = 6): String? {
        var cur = this.nextElementSibling()
        var hops = 0
        while (cur != null && hops < maxHops) {
            TIME_RE.find(cur.text())?.let { return it.value.trim() }
            cur = cur.nextElementSibling()
            hops++
        }
        return null
    }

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

        // Page date (h2 with full date)
        val pageDate = doc.selectFirst("h2:matchesOwn(^\\s*[A-Za-z]+\\s+\\d{1,2},\\s+\\d{4}\\s*$)")?.text()

        // Daily prayers (Athan then Iqama under each h3; Sunrise single time)
        doc.select("h3:matchesOwn(^\\s*(Fajr|Sunrise|Zuhr|Asr|Maghrib|Isha)\\s*$)").forEach { h3 ->
            val name = h3.text().trim().lowercase()
            val t1 = h3.nextTimeAfter()
            val t2 = h3.nextElementSibling()?.nextTimeAfter() // Athan then Iqama
            when (name) {
                "sunrise" -> mapping["Sunrise"] = pack(time = t1)
                "fajr"    -> mapping["Fajr"]    = pack(t1, t2)
                "zuhr"    -> mapping["Dhuhr"]   = pack(t1, t2)
                "asr"     -> mapping["Asr"]     = pack(t1, t2)
                "maghrib" -> mapping["Maghrib"] = pack(t1, t2)
                "isha"    -> mapping["Isha"]    = pack(t1, t2)
            }
        }

        fun String.nfcTrim() = this.replace('\u00A0', ' ')  // nbsp -> space
            .replace("\\s+".toRegex(), " ").trim()

        val headings = doc.select("h1,h2,h3,h4,h5,h6").toList()
        val textAt = { i: Int -> headings.getOrNull(i)?.text()?.nfcTrim().orEmpty() }

        val isTime = { s: String ->
            // 1:30 PM / 1:30pm / 13:30
            Regex("""^(?:\d{1,2}:\d{2}|\d{1,2})\s*(?:am|pm)?$""", RegexOption.IGNORE_CASE).matches(s)
        }

        val idxJ = headings.indexOfFirst { it.ownText().nfcTrim().matches(Regex("(?i)\\b(jum+ah|friday)\\b")) }
        if (idxJ >= 0) {
            var khutbah: String? = null
            var salah: String? = null

            // scan ahead through the next ~12 headings only
            var i = idxJ + 1
            val stopLabels = Regex("(?i)^(ramadan|latest events|discover|latest announcements)")
            while (i < headings.size && i <= idxJ + 12) {
                val t = textAt(i)
                if (stopLabels.containsMatchIn(t)) break

                if (t.matches(Regex("(?i).*khutbah.*"))) {
                    // time may be the very next heading
                    val n = textAt(i + 1)
                    if (isTime(n)) khutbah = n
                } else if (t.matches(Regex("(?i).*(salah|iqama).*"))) {
                    val n = textAt(i + 1)
                    if (isTime(n)) salah = n
                } else if (isTime(t)) {
                    // handle time-first layouts by looking back one label
                    val prev = textAt(i - 1)
                    if (prev.contains(Regex("(?i)khutbah")) && khutbah == null) khutbah = t
                    if (prev.contains(Regex("(?i)(salah|iqama)")) && salah == null)   salah   = t
                }
                i++
            }

            val slot = listOfNotNull(
                khutbah?.let { "khutbah" to it },
                salah  ?.let { "iqama"   to it }
            ).toMap()

            if (slot.isNotEmpty()) mapping["Jumuah"] = listOf(slot)
        }

        return mapOf("date" to pageDate, "prayers" to mapping)
    }
}
