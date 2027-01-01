package com.example.datausagewidget

import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.TrafficStats
import java.util.Calendar

/** Which connection type the figures are about. */
enum class NetworkMode { MOBILE, WIFI, BOTH }

/** Cheap per-interface byte counters, readable every second. They reset when the phone restarts. */
data class TrafficCounters(val mobileBytes: Long, val totalBytes: Long)

/** Bytes used during four time windows, for the selected network mode. */
data class UsageSnapshot(
    val dayBytes: Long,
    val weekBytes: Long,
    val monthBytes: Long,
    val yearBytes: Long,
    /** Start and end of the billing cycle that contains "now". */
    val periodStart: Long,
    val periodEnd: Long,
    /** False when the figures had to be approximated from counters that reset on restart. */
    val isExact: Boolean,
    val updatedAt: Long
)

/** Share of the data allowance used in each window: day, week, month, year. */
fun UsageSnapshot.fractions(limitBytes: Long): FloatArray {
    fun share(bytes: Long, allowance: Double): Float =
        if (allowance > 0.0) (bytes / allowance).toFloat() else 0f

    val limit = limitBytes.toDouble()
    return floatArrayOf(
        share(dayBytes, limit / 30.0),
        share(weekBytes, limit * 7.0 / 30.0),
        share(monthBytes, limit),
        share(yearBytes, limit * 12.0)
    )
}

/** Adds bytes that were used after the snapshot was taken. Used by live updates. */
fun UsageSnapshot.plusBytes(delta: Long): UsageSnapshot {
    val extra = delta.coerceAtLeast(0L)
    return copy(
        dayBytes = dayBytes + extra,
        weekBytes = weekBytes + extra,
        monthBytes = monthBytes + extra,
        yearBytes = yearBytes + extra,
        updatedAt = System.currentTimeMillis()
    )
}

object UsageRepository {

    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val WEEK_MS = 7 * DAY_MS
    private const val YEAR_MS = 365 * DAY_MS

    /** Cheap interface counters for live updates; no database query involved. */
    fun counters(): TrafficCounters {
        val mobile = counterSum(TrafficStats.getMobileRxBytes(), TrafficStats.getMobileTxBytes())
        val total = counterSum(TrafficStats.getTotalRxBytes(), TrafficStats.getTotalTxBytes())
        return TrafficCounters(mobile, total)
    }

    fun currentUsage(context: Context, cycleDay: Int, mode: NetworkMode): UsageSnapshot {
        val now = System.currentTimeMillis()
        val monthStart = cycleStart(now, cycleDay)
        val periodEnd = cycleEnd(monthStart)
        // Windows: today, the last 7 days, the billing cycle, the last 365 days.
        val starts = longArrayOf(startOfDay(now), now - WEEK_MS, monthStart, now - YEAR_MS)
        val statsManager = context.getSystemService(NetworkStatsManager::class.java)

        if (statsManager != null) {
            val needMobile = mode != NetworkMode.WIFI
            val needWifi = mode != NetworkMode.MOBILE

            if (!needMobile || mobileStatsAvailable(statsManager, now)) {
                val totals = LongArray(starts.size)
                var complete = true
                for (i in starts.indices) {
                    if (needMobile) {
                        val bytes = queryBytes(statsManager, ConnectivityManager.TYPE_MOBILE, starts[i], now)
                        if (bytes < 0L) {
                            complete = false
                            break
                        }
                        totals[i] += bytes
                    }
                    if (needWifi) {
                        val bytes = queryBytes(statsManager, ConnectivityManager.TYPE_WIFI, starts[i], now)
                        if (bytes < 0L) {
                            complete = false
                            break
                        }
                        totals[i] += bytes
                    }
                }
                if (complete) {
                    return UsageSnapshot(
                        dayBytes = totals[0],
                        weekBytes = totals[1],
                        monthBytes = totals[2],
                        yearBytes = totals[3],
                        periodStart = monthStart,
                        periodEnd = periodEnd,
                        isExact = true,
                        updatedAt = now
                    )
                }
            }
        }

        // Fallback: per-interface byte counters. They reset whenever the phone restarts and
        // cannot be split by time window, so every ring gets the same approximate figure.
        val mobileSinceBoot = counterSum(TrafficStats.getMobileRxBytes(), TrafficStats.getMobileTxBytes())
        val totalSinceBoot = counterSum(TrafficStats.getTotalRxBytes(), TrafficStats.getTotalTxBytes())
        val bytes = when (mode) {
            NetworkMode.MOBILE -> mobileSinceBoot
            NetworkMode.WIFI -> (totalSinceBoot - mobileSinceBoot).coerceAtLeast(0L)
            NetworkMode.BOTH -> totalSinceBoot
        }
        return UsageSnapshot(bytes, bytes, bytes, bytes, monthStart, periodEnd, false, now)
    }

    /**
     * Some phones answer 0 for mobile data when asked without a SIM identifier even though mobile
     * data has been used. Asking about a whole year and comparing with the interface counter
     * tells us whether this phone gives usable answers.
     */
    private fun mobileStatsAvailable(statsManager: NetworkStatsManager, now: Long): Boolean {
        val year = queryBytes(statsManager, ConnectivityManager.TYPE_MOBILE, now - YEAR_MS, now)
        if (year < 0L) return false
        val mobileSinceBoot = counterSum(TrafficStats.getMobileRxBytes(), TrafficStats.getMobileTxBytes())
        return year > 0L || mobileSinceBoot == 0L
    }

    /** rx + tx bytes for [networkType] inside the time window, or -1 if the system refuses to tell us. */
    private fun queryBytes(statsManager: NetworkStatsManager, networkType: Int, start: Long, end: Long): Long {
        return try {
            val bucket = statsManager.querySummaryForDevice(networkType, null, start, end)
            bucket.rxBytes + bucket.txBytes
        } catch (e: Exception) {
            // SecurityException or an OEM-specific RuntimeException when the device wants a subscriber id.
            -1L
        }
    }

    private fun counterSum(rx: Long, tx: Long): Long =
        if (rx < 0L || tx < 0L) 0L else (rx + tx).coerceAtLeast(0L)

    /** First midnight of the billing cycle that contains [now]. */
    fun cycleStart(now: Long, cycleDay: Int): Long {
        val day = cycleDay.coerceIn(1, 28)
        val calendar = Calendar.getInstance()
        calendar.timeInMillis = now
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        if (calendar.get(Calendar.DAY_OF_MONTH) < day) calendar.add(Calendar.MONTH, -1)
        calendar.set(Calendar.DAY_OF_MONTH, day)
        return calendar.timeInMillis
    }

    /** Last millisecond of the billing cycle that starts at [start]. */
    fun cycleEnd(start: Long): Long {
        val calendar = Calendar.getInstance()
        calendar.timeInMillis = start
        calendar.add(Calendar.MONTH, 1)
        calendar.add(Calendar.MILLISECOND, -1)
        return calendar.timeInMillis
    }

    private fun startOfDay(now: Long): Long {
        val calendar = Calendar.getInstance()
        calendar.timeInMillis = now
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }
}
