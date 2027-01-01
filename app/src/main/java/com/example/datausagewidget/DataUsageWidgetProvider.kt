package com.example.datausagewidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import android.widget.RemoteViews
import kotlin.concurrent.thread
import kotlin.math.min

class DataUsageWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        runInBackground {
            updateAllWidgets(context)
            WidgetScheduler.schedule(context)
        }
    }

    override fun onEnabled(context: Context) {
        WidgetScheduler.schedule(context)
    }

    override fun onDisabled(context: Context) {
        WidgetScheduler.cancel(context)
    }

    /** Usage queries and drawing must not run on the main thread; goAsync() keeps the receiver alive until done. */
    private fun runInBackground(block: () -> Unit) {
        val pendingResult = goAsync()
        thread(name = "DataUsageWidgetUpdate") {
            try {
                block()
            } catch (e: Exception) {
                Log.w(TAG, "Widget update failed", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "DataUsageWidget"

        /** Keeps the four ring images small enough for the launcher's update message. */
        private const val MAX_RING_PX = 180

        private val RING_VIEWS = intArrayOf(R.id.ring_day, R.id.ring_week, R.id.ring_month, R.id.ring_year)
        private val RING_COLORS = intArrayOf(R.color.ring_day, R.color.ring_week, R.color.ring_month, R.color.ring_year)
        private val PERCENT_VIEWS = intArrayOf(
            R.id.ring_day_percent, R.id.ring_week_percent, R.id.ring_month_percent, R.id.ring_year_percent
        )
        private val VALUE_VIEWS = intArrayOf(
            R.id.ring_day_value, R.id.ring_week_value, R.id.ring_month_value, R.id.ring_year_value
        )

        /** Recomputes usage from Android's records and redraws every placed widget. Safe from any thread. */
        fun updateAllWidgets(context: Context) {
            val prefs = Prefs(context)
            val snapshot = UsageRepository.currentUsage(context, prefs.cycleDay, prefs.networkMode)
            pushSnapshot(context, snapshot)
        }

        /** Draws an already computed snapshot into every placed widget. The live service uses this. */
        fun pushSnapshot(context: Context, snapshot: UsageSnapshot) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, DataUsageWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val views = buildViews(context, snapshot)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private fun buildViews(context: Context, snapshot: UsageSnapshot): RemoteViews {
            val prefs = Prefs(context)
            val limitBytes = (prefs.limitGb.toDouble() * 1_000_000_000.0).toLong()
            val fractions = snapshot.fractions(limitBytes)
            val bytes = longArrayOf(snapshot.dayBytes, snapshot.weekBytes, snapshot.monthBytes, snapshot.yearBytes)

            val ringPx = context.resources.getDimensionPixelSize(R.dimen.ring_size)
            val sizePx = min(ringPx, MAX_RING_PX)
            val strokePx = context.resources.getDimension(R.dimen.ring_stroke) * sizePx / ringPx
            val trackColor = context.getColor(R.color.ring_track)

            val views = RemoteViews(context.packageName, R.layout.widget_data_usage)
            for (i in RING_VIEWS.indices) {
                val ringColor = context.getColor(RING_COLORS[i])
                views.setImageViewBitmap(RING_VIEWS[i], ringBitmap(fractions[i], ringColor, trackColor, sizePx, strokePx))
                views.setTextViewText(PERCENT_VIEWS[i], formatPercent(fractions[i]))
                views.setTextViewText(VALUE_VIEWS[i], formatBytes(bytes[i]))
            }
            views.setOnClickPendingIntent(R.id.widget_root, openAppIntent(context))
            return views
        }

        /** A ring: a grey full circle plus a coloured arc that starts at the top and runs clockwise. */
        private fun ringBitmap(fraction: Float, ringColor: Int, trackColor: Int, sizePx: Int, strokePx: Float): Bitmap {
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val inset = strokePx / 2f + 1f
            val bounds = RectF(inset, inset, sizePx - inset, sizePx - inset)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = strokePx
                strokeCap = Paint.Cap.ROUND
            }

            paint.color = trackColor
            canvas.drawArc(bounds, 0f, 360f, false, paint)

            val sweep = fraction.coerceIn(0f, 1f) * 360f
            if (sweep > 1f) {
                paint.color = ringColor
                canvas.drawArc(bounds, -90f, sweep, false, paint)
            }
            return bitmap
        }

        private fun openAppIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getActivity(context, 0, intent, flags)
        }
    }
}
