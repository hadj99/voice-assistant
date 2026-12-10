package com.example.parser

/**
 * Deterministic slot normalizers for directions, repeat counts, durations, and phone numbers.
 */
object SlotNormalizer {

    fun normalizeDirection(raw: String): String? {
        return when (raw.lowercase().trim()) {
            "up", "upward", "upwards" -> "up"
            "down", "downward", "downwards" -> "down"
            "left" -> "left"
            "right" -> "right"
            "top" -> "up"
            "bottom" -> "down"
            else -> null
        }
    }

    fun parseAmount(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.lowercase().trim()
            .removeSuffix("times")
            .removeSuffix("time")
            .trim()
        val mapped = when (cleaned) {
            "once", "one", "a", "1" -> 1
            "twice", "two", "2" -> 2
            "thrice", "three", "3" -> 3
            "four", "4" -> 4
            "five", "5" -> 5
            else -> cleaned.toIntOrNull()
        } ?: return null
        return mapped.coerceIn(1, 5)
    }

    /**
     * Parses spoken durations like "10 minutes", "30 seconds", "1 hour 15 minutes" into seconds.
     */
    fun parseDurationSeconds(raw: String): Int? {
        val text = raw.lowercase().trim()
            .replace("an ", "1 ")
            .replace("a ", "1 ")
            .replace("half an hour", "30 minutes")
            .replace("half a minute", "30 seconds")
        val regex = Regex("""(\d+)\s*(hours?|hrs?|hr|minutes?|mins?|min|seconds?|secs?|sec)""")
        val matches = regex.findAll(text).toList()
        if (matches.isEmpty()) {
            val bareNum = text.toIntOrNull()
            return bareNum?.times(60)?.coerceIn(1, 86400)
        }
        var total = 0
        for (m in matches) {
            val value = m.groupValues[1].toIntOrNull() ?: continue
            val unit = m.groupValues[2]
            total += when {
                unit.startsWith("h") -> value * 3600
                unit.startsWith("m") -> value * 60
                unit.startsWith("s") -> value
                else -> 0
            }
        }
        return if (total > 0) total.coerceIn(1, 86400) else null
    }

    /**
     * Parses spoken time like "7:30 am", "7 30 am", "19:00", "8 pm" into Pair(hour24, minute).
     */
    fun parseAlarmTime(raw: String): Pair<Int, Int>? {
        val text = raw.lowercase().trim()
        val regex = Regex("""^(\d{1,2})(?:[:\s](\d{2}))?\s*(am|pm|a\.m\.|p\.m\.)?$""")
        val match = regex.find(text) ?: return null
        var hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: 0
        val meridiem = match.groupValues[3].replace(".", "")

        if (minute !in 0..59) return null
        if (meridiem == "pm" && hour in 1..11) hour += 12
        if (meridiem == "am" && hour == 12) hour = 0
        if (hour !in 0..23) return null
        return hour to minute
    }

    fun normalizePhoneNumber(raw: String): String {
        val plus = if (raw.trim().startsWith("+")) "+" else ""
        val digits = raw.filter { it.isDigit() }
        return plus + digits
    }
}
