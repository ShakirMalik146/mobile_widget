package com.example.datausagewidget

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/** Settings screen: what the rings show, the monthly limit, the billing-cycle day, live mode and a usage summary. */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var summary: TextView
    private lateinit var summaryPeriod: TextView
    private lateinit var modeGroup: RadioGroup
    private lateinit var liveSwitch: Switch
    private lateinit var limitInput: EditText
    private lateinit var cycleDayInput: EditText
    private var suppressSwitchListener = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = Prefs(this)
        summary = findViewById(R.id.summary)
        summaryPeriod = findViewById(R.id.summary_period)
        modeGroup = findViewById(R.id.network_mode_group)
        liveSwitch = findViewById(R.id.switch_live)
        limitInput = findViewById(R.id.input_limit)
        cycleDayInput = findViewById(R.id.input_cycle_day)

        modeGroup.check(
            when (prefs.networkMode) {
                NetworkMode.WIFI -> R.id.mode_wifi
                NetworkMode.BOTH -> R.id.mode_both
                NetworkMode.MOBILE -> R.id.mode_mobile
            }
        )
        limitInput.setText(formatNumber(prefs.limitGb))
        cycleDayInput.setText(prefs.cycleDay.toString())
        syncSwitch()

        liveSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchListener) return@setOnCheckedChangeListener
            prefs.liveUpdates = isChecked
            if (isChecked) enableLive() else stopLive()
        }
        findViewById<Button>(R.id.button_save).setOnClickListener { saveSettings() }
        findViewById<Button>(R.id.button_refresh).setOnClickListener { refreshWidget() }

        refreshSummary()
    }

    override fun onStart() {
        super.onStart()
        // Opening the app is also what happens when the widget is tapped, so refresh the widget too.
        thread { DataUsageWidgetProvider.updateAllWidgets(applicationContext) }
    }

    override fun onResume() {
        super.onResume()
        // The user may have stopped live mode from the notification while the app was in the background.
        syncSwitch()
    }

    private fun syncSwitch() {
        suppressSwitchListener = true
        liveSwitch.isChecked = prefs.liveUpdates
        suppressSwitchListener = false
    }

    private fun enableLive() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        } else {
            startLiveService()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS && liveSwitch.isChecked) {
            startLiveService()
        }
    }

    private fun startLiveService() {
        startForegroundService(Intent(this, LiveUpdateService::class.java))
    }

    private fun stopLive() {
        stopService(Intent(this, LiveUpdateService::class.java))
    }

    private fun saveSettings() {
        // Accept both "10.5" and "10,5" because keyboards differ by locale.
        val limit = limitInput.text.toString().replace(',', '.').toFloatOrNull()
        val day = cycleDayInput.text.toString().trim().toIntOrNull()

        if (limit == null || limit < 0.1f || limit > 1000f || day == null || day !in 1..28) {
            Toast.makeText(this, R.string.invalid_input, Toast.LENGTH_LONG).show()
            return
        }

        prefs.limitGb = limit
        prefs.cycleDay = day
        prefs.networkMode = selectedMode()
        refreshWidget()
        Toast.makeText(this, R.string.saved_toast, Toast.LENGTH_SHORT).show()
    }

    private fun selectedMode(): NetworkMode = when (modeGroup.checkedRadioButtonId) {
        R.id.mode_wifi -> NetworkMode.WIFI
        R.id.mode_both -> NetworkMode.BOTH
        else -> NetworkMode.MOBILE
    }

    private fun refreshWidget() {
        WidgetScheduler.schedule(this)
        thread { DataUsageWidgetProvider.updateAllWidgets(applicationContext) }
        refreshSummary()
    }

    private fun refreshSummary() {
        summary.setText(R.string.summary_loading)
        summaryPeriod.text = ""
        val mode = prefs.networkMode
        val limitBytes = (prefs.limitGb.toDouble() * 1_000_000_000.0).toLong()
        thread {
            val snapshot = UsageRepository.currentUsage(applicationContext, prefs.cycleDay, mode)
            runOnUiThread {
                val month = getString(R.string.summary_with_limit, formatBytes(snapshot.monthBytes), formatBytes(limitBytes))
                summary.text = listOf(
                    line(R.string.summary_day, formatBytes(snapshot.dayBytes)),
                    line(R.string.summary_week, formatBytes(snapshot.weekBytes)),
                    line(R.string.summary_month, month),
                    line(R.string.summary_year, formatBytes(snapshot.yearBytes))
                ).joinToString("\n")
                summaryPeriod.text = snapshot.periodLabel(this)
            }
        }
    }

    private fun line(labelRes: Int, value: String): String =
        getString(R.string.summary_line, getString(labelRes), value)

    /** "10" instead of "10.0", but keep decimals when they matter. */
    private fun formatNumber(value: Float): String =
        if (value == value.toLong().toFloat()) value.toLong().toString() else value.toString()

    companion object {
        private const val REQUEST_NOTIFICATIONS = 1001
    }
}
