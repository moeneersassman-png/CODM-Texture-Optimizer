package com.nova.codmoptimizer

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.StatFs
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity() {
    private val bg = Color.rgb(7, 12, 23)
    private val panel = Color.rgb(15, 25, 43)
    private val cyan = Color.rgb(45, 211, 255)
    private val white = Color.rgb(235, 244, 255)
    private val muted = Color.rgb(145, 163, 187)
    private lateinit var content: LinearLayout
    private lateinit var ramValue: TextView
    private lateinit var tempValue: TextView
    private lateinit var storageValue: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        try {
            buildUi()
            refreshStats()
        } catch (error: Throwable) {
            showStartupError(error)
        }
    }

    private fun showStartupError(error: Throwable) {
        val details = android.util.Log.getStackTraceString(error)
        val scroll = ScrollView(this)
        val message = TextView(this).apply {
            setBackgroundColor(bg)
            setTextColor(white)
            textSize = 14f
            setPadding(dp(18), dp(24), dp(18), dp(24))
            text = "STARTUP ERROR\\n\\n" + error.javaClass.name + ": " + (error.message ?: "No error message") + "\\n\\n" + details
        }
        scroll.addView(message)
        setContentView(scroll)
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply { setBackgroundColor(bg); isFillViewport = true }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(22), dp(20), dp(28)) }
        scroll.addView(content)
        setContentView(scroll)
        text("NOVA PERFORMANCE LAB", 12, cyan, true, 2)
        text("CODM OPTIMIZER", 27, white, true, 2)
        text("VERSION 1.0  •  SNAPDRAGON 680", 11, muted, true, 18)
        val hero = card()
        hero.addView(TextView(this).apply { text = "GAMING STATUS"; setTextColor(muted); textSize = 11f; letterSpacing = .12f })
        hero.addView(TextView(this).apply { text = "READY TO PLAY"; setTextColor(cyan); textSize = 23f; setTypeface(null, 1); setPadding(0, dp(7), 0, dp(4)) })
        hero.addView(TextView(this).apply { text = "Live device readings. No fake FPS or boost claims."; setTextColor(muted); textSize = 12f })
        content.addView(hero)
        text("DEVICE MONITOR", 12, muted, true, 10)
        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        ramValue = statCard(stats, "AVAILABLE RAM", "--")
        tempValue = statCard(stats, "BATTERY TEMP", "--")
        content.addView(stats)
        storageValue = TextView(this).apply { textSize = 12f; setTextColor(muted); setPadding(dp(2), dp(8), 0, dp(12)) }
        content.addView(storageValue)
        button("REFRESH DEVICE STATUS") { refreshStats() }
        text("RAM CLEANER", 12, muted, true, 18)
        val ramNote = card()
        ramNote.addView(TextView(this).apply {
            text = "Choose apps you are not using and ask Android to stop their background processes. Do not select apps you need for notifications, music, downloads or messaging."
            setTextColor(white); textSize = 13f; setLineSpacing(dp(3).toFloat(), 1f)
        })
        content.addView(ramNote)
        button("SCAN & CLEAN SELECTED APPS") { showRamCleaner() }
        text("GAME TOOLS", 12, muted, true, 18)
        button("LAUNCH CALL OF DUTY: MOBILE") { launchCodm() }
        button("OPEN CODM APP SETTINGS") { openCodmSettings() }
        button("OPEN DISPLAY SETTINGS") { startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
        text("LOW-GRAPHICS SETUP", 12, muted, true, 18)
        val guide = card()
        listOf(
            "Graphics Quality  →  Low",
            "Frame Rate  →  Highest available stable option",
            "Depth of Field  →  Off",
            "Real-Time Shadows  →  Off",
            "Ragdoll  →  Off",
            "Bloom / Anti-Aliasing  →  Off, if available",
            "Download only the resource packs you need"
        ).forEach { line -> guide.addView(TextView(this).apply { text = "•  $line"; setTextColor(white); textSize = 13f; setPadding(0, dp(5), 0, dp(5)) }) }
        content.addView(guide)
        text("TEXTURE OPTIMIZER", 12, muted, true, 18)
        val note = card()
        note.addView(TextView(this).apply {
            text = "Directly lowering CODM's internal texture files is blocked by Android app isolation on a normal, non-rooted phone. This version does not modify game files or bypass anti-cheat. Use the in-game Graphics Quality setting above for a supported reduction in visual load."
            setTextColor(white); textSize = 13f; setLineSpacing(dp(3).toFloat(), 1f)
        })
        content.addView(note)
        text("SAFE MODE • NO ROOT REQUIRED • NO GAME FILE MODIFICATIONS", 10, muted, true, 18)
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(15), dp(14), dp(15), dp(14))
        setBackgroundColor(panel)
    }

    private fun statCard(parent: LinearLayout, label: String, initial: String): TextView {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(12), dp(8), dp(12)); setBackgroundColor(panel) }
        val labelView = TextView(this).apply { text = label; setTextColor(muted); textSize = 10f }
        val value = TextView(this).apply { text = initial; setTextColor(cyan); textSize = 22f; setTypeface(null, 1); setPadding(0, dp(7), 0, 0) }
        box.addView(labelView); box.addView(value)
        val lp = LinearLayout.LayoutParams(0, dp(82), 1f); lp.rightMargin = dp(6); parent.addView(box, lp)
        return value
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean, top: Int) {
        content.addView(TextView(this).apply {
            text = value; textSize = size.toFloat(); setTextColor(color); if (bold) setTypeface(null, 1)
            letterSpacing = if (size <= 12) .07f else 0f
            setPadding(dp(1), dp(top), 0, dp(7))
        })
    }

    private fun button(label: String, action: () -> Unit) {
        val view = TextView(this).apply {
            text = label; textSize = 13f; setTextColor(white); setTypeface(null, 1); gravity = Gravity.CENTER
            setPadding(dp(14), dp(16), dp(14), dp(16)); setBackgroundColor(Color.rgb(20, 48, 72)); isClickable = true; isFocusable = true
            setOnClickListener { action() }
        }
        val lp = LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(8); content.addView(view, lp)
    }

    private fun refreshStats() {
        try {
            val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo(); am.getMemoryInfo(info)
            ramValue.text = String.format(Locale.US, "%.1f GB", info.availMem / 1073741824.0)
        } catch (_: Exception) { ramValue.text = "N/A" }
        try {
            val battery = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val tenths = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
            tempValue.text = if (tenths >= 0) String.format(Locale.US, "%.1f°C", tenths / 10.0) else "N/A"
        } catch (_: Exception) { tempValue.text = "N/A" }
        try {
            val stat = StatFs(android.os.Environment.getDataDirectory().path)
            storageValue.text = String.format(Locale.US, "INTERNAL STORAGE FREE   %.1f GB", stat.availableBytes / 1073741824.0)
        } catch (_: Exception) { storageValue.text = "INTERNAL STORAGE FREE   N/A" }
    }

    private fun showRamCleaner() {
        try {
            val apps = packageManager.getInstalledApplications(0)
                .filter { it.packageName != packageName && packageManager.getLaunchIntentForPackage(it.packageName) != null }
                .sortedBy { packageManager.getApplicationLabel(it).toString().lowercase(Locale.getDefault()) }

            if (apps.isEmpty()) {
                Toast.makeText(this, "No user apps found.", Toast.LENGTH_SHORT).show()
                return
            }

            val labels = apps.map { packageManager.getApplicationLabel(it).toString() }.toTypedArray()
            val selected = BooleanArray(apps.size)
            AlertDialog.Builder(this)
                .setTitle("Select background apps")
                .setMultiChoiceItems(labels, selected) { _, which, checked -> selected[which] = checked }
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("CLEAN SELECTED") { _, _ ->
                    val chosen = apps.indices.filter { selected[it] }
                    if (chosen.isEmpty()) {
                        Toast.makeText(this, "No apps selected.", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }

                    val before = readAvailableRam()
                    val manager = getSystemService(ACTIVITY_SERVICE) as ActivityManager
                    var requested = 0
                    chosen.forEach { index ->
                        try {
                            manager.killBackgroundProcesses(apps[index].packageName)
                            requested++
                        } catch (_: Exception) { }
                    }
                    android.os.Handler(mainLooper).postDelayed({
                        val after = readAvailableRam()
                        refreshStats()
                        val difference = (after - before) / 1048576.0
                        val result = if (difference >= 0) {
                            String.format(Locale.US, "Cleanup requested for %d apps. Available RAM changed by +%.0f MB.", requested, difference)
                        } else {
                            String.format(Locale.US, "Cleanup requested for %d apps. Available RAM changed by %.0f MB.", requested, difference)
                        }
                        AlertDialog.Builder(this)
                            .setTitle("Cleanup finished")
                            .setMessage(result + "\\n\\nAndroid may restart apps when needed. RAM readings can fluctuate, and this does not guarantee higher FPS.")
                            .setPositiveButton("OK", null)
                            .show()
                    }, 1200)
                }
                .show()
        } catch (error: Exception) {
            Toast.makeText(this, "Could not scan apps: " + (error.message ?: "unknown error"), Toast.LENGTH_LONG).show()
        }
    }

    private fun readAvailableRam(): Long {
        val manager = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return info.availMem
    }

    private fun launchCodm() {
        val packages = listOf("com.activision.callofduty.shooter", "com.garena.game.codm", "com.vng.codmvn")
        val found = packages.firstNotNullOfOrNull { packageName ->
            try { packageManager.getLaunchIntentForPackage(packageName) } catch (_: Exception) { null }
        }
        if (found != null) startActivity(found) else Toast.makeText(this, "CODM not found. Install the game first.", Toast.LENGTH_LONG).show()
    }

    private fun openCodmSettings() {
        val packages = listOf("com.activision.callofduty.shooter", "com.garena.game.codm", "com.vng.codmvn")
        val pkg = packages.firstOrNull { try { packageManager.getApplicationInfo(it, 0); true } catch (_: Exception) { false } }
        if (pkg == null) { Toast.makeText(this, "CODM not found.", Toast.LENGTH_SHORT).show(); return }
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
