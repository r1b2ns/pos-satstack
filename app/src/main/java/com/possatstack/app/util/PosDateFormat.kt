package com.possatstack.app.util

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

object PosDateFormat {
    fun time(
        epochMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String = format(epochMs, zone, DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))

    fun dateTime(
        epochMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String = format(epochMs, zone, DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale))

    fun countdown(remainingMs: Long): String {
        val seconds = (remainingMs + 999) / 1_000
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    }

    private fun format(
        epochMs: Long,
        zone: ZoneId,
        formatter: DateTimeFormatter,
    ): String = formatter.format(Instant.ofEpochMilli(epochMs).atZone(zone))
}
