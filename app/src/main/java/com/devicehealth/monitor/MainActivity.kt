package com.devicehealth.monitor

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    // Secret Trigger #1: Silent Metric Sequence (RAM -> Battery -> Battery -> Storage)
    private val secretSequence = listOf("RAM", "BAT", "BAT", "STO")
    private val currentSequence = mutableListOf<String>()
    private var lastTapMs = 0L

    private lateinit var tvScore: TextView
    private lateinit var tvStatusTitle: TextView
    private lateinit var tvStatusSub: TextView
    private lateinit var tvBatteryVal: TextView
    private lateinit var tvStorageVal: TextView
    private lateinit var tvRamVal: TextView
    private lateinit var diagContainer: LinearLayout
    private lateinit var etSearch: EditText

    private var allItems: List<DiagItem> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvScore = findViewById(R.id.tvScore)
        tvStatusTitle = findViewById(R.id.tvStatusTitle)
        tvStatusSub = findViewById(R.id.tvStatusSub)
        tvBatteryVal = findViewById(R.id.tvBatteryVal)
        tvStorageVal = findViewById(R.id.tvStorageVal)
        tvRamVal = findViewById(R.id.tvRamVal)
        diagContainer = findViewById(R.id.diagContainer)
        etSearch = findViewById(R.id.etSearch)

        findViewById<TextView>(R.id.btnCheck).setOnClickListener {
            runScan(showFeedback = true)
        }

        findViewById<ImageView>(R.id.btnInfo).setOnClickListener {
            Toast.makeText(this, "Offline system diagnostics utility", Toast.LENGTH_SHORT).show()
        }

        // Silent sequence taps (no hints, no error toasts)
        findViewById<LinearLayout>(R.id.metricBattery).setOnClickListener { onMetricTap("BAT") }
        findViewById<LinearLayout>(R.id.metricStorage).setOnClickListener { onMetricTap("STO") }
        findViewById<LinearLayout>(R.id.metricRam).setOnClickListener { onMetricTap("RAM") }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderDiagnostics(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        runScan(showFeedback = false)
    }

    override fun onResume() {
        super.onResume()
        runScan(showFeedback = false)
    }

    private fun onMetricTap(code: String) {
        val now = System.currentTimeMillis()
        if (now - lastTapMs > 3000L) {
            currentSequence.clear()
        }
        lastTapMs = now
        currentSequence.add(code)
        if (currentSequence.size > secretSequence.size) {
            currentSequence.removeAt(0)
        }
        if (currentSequence == secretSequence) {
            currentSequence.clear()
            promptVaultPin()
        }
    }

    private fun promptVaultPin() {
        val prefs = getSharedPreferences("dh_vault", Context.MODE_PRIVATE)
        val savedPin = prefs.getString("pin", "1234") ?: "1234"

        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "Enter PIN"
            setPadding(48, 32, 48, 24)
        }

        AlertDialog.Builder(this)
            .setTitle("Private space")
            .setView(input)
            .setPositiveButton("Open") { _, _ ->
                if (input.text.toString() == savedPin) {
                    startActivity(Intent(this, PrivateSpaceActivity::class.java))
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun runScan(showFeedback: Boolean) {
        val metrics = DeviceAudit.readMetrics(this)
        tvBatteryVal.text = String.format(Locale.US, "%.0f °C", metrics.batteryTempC)
        tvStorageVal.text = String.format(Locale.US, "%.1f GB", metrics.freeStorageGb)
        tvRamVal.text = String.format(Locale.US, "%.1f GB", metrics.availRamGb)

        val (score, items) = DeviceAudit.runAudit(this)
        allItems = items
        tvScore.text = score.toString()
        tvStatusTitle.text = when {
            score >= 90 -> "System healthy"
            score >= 75 -> "Needs attention"
            else -> "Action recommended"
        }
        val t = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        tvStatusSub.text = "Checked today, $t"

        renderDiagnostics(etSearch.text?.toString().orEmpty())

        if (showFeedback) {
            Toast.makeText(this, "Scan complete", Toast.LENGTH_SHORT).show()
        }
    }

    private fun renderDiagnostics(query: String) {
        diagContainer.removeAllViews()
        val q = query.trim().lowercase(Locale.getDefault())
        val filtered = allItems.filter {
            q.isEmpty() ||
                it.title.lowercase(Locale.getDefault()).contains(q) ||
                it.subtitle.lowercase(Locale.getDefault()).contains(q) ||
                it.detail.lowercase(Locale.getDefault()).contains(q)
        }

        val inflater = LayoutInflater.from(this)
        if (filtered.isEmpty()) {
            val tv = TextView(this).apply {
                text = "No matching items"
                setPadding(40, 36, 40, 36)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.dh_muted))
                textSize = 13f
            }
            diagContainer.addView(tv)
            return
        }

        filtered.forEachIndexed { idx, item ->
            val row = inflater.inflate(R.layout.item_diag_row, diagContainer, false)
            row.findViewById<ImageView>(R.id.ivRowIcon).setImageResource(item.iconRes)
            row.findViewById<TextView>(R.id.tvRowTitle).text = item.title
            row.findViewById<TextView>(R.id.tvRowSub).text = item.subtitle

            val badge = row.findViewById<TextView>(R.id.tvRowBadge)
            badge.text = item.badge
            when (item.level) {
                2 -> {
                    badge.setBackgroundResource(R.drawable.bg_badge_danger)
                    badge.setTextColor(ContextCompat.getColor(this, R.color.dh_danger))
                }
                1 -> {
                    badge.setBackgroundResource(R.drawable.bg_badge_warn)
                    badge.setTextColor(ContextCompat.getColor(this, R.color.dh_warn))
                }
                else -> {
                    badge.setBackgroundResource(R.drawable.bg_badge_ok)
                    badge.setTextColor(ContextCompat.getColor(this, R.color.dh_ok))
                }
            }

            if (idx == filtered.lastIndex) {
                row.findViewById<View>(R.id.rowDivider).visibility = View.GONE
            }

            row.setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle(item.title)
                    .setMessage(item.detail)
                    .setPositiveButton("Done", null)
                    .show()
            }
            diagContainer.addView(row)
        }
    }
}
