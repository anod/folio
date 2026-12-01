package com.folio.app.market

import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import java.time.Instant
import java.time.ZoneId
import java.time.DateTimeException
import java.time.format.DateTimeFormatter

fun number(value: Double?): String = value?.let {
    NumberFormat.getNumberInstance().apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    }.format(it)
} ?: "—"

fun signed(value: Double?): String = value?.let {
    (if (it >= 0) "+" else "−") + number(kotlin.math.abs(it))
} ?: "—"

fun changeText(quote: Quote): String =
    if (quote.change == null || quote.percent == null) "Change unavailable"
    else "${signed(quote.change)} (${signed(quote.percent)}%)"

fun dateTime(value: Long?): String = value?.let {
    val zone = java.util.TimeZone.getDefault()
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.getDefault()).format(Date(it)) +
        " " + zone.getDisplayName(zone.inDaylightTime(Date(it)), java.util.TimeZone.SHORT)
} ?: "Unknown"

fun compactDateTime(value: Long?): String = value?.let {
    java.text.SimpleDateFormat("MMM d, yyyy HH:mm z", Locale.getDefault()).format(Date(it))
} ?: "Unknown"

fun exchangeDateTime(value: Long?, timezone: String?): String {
    if (value == null) return "Unknown"
    val zone = try { timezone?.let(ZoneId::of) ?: ZoneId.of("UTC") }
    catch (_: DateTimeException) { ZoneId.of("UTC") }
    return DateTimeFormatter.ofPattern("MMM d, HH:mm z", Locale.getDefault()).withZone(zone).format(Instant.ofEpochMilli(value))
}

fun marketCapText(figure: ReportedFigure?): String {
    if (figure == null) return number(null)
    val (unit, suffix) = when {
        figure.value >= 1e12 -> 1e12 to "T"
        figure.value >= 1e9 -> 1e9 to "B"
        figure.value >= 1e6 -> 1e6 to "M"
        else -> 1.0 to ""
    }
    return listOfNotNull(number(figure.value / unit) + suffix, figure.currency).joinToString(" ")
}
