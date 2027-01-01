package com.example.datausagewidget

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Human-readable size using decimal units (1 GB = 1000 MB), the same way carriers and Android Settings count. */
fun formatBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    if (safe < 1000L) return "$safe B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = safe / 1000.0
    var unit = 0
    while (value >= 1000.0 && unit < units.lastIndex) {
        value /= 1000.0
        unit++
    }
    val pattern = if (value >= 100.0) "%.0f %s" else "%.1f %s"
    return String.format(Locale.getDefault(), pattern, value, units[unit])
}

/** One decimal, e.g. "12.3%" or "12,3%" depending on the phone's locale. */
fun formatPercent(fraction: Float): String =
    String.format(Locale.getDefault(), "%.1f%%", fraction.coerceIn(0f, 1f) * 100f)

fun formatDate(millis: Long): String =
    SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(millis))

/** Billing cycle dates, or a note when the figures are approximate. */
fun UsageSnapshot.periodLabel(context: Context): String =
    if (isExact) {
        context.getString(R.string.period_format, formatDate(periodStart), formatDate(periodEnd))
    } else {
        context.getString(R.string.period_approx)
    }
