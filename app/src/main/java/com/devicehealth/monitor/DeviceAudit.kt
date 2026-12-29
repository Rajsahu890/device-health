package com.devicehealth.monitor

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import java.util.Locale

data class DiagItem(
    val iconRes: Int,
    val title: String,
    val subtitle: String,
    val badge: String,
    val level: Int, // 0=ok, 1=warn, 2=danger
    val detail: String
)

data class Metrics(
    val batteryPct: Int,
    val batteryTempC: Float,
    val freeStorageGb: Double,
    val totalStorageGb: Double,
    val availRamGb: Double,
    val totalRamGb: Double,
    val isCharging: Boolean
)

object DeviceAudit {

    private val RISKY_PERMS = setOf(
        "android.permission.READ_SMS",
        "android.permission.RECEIVE_SMS",
        "android.permission.SYSTEM_ALERT_WINDOW",
        "android.permission.BIND_ACCESSIBILITY_SERVICE",
        "android.permission.REQUEST_INSTALL_PACKAGES",
        "android.permission.READ_CALL_LOG"
    )

    fun readMetrics(context: Context): Metrics {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val stat = StatFs(Environment.getDataDirectory().path)
        val freeGb = stat.availableBytes / (1024.0 * 1024.0 * 1024.0)
        val totalGb = stat.totalBytes / (1024.0 * 1024.0 * 1024.0)

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val availRam = mi.availMem / (1024.0 * 1024.0 * 1024.0)
        val totalRam = mi.totalMem / (1024.0 * 1024.0 * 1024.0)

        return Metrics(
            batteryPct = pct,
            batteryTempC = tempTenths / 10f,
            freeStorageGb = freeGb,
            totalStorageGb = totalGb,
            availRamGb = availRam,
            totalRamGb = totalRam,
            isCharging = charging
        )
    }

    @Suppress("DEPRECATION")
    fun runAudit(context: Context): Pair<Int, List<DiagItem>> {
        val m = readMetrics(context)
        val items = mutableListOf<DiagItem>()
        var score = 100

        // 1. Battery & Thermal
        val tempLevel = when {
            m.batteryTempC >= 42f -> { score -= 18; 2 }
            m.batteryTempC >= 38f -> { score -= 8; 1 }
            else -> 0
        }
        val stateTxt = if (m.isCharging) "Charging" else "Discharging"
        items.add(
            DiagItem(
                iconRes = R.drawable.ic_battery,
                title = "Battery & thermal",
                subtitle = String.format(Locale.US, "%d%% • %.1f °C • %s", m.batteryPct, m.batteryTempC, stateTxt),
                badge = when (tempLevel) { 2 -> "Hot"; 1 -> "Warm"; else -> "Normal" },
                level = tempLevel,
                detail = "Keep charge between 20–80% and avoid heavy gaming while charging. Temperatures above 40 °C accelerate battery wear."
            )
        )

        // 2. Storage
        val freePct = if (m.totalStorageGb > 0) (m.freeStorageGb / m.totalStorageGb) * 100.0 else 0.0
        val storLevel = when {
            freePct < 10.0 -> { score -= 18; 2 }
            freePct < 18.0 -> { score -= 8; 1 }
            else -> 0
        }
        items.add(
            DiagItem(
                iconRes = R.drawable.ic_storage,
                title = "Storage health",
                subtitle = String.format(Locale.US, "%.1f GB free of %.0f GB", m.freeStorageGb, m.totalStorageGb),
                badge = when (storLevel) { 2 -> "Low"; 1 -> "Watch"; else -> "Good" },
                level = storLevel,
                detail = "Maintain at least 15–20% free storage so background updates, indexing, and apps stay smooth."
            )
        )

        // 3. Real Suspicious Permission Scanner
        val pm = context.packageManager
        val flagged = mutableListOf<String>()
        val packages: List<PackageInfo> = try {
            pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        } catch (_: Exception) {
            emptyList()
        }

        for (pkg in packages) {
            val ai = pkg.applicationInfo ?: continue
            val isUserApp = (ai.flags and ApplicationInfo.FLAG_SYSTEM) == 0
            if (!isUserApp || pkg.packageName == context.packageName) continue
            val perms = pkg.requestedPermissions?.toSet() ?: continue
            val matched = perms.intersect(RISKY_PERMS)
            if (matched.size >= 2) {
                val label = pm.getApplicationLabel(ai).toString()
                flagged.add("$label (${matched.size} sensitive perms)")
            }
        }

        val secLevel = when {
            flagged.size >= 3 -> { score -= 16; 2 }
            flagged.isNotEmpty() -> { score -= 8; 1 }
            else -> 0
        }
        val secSub = if (flagged.isEmpty()) {
            "No risky permission combos found"
        } else {
            "${flagged.size} app(s) with multiple sensitive permissions"
        }
        val secDetail = if (flagged.isEmpty()) {
            "Scanned installed user apps for combinations of SMS, Call Log, Overlay, Accessibility, and APK Install permissions. All clear."
        } else {
                        "Apps requesting 2+ sensitive permissions (verify these are trusted):\n\n• " + flagged.joinToString("\n• ")

        }

        items.add(
            DiagItem(
                iconRes = R.drawable.ic_shield,
                title = "Permission & risk audit",
                subtitle = secSub,
                badge = when (secLevel) { 2 -> "Alert"; 1 -> "Review"; else -> "Clean" },
                level = secLevel,
                detail = secDetail
            )
        )

        return Pair(score.coerceIn(20, 100), items)
    }
}
