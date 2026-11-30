package com.clusterjam.mobile.features.catalog.data.mapper

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

/**
 * API 24-compatible ISO-8601 / RFC 3339 instant parser without requiring core library desugaring.
 */
internal object IsoInstantParser {
    private val ISO_INSTANT_REGEX =
        Regex(
            "^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d{1,9}))?(Z|([+-])(\\d{2}):(\\d{2}))$",
        )

    fun parseEpochMillis(value: String?): Long? {
        val trimmed = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = ISO_INSTANT_REGEX.matchEntire(trimmed) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        val hour = match.groupValues[4].toIntOrNull() ?: return null
        val minute = match.groupValues[5].toIntOrNull() ?: return null
        val second = match.groupValues[6].toIntOrNull() ?: return null
        val fraction = match.groupValues[7]
        val millis =
            if (fraction.isEmpty()) 0
            else fraction.padEnd(3, '0').take(3).toIntOrNull() ?: return null

        val offsetMillis =
            if (match.groupValues[8] == "Z") {
                0L
            } else {
                val sign = if (match.groupValues[9] == "-") -1L else 1L
                val offsetHours = match.groupValues[10].toIntOrNull() ?: return null
                val offsetMinutes = match.groupValues[11].toIntOrNull() ?: return null
                if (offsetHours !in 0..23 || offsetMinutes !in 0..59) return null
                sign * (offsetHours * 3_600_000L + offsetMinutes * 60_000L)
            }

        return try {
            val calendar =
                GregorianCalendar(TimeZone.getTimeZone("UTC")).apply {
                    isLenient = false
                    clear()
                    set(year, month - 1, day, hour, minute, second)
                    set(Calendar.MILLISECOND, millis)
                }
            calendar.timeInMillis - offsetMillis
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
