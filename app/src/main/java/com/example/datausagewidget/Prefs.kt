package com.example.datausagewidget

import android.content.Context

/** Small key-value store for the widget settings. */
class Prefs(context: Context) {

    private val sp = context.getSharedPreferences("data_usage_widget", Context.MODE_PRIVATE)

    /** Monthly data limit in GB. */
    var limitGb: Float
        get() = sp.getFloat(KEY_LIMIT_GB, DEFAULT_LIMIT_GB)
        set(value) {
            sp.edit().putFloat(KEY_LIMIT_GB, value).apply()
        }

    /** Day of month (1-28) on which the billing cycle starts. */
    var cycleDay: Int
        get() = sp.getInt(KEY_CYCLE_DAY, DEFAULT_CYCLE_DAY)
        set(value) {
            sp.edit().putInt(KEY_CYCLE_DAY, value).apply()
        }

    /** Which connection type the rings show. */
    var networkMode: NetworkMode
        get() = NetworkMode.entries[sp.getInt(KEY_NETWORK_MODE, 0).coerceIn(0, NetworkMode.entries.size - 1)]
        set(value) {
            sp.edit().putInt(KEY_NETWORK_MODE, value.ordinal).apply()
        }

    /** Whether the live-update service should run. */
    var liveUpdates: Boolean
        get() = sp.getBoolean(KEY_LIVE_UPDATES, false)
        set(value) {
            sp.edit().putBoolean(KEY_LIVE_UPDATES, value).apply()
        }

    companion object {
        const val DEFAULT_LIMIT_GB = 10f
        const val DEFAULT_CYCLE_DAY = 1
        private const val KEY_LIMIT_GB = "limit_gb"
        private const val KEY_CYCLE_DAY = "cycle_day"
        private const val KEY_NETWORK_MODE = "network_mode"
        private const val KEY_LIVE_UPDATES = "live_updates"
    }
}
