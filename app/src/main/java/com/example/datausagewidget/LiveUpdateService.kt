package com.example.datausagewidget

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Optional live mode. While the screen is on it reads the cheap interface counters every couple of
 * seconds and adds the difference to a baseline taken from Android's usage records. While the screen
 * is off it mostly sleeps, so it does not keep the phone awake.
 */
class LiveUpdateService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var receiverRegistered = false
    private var screenOn = true
    private var lastSignature = ""

    private lateinit var base: UsageSnapshot
    private lateinit var baseCounters: TrafficCounters
    private var lastBaselineAt = 0L
    private var lastMode = NetworkMode.MOBILE

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    scope.launch { if (::base.isInitialized) refreshOnce() }
                }
                Intent.ACTION_SCREEN_OFF -> screenOn = false
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs(this).liveUpdates = false
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification())

        val power = getSystemService(PowerManager::class.java)
        screenOn = power?.isInteractive ?: true
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverRegistered = true
        }
        if (loop == null) {
            loop = scope.launch { runLoop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            unregisterReceiver(screenReceiver)
            receiverRegistered = false
        }
        scope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private suspend fun runLoop() {
        rebaseline()
        while (scope.isActive) {
            if (screenOn) {
                refreshOnce()
                delay(TICK_MS)
            } else {
                delay(OFF_TICK_MS)
            }
        }
    }

    private suspend fun refreshOnce() {
        val prefs = Prefs(applicationContext)
        val counters = UsageRepository.counters()
        val now = System.currentTimeMillis()
        val countersReset = counters.totalBytes < baseCounters.totalBytes || counters.mobileBytes < baseCounters.mobileBytes
        if (now - lastBaselineAt > BASELINE_INTERVAL_MS || prefs.networkMode != lastMode || countersReset) {
            rebaseline()
            return
        }
        val delta = deltaBytes(baseCounters, counters, prefs.networkMode)
        maybePush(base.plusBytes(delta))
    }

    private suspend fun rebaseline() {
        val prefs = Prefs(applicationContext)
        base = withContext(Dispatchers.IO) {
            UsageRepository.currentUsage(applicationContext, prefs.cycleDay, prefs.networkMode)
        }
        baseCounters = UsageRepository.counters()
        lastBaselineAt = System.currentTimeMillis()
        lastMode = prefs.networkMode
        lastSignature = ""
        maybePush(base)
    }

    private fun deltaBytes(before: TrafficCounters, now: TrafficCounters, mode: NetworkMode): Long {
        val mobile = (now.mobileBytes - before.mobileBytes).coerceAtLeast(0L)
        val total = (now.totalBytes - before.totalBytes).coerceAtLeast(0L)
        return when (mode) {
            NetworkMode.MOBILE -> mobile
            NetworkMode.WIFI -> (total - mobile).coerceAtLeast(0L)
            NetworkMode.BOTH -> total
        }
    }

    /** Only talks to the launcher when something visible actually changed. */
    private fun maybePush(snapshot: UsageSnapshot) {
        val prefs = Prefs(applicationContext)
        val limitBytes = (prefs.limitGb.toDouble() * 1_000_000_000.0).toLong()
        val fractions = snapshot.fractions(limitBytes)
        val values = longArrayOf(snapshot.dayBytes, snapshot.weekBytes, snapshot.monthBytes, snapshot.yearBytes)
        val signature = fractions.indices.joinToString("|") { formatPercent(fractions[it]) + "/" + formatBytes(values[it]) }
        if (signature == lastSignature) return
        lastSignature = signature
        DataUsageWidgetProvider.pushSnapshot(applicationContext, snapshot)
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.live_channel_name), NotificationManager.IMPORTANCE_LOW)
            )
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val stopIntent = PendingIntent.getService(
            this, 2, Intent(this, LiveUpdateService::class.java).setAction(ACTION_STOP), flags
        )
        val openIntent = PendingIntent.getActivity(this, 3, Intent(this, MainActivity::class.java), flags)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.live_notification_title))
            .setContentText(getString(R.string.live_notification_text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(Notification.Action.Builder(null, getString(R.string.live_stop), stopIntent).build())
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.example.datausagewidget.action.STOP_LIVE"
        private const val CHANNEL_ID = "live_updates"
        private const val NOTIFICATION_ID = 1
        private const val TICK_MS = 2_000L
        private const val OFF_TICK_MS = 60_000L
        private const val BASELINE_INTERVAL_MS = 10L * 60 * 1000
    }
}
