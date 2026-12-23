package com.possatstack.app.util

import java.time.Instant
import java.time.LocalDate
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

    fun day(
        epochMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): LocalDate = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()

    fun date(
        day: LocalDate,
        locale: Locale = Locale.getDefault(),
    ): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale).format(day)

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
