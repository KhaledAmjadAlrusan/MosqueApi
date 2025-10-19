package com.example.MosquesApi.utils

// Put this in its own file, e.g., PrayerAliases.kt
import java.util.*

//object PrayerAliases {
//
//    // ---- Canonical keys used across your app ----
//    val CANONICAL_PRAYERS = listOf("Fajr","Sunrise","Dhuhr","Asr","Maghrib","Isha","Jumuah")
//
//    // Map canonical → aliases (ALL variants live here)
//    private val PRAYER_ALIASES: Map<String, Set<String>> = mapOf(
//        "Fajr" to setOf(
//            "Fajr","Fajer","Fajir","Fajhr","Fajr Prayer"
//        ),
//        "Sunrise" to setOf(
//            "Sunrise","Sun rise","Sun-rise","Shurooq","Shuruq","Shuruk","Shurook","Shuroq","Ishraq","Eshraq","Shurooq (Sunrise)"
//        ),
//        "Dhuhr" to setOf(
//            "Dhuhr","Zuhr","Zuh’r","Thuhur","Zohar","Zuhar","Dohr","Duhr","Duhur","Dhuhr Prayer"
//        ),
//        "Asr" to setOf(
//            "Asr","Asar","Assr","As’r","Asr Prayer"
//        ),
//        "Maghrib" to setOf(
//            "Maghrib","Magrib","Magrib","Maghrib Prayer"
//        ),
//        "Isha" to setOf(
//            "Isha","Ishaa","Ishā","‘Isha","’Isha","Isha’a","Ishaa’","Ishâ","Isha Prayer"
//        ),
//        "Jumuah" to setOf(
//            "Jumuah","Jumu’ah","Jumu'ah","Jumua","Jumma","Jummah","Juma","Friday","Friday Prayer","Jumuah Prayer","Khutbah"
//        )
//    ).mapValues { (_, v) -> v.flatMap { withApostropheVariants(it) }.toSet() }
//
//    // Inner-field canonical keys
//    val CANONICAL_FIELDS = setOf("athan","iqama","time","khutbah")
//
//    // Field aliases (adhan/azan/athan; iqama/jamaat/etc.)
//    private val FIELD_ALIASES: Map<String, Set<String>> = mapOf(
//        "athan" to setOf(
//            "Athan","Adhan","Azan","Azaan","Adhaan","Aadhaan","Adan","Call to prayer"
//        ),
//        "iqama" to setOf(
//            "Iqama","Iqamah","Iqaamah","Iqomat","Iqomah","Iqaama","Iqaamaat","Jamaat","Jamā‘at","Jamā‘ah","Jama'ah","Jamat","Jamaat Time","Iqama Time","Iqamah Time"
//        ),
//        "time" to setOf(
//            "Time","Sunrise","Shurooq","Start","Begins"
//        ),
//        "khutbah" to setOf(
//            "Khutbah","Khutba","First Khutbah","Second Khutbah","Khutbah Time","Sermon"
//        )
//    ).mapValues { (_, v) -> v.flatMap { withApostropheVariants(it) }.toSet() }
//
//    // Expand straight/curly apostrophes variants when present
//    private fun withApostropheVariants(s: String): List<String> =
//        if (s.contains('\'' ) || s.contains('’') || s.contains('‘'))
//            listOf(s.replace("'", "’"), s.replace("’", "'"), s.replace("‘","'"), s)
//        else listOf(s)
//
//    // ---- Public: normalize maps coming from LLM / scrapers ----
//
//    /** Normalize a single prayer key to canonical (or null if unknown). */
//    fun canonicalPrayerKey(key: String?): String? {
//        if (key.isNullOrBlank()) return null
//        val k = key.trim()
//        // direct hit
//        if (k in CANONICAL_PRAYERS) return k
//        // alias hit
//        return PRAYER_ALIASES.entries.firstOrNull { (_, aliases) ->
//            aliases.any { eqLoose(it, k) }
//        }?.key
//    }
//
//    /** Normalize an inner field key (athan/iqama/time/khutbah) to canonical (or null if unknown). */
//    fun canonicalFieldKey(key: String?): String? {
//        if (key.isNullOrBlank()) return null
//        val k = key.trim()
//        if (k.lowercase(Locale.ENGLISH) in CANONICAL_FIELDS) return k.lowercase(Locale.ENGLISH)
//        return FIELD_ALIASES.entries.firstOrNull { (_, aliases) ->
//            aliases.any { eqLoose(it, k) }
//        }?.key
//    }
//
//    /** Canonicalize a prayers tree: { anyKey → { fieldAliases → value } } */
//    fun canonicalizePrayersTree(input: Map<String, Any?>): Map<String, Any?> {
//        val out = linkedMapOf<String, Any?>()
//        input.forEach { (rawKey, rawVal) ->
//            val canonKey = canonicalPrayerKey(rawKey) ?: return@forEach
//            when (rawVal) {
//                is Map<*, *> -> {
//                    val inner = linkedMapOf<String, Any?>()
//                    rawVal.forEach { (rk, rv) ->
//                        val cf = canonicalFieldKey(rk?.toString()) ?: return@forEach
//                        inner[cf] = rv
//                    }
//                    if (inner.isNotEmpty()) out[canonKey] = inner
//                }
//                is List<*> -> {
//                    // Handle Jumuah array objects
//                    val items = rawVal.mapNotNull { it as? Map<*, *> }.map { obj ->
//                        val m = linkedMapOf<String, Any?>()
//                        obj.forEach { (rk, rv) ->
//                            val cf = canonicalFieldKey(rk?.toString()) ?: return@forEach
//                            m[cf] = rv
//                        }
//                        m
//                    }.filter { it.isNotEmpty() }
//                    if (items.isNotEmpty()) out[canonKey] = items
//                }
//            }
//        }
//        return out
//    }
//
//    // ---- Public: Regex used by LLM HTML reducer ----
//
//    /** Build an exhaustive regex that matches any prayer/field alias (case-insensitive). */
//    fun htmlScanRegex(): Regex {
//        // Gather ALL tokens from prayers + fields
//        val tokens = buildSet {
//            CANONICAL_PRAYERS.forEach { add(it) }
//            PRAYER_ALIASES.values.forEach { addAll(it) }
//            FIELD_ALIASES.values.forEach { addAll(it) }
//            // Also add very common headings
//            addAll(listOf("Prayer Times","Salah","Salat","Timetable","Jamaat Times","Friday Prayer"))
//        }.map { Regex.escape(it).replace("'", "['’]") } // allow straight/curly
//            .sortedByDescending { it.length } // prefer longer matches first
//
//        // Word boundary that also works with Unicode letters/digits + allows hyphen/space joints
//        val pattern = "(?i)(?<![\\p{L}\\p{N}])(?:${tokens.joinToString("|")})(?![\\p{L}\\p{N}])"
//        return Regex(pattern)
//    }
//
//    // ---- utils ----
//    private fun eqLoose(a: String, b: String): Boolean {
//        fun norm(x: String) = x.lowercase(Locale.ENGLISH)
//            .replace("’","'")
//            .replace("‘","'")
//            .replace(Regex("\\s+"), " ")
//            .trim()
//        return norm(a) == norm(b)
//    }
//}

object PrayerAliases {
    val CANONICAL_PRAYERS = setOf("Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha", "Jumuah")
    val CANONICAL_FIELDS = setOf("athan", "iqama", "time", "khutbah")

    private val PRAYER_ALIASES = mapOf(
        "Fajr" to setOf("Fajr", "Fajer", "Fajar", "Fajr Prayer"),
        "Sunrise" to setOf("Sunrise", "Shurooq", "Shuruq", "Ishraq"),
        "Dhuhr" to setOf("Dhuhr", "Zuhr", "Zuhur", "Thuhur", "Duhr"),
        "Asr" to setOf("Asr", "Assr", "Aṣr"),
        "Maghrib" to setOf("Maghrib", "Magrib", "Magrib"),
        "Isha" to setOf("Isha", "Ishaa", "Ishā’", "Ishaa’"),
        "Jumuah" to setOf("Jumuah", "Jumu’ah", "Jummah", "Jumua", "Friday Prayer")
    )

    private val FIELD_ALIASES = mapOf(
        "athan" to setOf(
            "Athan",
            "Adhan",
            "Azan",
            "Azaan",
            "Adan",
            "Aadhaan",
            "Call to prayer",
            "athan",
            "adhan",
            "azan",
            "Athan Time",
            "Adhan Time"
        ),
        "iqama" to setOf(
            "Iqama",
            "Iqamah",
            "Iqomat",
            "Iqomah",
            "Iqaama",
            "Iqaamah",
            "Jamaat",
            "Jamat",
            "Jamā’ah",
            "Jama’ah",
            "Jamaat Time",
            "Iqama Time",
            "Iqamah Time"
        ),
        "time" to setOf("Time", "time", "Start", "Begins", "Start Time"),
        "khutbah" to setOf("Khutbah", "Khutba", "Sermon", "First Khutbah", "Second Khutbah", "Khutbah Time", "khutbah")
    )

    fun aliasesFor(canon: String): Set<String> =
        PRAYER_ALIASES[canon] ?: emptySet()

    fun fieldAliasesFor(canonField: String): Set<String> =
        FIELD_ALIASES[canonField] ?: emptySet()

    fun htmlScanRegex(): Regex {
        val tokens = buildSet {
            addAll(CANONICAL_PRAYERS)
            PRAYER_ALIASES.values.forEach { addAll(it) }
            addAll(CANONICAL_FIELDS)
            FIELD_ALIASES.values.forEach { addAll(it) }
        }.flatMap { listOf(it.replace('’', '\''), it.replace('\'', '’')) }.distinct()

        val alt = tokens.joinToString("|") { java.util.regex.Pattern.quote(it) }
        return Regex("(?i)(?:$alt)")
    }

    fun canonicalizePrayersTree(input: Map<String, Any?>): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>()
        input.forEach { (rawKey, rawVal) ->
            val canonKey = canonicalPrayerKey(rawKey) ?: return@forEach
            when (rawVal) {
                is Map<*, *> -> {
                    val inner = linkedMapOf<String, Any?>()
                    rawVal.forEach { (rk, rv) ->
                        val cf = canonicalFieldKey(rk?.toString()) ?: return@forEach
                        inner[cf] = rv
                    }
                    if (inner.isNotEmpty()) out[canonKey] = inner
                }

                is List<*> -> {
                    // Handle Jumuah array objects
                    val items = rawVal.mapNotNull { it as? Map<*, *> }.map { obj ->
                        val m = linkedMapOf<String, Any?>()
                        obj.forEach { (rk, rv) ->
                            val cf = canonicalFieldKey(rk?.toString()) ?: return@forEach
                            m[cf] = rv
                        }
                        m
                    }.filter { it.isNotEmpty() }
                    if (items.isNotEmpty()) out[canonKey] = items
                }
            }
        }
        return out
    }

    private fun canonicalFieldKey(key: String?): String? {
        if (key.isNullOrBlank()) return null
        val k = key.trim()
        if (k.lowercase(Locale.ENGLISH) in CANONICAL_FIELDS) return k.lowercase(Locale.ENGLISH)
        return FIELD_ALIASES.entries.firstOrNull { (_, aliases) ->
            aliases.any { eqLoose(it, k) }
        }?.key
    }

    private fun eqLoose(a: String, b: String): Boolean {
        fun norm(x: String) = x.lowercase(Locale.ENGLISH)
            .replace("’", "'")
            .replace("‘", "'")
            .replace(Regex("\\s+"), " ")
            .trim()
        return norm(a) == norm(b)
    }

        private fun canonicalPrayerKey(key: String?): String? {
        if (key.isNullOrBlank()) return null
        val k = key.trim()
        // direct hit
        if (k in CANONICAL_PRAYERS) return k
        // alias hit
        return PRAYER_ALIASES.entries.firstOrNull { (_, aliases) ->
            aliases.any { eqLoose(it, k) }
        }?.key
    }

    fun allPrayerTerms(): Set<String> =
        buildSet {
            addAll(CANONICAL_PRAYERS)
            PRAYER_ALIASES.values.forEach { addAll(it) }
        }

    fun allFieldTerms(): Set<String> =
        buildSet {
            addAll(CANONICAL_FIELDS)
            FIELD_ALIASES.values.forEach { addAll(it) }
            // optional “headings/labels” you used elsewhere:
            addAll(
                listOf(
                    "Prayer Times","Salah","Salat","Timetable",
                    "Jamaat Times","Friday Prayer","First Khutbah","Second Khutbah",
                    "Khutbah Time","Call to prayer","Begins","Start","Time","time"
                )
            )
        }
}
