package com.nova.codmoptimizer

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.StatFs
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.EditText
import android.text.InputType
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val bg = Color.rgb(5, 3, 12)
    private val panel = Color.rgb(15, 10, 25)
    private val cyan = Color.rgb(174, 76, 255)
    private val white = Color.rgb(235, 244, 255)
    private val muted = Color.rgb(145, 163, 187)
    private lateinit var content: LinearLayout
    private lateinit var ramValue: TextView
    private lateinit var tempValue: TextView
    private lateinit var cpuValue: TextView
    private val thermalHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val cpuRefreshTask = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                updateCpuTemperature()
                thermalHandler.postDelayed(this, 5_000)
            }
        }
    }
    private lateinit var storageValue: TextView
    private var gamingModeOn = false
    private var previousInterruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL
    private val worker = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rikka.shizuku.Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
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

    override fun onResume() {
        super.onResume()
        thermalHandler.removeCallbacks(cpuRefreshTask)
        thermalHandler.post(cpuRefreshTask)
    }

    override fun onPause() {
        thermalHandler.removeCallbacks(cpuRefreshTask)
        super.onPause()
    }

    override fun onDestroy() {
        thermalHandler.removeCallbacks(cpuRefreshTask)
        footstepEq?.release()
        footstepEq = null
        volumeEnhancer?.release()
        volumeEnhancer = null
        rikka.shizuku.Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        worker.shutdownNow()
        super.onDestroy()
    }

    private var footstepEq: android.media.audiofx.Equalizer? = null
    private var eqToggleButton: TextView? = null
    private var volumeEnhancer: android.media.audiofx.LoudnessEnhancer? = null
    private var volumeBoostMb = 2000

    private fun isFootstepEqEnabled(): Boolean =
        try { footstepEq?.enabled == true } catch (_: Exception) { false }

    private fun isVolumeBoostEnabled(): Boolean =
        try { volumeEnhancer?.enabled == true } catch (_: Exception) { false }

    private fun updateEqToggleLabel() {
        val enabled = isFootstepEqEnabled()
        eqToggleButton?.text = if (enabled) "FOOTSTEP EQ: ON  •  TAP TO TURN OFF" else "FOOTSTEP EQ: OFF  •  TAP TO TURN ON"
    }

    private fun toggleFootstepEq() {
        try {
            val isNewEffect = footstepEq == null
            val eq = footstepEq ?: android.media.audiofx.Equalizer(0, 0).also { footstepEq = it }
            val nextState = !isFootstepEqEnabled()
            if (nextState && isNewEffect) {
                val range = eq.bandLevelRange
                for (i in 0 until eq.numberOfBands.toInt()) {
                    val hz = eq.getCenterFreq(i.toShort()) / 1000
                    val gain = when {
                        hz < 100 -> -500
                        hz < 300 -> -300
                        hz < 1000 -> 0
                        hz < 2000 -> 200
                        hz < 6000 -> 400
                        hz < 12000 -> 200
                        else -> 0
                    }
                    eq.setBandLevel(i.toShort(), gain.coerceIn(range[0].toInt(), range[1].toInt()).toShort())
                }
            }
            eq.enabled = nextState
            updateEqToggleLabel()
            Toast.makeText(this, if (eq.enabled) "Footstep EQ preset is ON" else "Footstep EQ is OFF", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "EQ could not be enabled: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun toggleVolumeBoost() {
        try {
            val enhancer = volumeEnhancer ?: android.media.audiofx.LoudnessEnhancer(0).also { volumeEnhancer = it }
            val nextState = !isVolumeBoostEnabled()
            enhancer.setTargetGain(volumeBoostMb)
            enhancer.enabled = nextState
            Toast.makeText(this, if (nextState) "Volume Boost is ON" else "Volume Boost is OFF", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Volume Boost could not be enabled: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private val shizukuPermissionListener = rikka.shizuku.Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == 420) {
            Toast.makeText(this, if (grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED) "Shizuku authorized" else "Permission denied", Toast.LENGTH_LONG).show()
        }
    }

    private var displayService: IDisplayService? = null
    private var displayConnection: android.content.ServiceConnection? = null
    private val displayPrefs get() = getSharedPreferences("display_profiles", MODE_PRIVATE)

    private fun withDisplayService(action: (IDisplayService) -> Unit) {
        displayService?.let { if (it.asBinder().isBinderAlive) { action(it); return } }
        try {
            if (!rikka.shizuku.Shizuku.pingBinder() ||
                rikka.shizuku.Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                authorizeShizuku()
                return
            }
            val args = rikka.shizuku.Shizuku.UserServiceArgs(
                android.content.ComponentName(this, DisplayService::class.java)
            ).daemon(false).processNameSuffix("display").debuggable(false).version(2)
            val connection = object : android.content.ServiceConnection {
                override fun onServiceConnected(name: android.content.ComponentName?, binder: android.os.IBinder?) {
                    val service = IDisplayService.Stub.asInterface(binder)
                    displayService = service
                    if (service != null) runOnUiThread { try { action(service) } catch (e: Exception) {
                        Toast.makeText(this@MainActivity, "Display service: ${e.message}", Toast.LENGTH_LONG).show()
                    } }
                }
                override fun onServiceDisconnected(name: android.content.ComponentName?) { displayService = null }
            }
            displayConnection = connection
            rikka.shizuku.Shizuku.bindUserService(args, connection)
        } catch (e: Exception) {
            Toast.makeText(this, "Display service unavailable: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showDisplayProfiles(service: IDisplayService) {
        val status = service.size
        val match = Regex("Physical size:\\s*(\\d+)x(\\d+)").find(status)
        if (match == null) {
            Toast.makeText(this, "Cannot read display size: $status", Toast.LENGTH_LONG).show()
            return
        }
        val width = match.groupValues[1].toInt()
        val height = match.groupValues[2].toInt()
        val labels = arrayOf(
            "90% resolution (same aspect ratio)",
            "80% resolution (same aspect ratio)",
            "70% resolution (same aspect ratio)",
            "STRETCH MULTIPLIER SLIDER",
            "18:9 stretch test (system display)",
            "20:9 stretch test (system display)",
            "CUSTOM STRETCH WIDTH × HEIGHT",
            "APPLY SAVED CUSTOM PROFILE"
        )
        AlertDialog.Builder(this).setTitle("Display & stretch resolution")
            .setItems(labels) { _, which ->
                when (which) {
                    in 0..2 -> {
                        val factor = listOf(.9, .8, .7)[which]
                        val h = (height * factor).toInt() / 2 * 2
                        val w = (width * factor).toInt() / 2 * 2
                        applyDisplay(service, w, h, status)
                    }
                    3 -> showStretchSlider(service, status, width, height)
                    in 4..5 -> {
                        val factor = .8
                        val h = (height * factor).toInt() / 2 * 2
                        val landscapeDenominator = listOf(16, 18, 20)[which - 3]
                        val w = (h * 9 / landscapeDenominator).toInt() / 2 * 2
                        applyDisplay(service, w, h, status)
                    }
                    6 -> showCustomDisplayProfile(service, status, width, height)
                    7 -> {
                        val savedWidth = displayPrefs.getInt("custom_width", 0)
                        val savedHeight = displayPrefs.getInt("custom_height", 0)
                        if (savedWidth <= 0 || savedHeight <= 0) {
                            Toast.makeText(this, "No saved custom profile yet. Choose CUSTOM STRETCH WIDTH × HEIGHT first.", Toast.LENGTH_LONG).show()
                        } else {
                            applyDisplay(service, savedWidth, savedHeight, status)
                        }
                    }
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun activateBluetoothStereoMode() {
        try {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            // Ask Android to leave Bluetooth call audio mode. This is best-effort:
            // Discord/GBox can request headset communication audio again.
            audio.stopBluetoothSco()
            audio.isBluetoothScoOn = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audio.clearCommunicationDevice()
            }
            audio.mode = AudioManager.MODE_NORMAL
            Toast.makeText(this, "Requested normal Bluetooth media audio", Toast.LENGTH_LONG).show()
            AlertDialog.Builder(this)
                .setTitle("Bluetooth stereo + phone mic")
                .setMessage(
                    "1. Open your paired Bluetooth headset settings.\n\n" +
                    "2. Turn OFF “Phone calls” / “Calls” if that option is available.\n" +
                    "3. Keep “Media audio” ON.\n\n" +
                    "4. In Discord, allow microphone access and use the phone microphone / Default input if offered.\n\n" +
                    "Then join voice chat and test CODM. If Discord or GBox re-enables headset call audio, Android may switch back to mono. This app cannot force another app's microphone choice or override every headset's Bluetooth profile."
                )
                .setPositiveButton("OPEN BLUETOOTH SETTINGS") { _, _ ->
                    try {
                        startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                    } catch (_: Exception) {
                        startActivity(Intent(Settings.ACTION_SETTINGS))
                    }
                }
                .setNegativeButton("DONE", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not change Bluetooth audio mode: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showTouchTest() {
        val pad = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(cyan)
            textSize = 20f
            setBackgroundColor(panel)
            text = "Swipe continuously here\n\nWaiting for touch"
        }
        val samples = java.util.ArrayDeque<Long>()
        pad.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    samples.clear()
                    samples.addLast(event.eventTime)
                    pad.text = "Keep swiping"
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    for (i in 0 until event.historySize) samples.addLast(event.getHistoricalEventTime(i))
                    samples.addLast(event.eventTime)
                    val now = event.eventTime
                    while (samples.isNotEmpty() && samples.peekFirst() < now - 1000L) samples.removeFirst()
                    val span = if (samples.size > 1) now - samples.peekFirst() else 0L
                    val rate = if (span >= 250L) (samples.size - 1) * 1000.0 / span else 0.0
                    pad.text = if (span >= 250L) String.format(Locale.US, "%.0f samples/s\\nSwipe continuously", rate) else "Keep swiping"
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    samples.clear()
                    pad.append("\\nLifted")
                }
            }
            true
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
        }
        container.addView(pad, LinearLayout.LayoutParams(-1, dp(220)))
        container.addView(TextView(this).apply {
            text = "Measures Android-delivered movement samples in this app, including historical samples. Not the hardware maximum or CODM's touch rate. No system setting is changed."
            setTextColor(muted); textSize = 13f; setPadding(0, dp(12), 0, 0)
        })
        AlertDialog.Builder(this).setTitle("Touch response test").setView(container)
            .setPositiveButton("DONE", null).show()
    }

    private fun showStretchSlider(service: IDisplayService, status: String, width: Int, height: Int) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        val multiplier = TextView(this).apply { textSize = 26f; setTextColor(cyan); gravity = Gravity.CENTER }
        val resolution = TextView(this).apply { textSize = 14f; setTextColor(white); gravity = Gravity.CENTER }
        root.addView(multiplier)
        root.addView(resolution)
        val seek = android.widget.SeekBar(this).apply { max = 99; progress = 47 }
        root.addView(seek)
        fun target(): Pair<Int, Int> {
            val factor = 1.0 + seek.progress / 100.0
            // Keep the short physical side unchanged and reduce the long side,
            // matching the demonstrated 3168x1440 -> 2155x1440 calculation.
            return if (width <= height) {
                val newLongSide = ((height / factor).toInt().coerceAtLeast(480) / 2) * 2
                Pair(width, newLongSide)
            } else {
                val newLongSide = ((width / factor).toInt().coerceAtLeast(480) / 2) * 2
                Pair(newLongSide, height)
            }
        }
        fun refresh() {
            val factor = 1.0 + seek.progress / 100.0
            val (w, h) = target()
            multiplier.text = String.format(Locale.US, "%.2f×", factor)
            resolution.text = "${width} × ${height}  →  ${w} × ${h}"
        }
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) { refresh() }
            override fun onStartTrackingTouch(bar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(bar: android.widget.SeekBar?) {}
        })
        val presets = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (p in listOf(10, 17, 31, 50, 99)) {
            presets.addView(TextView(this).apply {
                text = String.format(Locale.US, "%.2f×", 1.0 + p / 100.0)
                textSize = 12f; setTextColor(cyan); gravity = Gravity.CENTER
                setOnClickListener { seek.progress = p }
            }, LinearLayout.LayoutParams(0, dp(44), 1f))
        }
        root.addView(presets)
        root.addView(TextView(this).apply {
            text = "Experimental system-wide display size. EMUI may letterbox instead of stretching. Restore if the screen becomes hard to use."
            textSize = 12f; setTextColor(muted); setPadding(0, dp(10), 0, 0)
        })
        refresh()
        AlertDialog.Builder(this).setTitle("Stretch multiplier")
            .setView(root)
            .setPositiveButton("APPLY") { _, _ ->
                val (w, h) = target()
                applyDisplay(service, w, h, status)
            }
            .setNegativeButton("CANCEL", null).show()
    }

    private fun showCustomDisplayProfile(service: IDisplayService, status: String, currentWidth: Int, currentHeight: Int) {
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val widthInput = EditText(this).apply {
            hint = "Width in pixels"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setText(displayPrefs.getInt("custom_width", currentWidth).toString())
        }
        val heightInput = EditText(this).apply {
            hint = "Height in pixels"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setText(displayPrefs.getInt("custom_height", currentHeight).toString())
        }
        fields.addView(TextView(this).apply { text = "WIDTH"; setTextColor(muted); textSize = 11f })
        fields.addView(widthInput)
        fields.addView(TextView(this).apply { text = "HEIGHT"; setTextColor(muted); textSize = 11f; setPadding(0, dp(10), 0, 0) })
        fields.addView(heightInput)
        val dialog = AlertDialog.Builder(this)
            .setTitle("CUSTOM STRETCH RESOLUTION")
            .setMessage("Enter width and height in pixels. Use even values between 480 and 4096. This changes Android's system-wide display size, not CODM files.")
            .setView(fields)
            .setPositiveButton("SAVE & APPLY", null)
            .setNeutralButton("SAVE ONLY", null)
            .setNegativeButton("CANCEL", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val w = widthInput.text.toString().toIntOrNull()
                val h = heightInput.text.toString().toIntOrNull()
                if (w == null || h == null || w !in 480..4096 || h !in 480..4096 || w % 2 != 0 || h % 2 != 0) {
                    Toast.makeText(this, "Enter even pixel values from 480 to 4096.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                displayPrefs.edit().putInt("custom_width", w).putInt("custom_height", h).apply()
                dialog.dismiss()
                applyDisplay(service, w, h, status)
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val w = widthInput.text.toString().toIntOrNull()
                val h = heightInput.text.toString().toIntOrNull()
                if (w == null || h == null || w !in 480..4096 || h !in 480..4096 || w % 2 != 0 || h % 2 != 0) {
                    Toast.makeText(this, "Enter even pixel values from 480 to 4096.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                displayPrefs.edit().putInt("custom_width", w).putInt("custom_height", h).apply()
                Toast.makeText(this, "Custom profile saved: ${w}x${h}", Toast.LENGTH_LONG).show()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun applyDisplay(service: IDisplayService, w: Int, h: Int, status: String) {
        if (!displayPrefs.contains("original")) {
            val override = Regex("Override size:\\s*(\\d+x\\d+)").find(status)?.groupValues?.get(1) ?: "reset"
            displayPrefs.edit().putString("original", override).commit()
        }
        val result = service.setSize(w, h)
        if (result.startsWith("ERROR")) {
            Toast.makeText(this, result, Toast.LENGTH_LONG).show()
            return
        }
        val dialog = AlertDialog.Builder(this).setTitle("Keep display size?")
            .setMessage("New size: ${w}x${h}. Restore automatically in 15 seconds unless you keep it.")
            .setCancelable(false)
            .setPositiveButton("KEEP", null)
            .setNegativeButton("RESTORE") { _, _ -> restoreDisplay(service) }.create()
        dialog.show()
        thermalHandler.postDelayed({
            if (dialog.isShowing) {
                try { restoreDisplay(service) } catch (_: Exception) { }
                dialog.dismiss()
            }
        }, 15000)
    }

    private fun restoreDisplay(service: IDisplayService) {
        val original = displayPrefs.getString("original", null)
        if (original == null) {
            Toast.makeText(this, "No saved display size.", Toast.LENGTH_SHORT).show()
            return
        }
        val parts = original.split("x")
        val result = if (original == "reset") service.resetSize()
            else if (parts.size == 2) service.setSize(parts[0].toInt(), parts[1].toInt())
            else "ERROR: invalid saved size"
        if (!result.startsWith("ERROR")) displayPrefs.edit().remove("original").apply()
        Toast.makeText(this, if (result.startsWith("ERROR")) result else "Original display restored", Toast.LENGTH_LONG).show()
    }

    private fun authorizeShizuku() {
        try {
            if (!rikka.shizuku.Shizuku.pingBinder()) {
                Toast.makeText(this, "Start Shizuku first, then return here.", Toast.LENGTH_LONG).show()
                return
            }
            if (rikka.shizuku.Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Shizuku connected and authorized", Toast.LENGTH_LONG).show()
            } else {
                rikka.shizuku.Shizuku.requestPermission(420)
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Shizuku unavailable: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showVolumeBoostPanel() {
        try {
            val enhancer = volumeEnhancer ?: android.media.audiofx.LoudnessEnhancer(0).also { volumeEnhancer = it }
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), dp(8))
            }
            val value = TextView(this).apply {
                textSize = 23f; setTextColor(cyan); gravity = Gravity.CENTER
            }
            val status = TextView(this).apply {
                textSize = 13f; gravity = Gravity.CENTER; setPadding(0, dp(7), 0, dp(5))
            }
            val seek = android.widget.SeekBar(this).apply {
                max = 600
                progress = (volumeBoostMb / 10).coerceIn(0, 600)
            }
            fun refreshStatus() {
                val on = isVolumeBoostEnabled()
                status.text = if (on) "● VOLUME BOOST IS ON" else "○ VOLUME BOOST IS OFF"
                status.setTextColor(if (on) Color.rgb(82, 230, 125) else muted)
            }
            fun refreshValue() {
                volumeBoostMb = seek.progress * 10
                value.text = String.format(Locale.US, "BOOST LEVEL  +%.1f dB", volumeBoostMb / 1000.0)
            }
            seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                    refreshValue()
                    try { enhancer.setTargetGain(volumeBoostMb) } catch (_: Exception) { }
                }
                override fun onStartTrackingTouch(bar: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(bar: android.widget.SeekBar?) {}
            })
            var changingSwitch = false
            val enabled = android.widget.Switch(this).apply {
                text = "ENABLE VOLUME BOOST"
                setTextColor(white)
                isChecked = isVolumeBoostEnabled()
                setOnCheckedChangeListener { _, checked ->
                    if (changingSwitch) return@setOnCheckedChangeListener
                    try {
                        enhancer.setTargetGain(volumeBoostMb)
                        enhancer.enabled = checked
                    } catch (e: Exception) {
                        changingSwitch = true
                        isChecked = false
                        changingSwitch = false
                        Toast.makeText(this@MainActivity, "Volume Boost failed: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                    refreshStatus()
                }
            }
            refreshValue()
            refreshStatus()
            root.addView(value)
            root.addView(status)
            root.addView(seek)
            root.addView(enabled)
            root.addView(TextView(this).apply {
                text = "Up to +6.0 dB. Start around +2.0 dB. High levels can cause clipping or distortion. ON confirms Android enabled the effect; Huawei may still route CODM audio around it."
                setTextColor(muted); textSize = 12f; setPadding(0, dp(12), 0, 0)
            })
            val dialog = AlertDialog.Builder(this).setTitle("VOLUME BOOST")
                .setView(root)
                .setPositiveButton("DONE", null)
                .setNeutralButton("TURN OFF") { _, _ ->
                    try { enhancer.enabled = false } catch (_: Exception) { }
                    enabled.isChecked = false
                    refreshStatus()
                    Toast.makeText(this, "Volume Boost is OFF", Toast.LENGTH_SHORT).show()
                }.create()
            dialog.setOnDismissListener { if (currentPage == "audio") renderPage("audio") }
            dialog.show()
        } catch (e: Exception) {
            volumeEnhancer?.release()
            volumeEnhancer = null
            Toast.makeText(this, "Volume boost unavailable: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showFootstepEqPanel() {
        try {
            val eq = footstepEq ?: android.media.audiofx.Equalizer(0, 0).also { footstepEq = it }
            val range = eq.bandLevelRange
            val minLevel = range[0].toInt()
            val maxLevel = range[1].toInt()
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), dp(8))
            }
            val frequencies = (0 until eq.numberOfBands.toInt()).map { eq.getCenterFreq(it.toShort()) / 1000 }
            val status = TextView(this).apply {
                textSize = 13f; gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(8))
            }
            fun refreshStatus() {
                val on = try { eq.enabled } catch (_: Exception) { false }
                status.text = if (on) "● FOOTSTEP EQ IS ON" else "○ FOOTSTEP EQ IS OFF"
                status.setTextColor(if (on) Color.rgb(82, 230, 125) else muted)
            }
            root.addView(status)
            val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            root.addView(presetRow)
            val footstep = TextView(this).apply {
                text = "FOOTSTEPS"; setTextColor(cyan); textSize = 12f
                gravity = Gravity.CENTER; setPadding(dp(8), dp(12), dp(8), dp(12))
                isClickable = true
                setOnClickListener {
                    for (i in frequencies.indices) {
                        val hz = frequencies[i]
                        val gain = when {
                            hz < 100 -> -500
                            hz < 300 -> -300
                            hz < 1000 -> 0
                            hz < 2000 -> 200
                            hz < 6000 -> 400
                            hz < 12000 -> 200
                            else -> 0
                        }
                        eq.setBandLevel(i.toShort(), gain.coerceIn(minLevel, maxLevel).toShort())
                    }
                    eq.enabled = true
                    refreshStatus()
                    Toast.makeText(this@MainActivity, "Footstep preset applied • EQ ON", Toast.LENGTH_SHORT).show()
                }
            }
            val flat = TextView(this).apply {
                text = "FLAT"; setTextColor(cyan); textSize = 12f
                gravity = Gravity.CENTER; setPadding(dp(8), dp(12), dp(8), dp(12))
                isClickable = true
                setOnClickListener {
                    for (i in frequencies.indices) eq.setBandLevel(i.toShort(), 0.coerceIn(minLevel, maxLevel).toShort())
                    eq.enabled = true
                    refreshStatus()
                    Toast.makeText(this@MainActivity, "Flat EQ applied • EQ ON", Toast.LENGTH_SHORT).show()
                }
            }
            presetRow.addView(footstep, LinearLayout.LayoutParams(0, -2, 1f))
            presetRow.addView(flat, LinearLayout.LayoutParams(0, -2, 1f))
            if (!eq.enabled) {
                for (i in frequencies.indices) {
                    val hz = frequencies[i]
                    val gain = when {
                        hz < 100 -> -500
                        hz < 300 -> -300
                        hz < 1000 -> 0
                        hz < 2000 -> 200
                        hz < 6000 -> 400
                        hz < 12000 -> 200
                        else -> 0
                    }
                    eq.setBandLevel(i.toShort(), gain.coerceIn(minLevel, maxLevel).toShort())
                }
                eq.enabled = true
            }
            refreshStatus()
            for (i in frequencies.indices) {
                val label = TextView(this).apply {
                    text = "${frequencies[i]} Hz  •  ${"%.1f".format(Locale.US, eq.getBandLevel(i.toShort()) / 100.0)} dB"
                    setTextColor(white); textSize = 12f; setPadding(0, dp(10), 0, 0)
                }
                val seek = android.widget.SeekBar(this).apply {
                    max = (maxLevel - minLevel).coerceAtLeast(1)
                    progress = (eq.getBandLevel(i.toShort()).toInt() - minLevel).coerceIn(0, this.max)
                    setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(bar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                            val level = progress + minLevel
                            try {
                                eq.setBandLevel(i.toShort(), level.coerceIn(minLevel, maxLevel).toShort())
                                label.text = "${frequencies[i]} Hz  •  ${"%.1f".format(Locale.US, level / 100.0)} dB"
                                eq.enabled = true
                                refreshStatus()
                            } catch (_: Exception) { }
                        }
                        override fun onStartTrackingTouch(bar: android.widget.SeekBar?) {}
                        override fun onStopTrackingTouch(bar: android.widget.SeekBar?) {}
                    })
                }
                root.addView(label)
                root.addView(seek)
            }
            val dialog = AlertDialog.Builder(this)
                .setTitle("FOOTSTEP EQ STUDIO")
                .setView(root)
                .setPositiveButton("DONE", null)
                .setNeutralButton("TURN EQ OFF") { _, _ ->
                    eq.enabled = false
                    refreshStatus()
                    updateEqToggleLabel()
                    Toast.makeText(this, "Footstep EQ is OFF", Toast.LENGTH_SHORT).show()
                }
                .create()
            dialog.setOnDismissListener { if (currentPage == "audio") renderPage("audio") }
            dialog.show()
        } catch (e: Exception) {
            footstepEq?.release()
            footstepEq = null
            Toast.makeText(this, "EQ unavailable on this audio route: ${e.message}", Toast.LENGTH_LONG).show()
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
            text = "STARTUP ERROR\n\n" + error.javaClass.name + ": " + (error.message ?: "No error message") + "\n\n" + details
        }
        scroll.addView(message)
        setContentView(scroll)
    }

    private lateinit var rootLayout: LinearLayout
    private lateinit var bottomNavigation: LinearLayout
    private var currentPage = "home"

    private fun buildUi() {
        window.statusBarColor = bg
        window.navigationBarColor = bg
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = ScrollView.OVER_SCROLL_NEVER
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(18))
        }
        scroll.addView(content)
        rootLayout.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        bottomNavigation = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(7), dp(5), dp(7))
            background = rounded(Color.rgb(8, 6, 15), dp(18), Color.rgb(57, 23, 91))
        }
        rootLayout.addView(bottomNavigation, LinearLayout.LayoutParams(-1, dp(66)).apply {
            leftMargin = dp(8); rightMargin = dp(8); bottomMargin = dp(7)
        })
        setContentView(rootLayout)
        renderPage("home")
    }

    private val purple: Int = Color.rgb(151, 35, 255)
    private val purpleBright: Int = Color.rgb(194, 111, 255)

    private fun renderPage(page: String) {
        currentPage = page
        content.removeAllViews()
        when (page) {
            "home" -> renderHome()
            "display" -> renderDisplayPage()
            "audio" -> renderAudioPage()
            "ram" -> renderRamPage()
            "bluetooth" -> renderBluetoothPage()
            "settings" -> renderSettingsPage()
            "about" -> renderAboutPage()
            "tools" -> renderToolsPage()
        }
        renderBottomNavigation()
    }

    private fun renderBottomNavigation() {
        bottomNavigation.removeAllViews()
        val tabs = listOf(
            Triple("⌂", "Home", "home"),
            Triple("⚒", "Tools", "tools"),
            Triple("⚙", "Settings", "settings"),
            Triple("ⓘ", "About", "about")
        )
        tabs.forEach { item ->
            val active = currentPage == item.third ||
                (currentPage in listOf("display", "audio", "ram", "bluetooth") && item.third == "home")
            val tab = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(2), dp(4), dp(2))
                isClickable = true
                isFocusable = true
                setOnClickListener { renderPage(item.third) }
            }
            tab.addView(TextView(this).apply {
                text = item.first
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(if (active) purpleBright else muted)
            })
            tab.addView(TextView(this).apply {
                text = item.second
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(if (active) purpleBright else muted)
            })
            bottomNavigation.addView(tab, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    private fun pageHeading(icon: String, title: String, subtitle: String = "") {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(5), 0, dp(17))
        }
        val back = TextView(this).apply {
            text = if (currentPage == "home" || currentPage == "tools" || currentPage == "settings" || currentPage == "about") "" else "‹"
            textSize = 32f
            setTextColor(white)
            setPadding(0, 0, dp(14), 0)
            setOnClickListener { renderPage("home") }
        }
        row.addView(back)
        row.addView(TextView(this).apply {
            text = icon
            textSize = 22f
            setTextColor(purpleBright)
            setPadding(0, 0, dp(9), 0)
        })
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        labels.addView(TextView(this).apply {
            text = title
            textSize = 17f
            setTypeface(null, 1)
            setTextColor(white)
        })
        if (subtitle.isNotEmpty()) labels.addView(TextView(this).apply {
            text = subtitle
            textSize = 11f
            setTextColor(muted)
        })
        row.addView(labels)
        content.addView(row)
    }

    private fun infoCard(title: String, description: String, icon: String = ""): LinearLayout {
        val box = card()
        if (icon.isNotEmpty()) box.addView(TextView(this).apply {
            text = icon
            textSize = 24f
            setTextColor(purpleBright)
            setPadding(0, 0, 0, dp(5))
        })
        box.addView(TextView(this).apply {
            text = title
            setTextColor(white)
            textSize = 15f
            setTypeface(null, 1)
        })
        box.addView(TextView(this).apply {
            text = description
            setTextColor(muted)
            textSize = 12f
            setPadding(0, dp(4), 0, 0)
        })
        content.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
        return box
    }

    private fun actionCard(title: String, description: String, icon: String = "›", action: () -> Unit) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(13), dp(14))
            background = rounded(panel, dp(16), Color.rgb(55, 28, 82))
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        labels.addView(TextView(this).apply {
            text = title; textSize = 14f; setTypeface(null, 1); setTextColor(white)
        })
        labels.addView(TextView(this).apply {
            text = description; textSize = 11f; setTextColor(muted); setPadding(0, dp(3), 0, 0)
        })
        box.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(TextView(this).apply {
            text = icon; textSize = 23f; setTextColor(purpleBright)
        })
        content.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }

    private fun neonToggle(title: String, detail: String, enabled: Boolean, action: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(13), dp(13), dp(13))
            background = rounded(panel, dp(15), Color.rgb(55, 28, 82))
            isClickable = true
            setOnClickListener { action() }
        }
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        labels.addView(TextView(this).apply { text = title; textSize = 14f; setTypeface(null, 1); setTextColor(white) })
        labels.addView(TextView(this).apply { text = detail; textSize = 11f; setTextColor(muted); setPadding(0, dp(3), 0, 0) })
        row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(TextView(this).apply {
            text = if (enabled) "● ON" else "○ OFF"
            textSize = 12f
            setTypeface(null, 1)
            setTextColor(if (enabled) purpleBright else muted)
            background = rounded(if (enabled) Color.rgb(49, 9, 82) else Color.rgb(31, 27, 39), dp(18), purple)
            setPadding(dp(12), dp(7), dp(12), dp(7))
        })
        content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
    }

    private fun renderHome() {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(15), dp(17), dp(15), dp(17))
            background = roundedGradient(Color.rgb(25, 5, 45), Color.rgb(7, 5, 15), dp(20), purple)
        }
        header.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.codm_optimizer_logo_v25)
            contentDescription = "CODM Optimizer logo"
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
        }, LinearLayout.LayoutParams(-1, dp(220)))
        header.addView(TextView(this).apply {
            text = "MAX FPS  •  BETTER AUDIO  •  ZERO LAG"; textSize = 10f; gravity = Gravity.CENTER
            setTextColor(muted); setPadding(0, dp(8), 0, dp(14))
        })
        header.addView(TextView(this).apply {
            text = "✓   OPTIMIZER READY"; textSize = 14f; setTypeface(null, 1); gravity = Gravity.CENTER
            setTextColor(Color.rgb(76, 235, 102)); background = rounded(Color.rgb(19, 19, 29), dp(14), Color.rgb(79, 35, 111))
            setPadding(dp(12), dp(13), dp(12), dp(13))
        })
        content.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        ramValue = statCard(stats, "AVAILABLE RAM", "--")
        tempValue = statCard(stats, "BATTERY TEMP", "--")
        cpuValue = statCard(stats, "CPU TEMP", "--")
        content.addView(stats)
        storageValue = TextView(this).apply { textSize = 10f; setTextColor(muted); setPadding(dp(4), dp(8), 0, dp(9)) }
        content.addView(storageValue)
        refreshStats()
        val grid = listOf(
            Triple("▣", "FPS & Display Settings", "display"),
            Triple("♫", "Audio Enhancements", "audio"),
            Triple("♜", "RAM Cleaner", "ram"),
            Triple("ᛒ", "Bluetooth Stereo", "bluetooth")
        )
        for (i in grid.indices step 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in i..minOf(i + 1, grid.lastIndex)) {
                val item = grid[j]
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                    setPadding(dp(8), dp(16), dp(8), dp(16))
                    background = rounded(panel, dp(15), Color.rgb(58, 29, 88))
                    isClickable = true; setOnClickListener { renderPage(item.third) }
                }
                tile.addView(TextView(this).apply { text = item.first; textSize = 25f; gravity = Gravity.CENTER; setTextColor(purpleBright) })
                tile.addView(TextView(this).apply { text = item.second; textSize = 12f; gravity = Gravity.CENTER; setTextColor(white); setPadding(0, dp(5), 0, 0) })
                row.addView(tile, LinearLayout.LayoutParams(0, dp(91), 1f).apply {
                    if (j == i) rightMargin = dp(6) else leftMargin = dp(6)
                })
            }
            content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        actionCard("1-Tap Display Profile", "Selected: ${oneTapProfileLabel()}. Tap to choose the resolution used before CODM opens.") { showOneTapProfilePicker() }
        text("QUICK ACCESS", 11, muted, true, 14)
        button("⚡   OPTIMIZE & OPEN CODM") { runOneTapOptimizer() }
        actionCard("Huawei Performance Mode", "Open battery settings to enable the phone's built-in Performance mode manually") { openHuaweiPerformanceSettings() }
    }

    private fun renderDisplayPage() {
        pageHeading("🎮", "FPS & Display Settings")
        neonToggle("Stretch Resolution", "Remove black bars & widen FOV (system display profile)", false) {
            withDisplayService { showDisplayProfiles(it) }
        }
        actionCard("Stretch Multiplier", "Choose a stretch ratio and apply with Shizuku") { withDisplayService { showDisplayProfiles(it) } }
        actionCard("FPS Unlocker", "No universal FPS cap override is available to this app", "ⓘ") {
            AlertDialog.Builder(this).setTitle("FPS limits").setMessage("The maximum frame rate is controlled by CODM, Android and the device display. This app cannot safely unlock unsupported FPS modes.").setPositiveButton("OK", null).show()
        }
        actionCard("Touch Response Test", "Measure touch events delivered to Android") { showTouchTest() }
        actionCard("Display Profiles", "Manage and restore system display settings") { withDisplayService { showDisplayProfiles(it) } }
        actionCard("1-Tap CODM Profile", "Choose the resolution that will be applied automatically before CODM opens. Current: ${oneTapProfileLabel()}") { showOneTapProfilePicker() }
        actionCard("Huawei Performance Mode", "Open battery settings; EMUI does not expose a reliable app switch for this mode") { openHuaweiPerformanceSettings() }
        infoCard("Recommended: 1.47× stretch", "A starting point only. Results depend on CODM and EMUI scaling.", "ⓘ")
        button("↺   RESTORE ORIGINAL DISPLAY") { withDisplayService { restoreDisplay(it) } }
    }

    private fun renderAudioPage() {
        pageHeading("♫", "Audio Enhancements")
        infoCard(
            "LIVE AUDIO STATUS",
            "Footstep EQ: ${if (isFootstepEqEnabled()) "● ON" else "○ OFF"}\nVolume Boost: ${if (isVolumeBoostEnabled()) "● ON" else "○ OFF"}\nBoost level: +${String.format(Locale.US, "%.1f", volumeBoostMb / 1000.0)} dB",
            "♫"
        )
        neonToggle("Footstep EQ Studio", "Tap to switch ON/OFF", isFootstepEqEnabled()) {
            toggleFootstepEq()
            renderPage("audio")
        }
        actionCard("Adjust Footstep EQ", "Open presets and frequency sliders") { showFootstepEqPanel() }
        neonToggle("Volume Boost", "Tap to switch ON/OFF", isVolumeBoostEnabled()) {
            toggleVolumeBoost()
            renderPage("audio")
        }
        actionCard("Adjust Volume Level", "Set the boost from 0.0 to +6.0 dB") { showVolumeBoostPanel() }
        infoCard("Important", "ON means Android accepted the audio effect. It does not guarantee Huawei routes it into CODM; test in-game playback.", "ⓘ")
        actionCard("Bluetooth Stereo", "Keep game media in stereo while using Discord") { renderPage("bluetooth") }
        actionCard("CODM Audio Session Diagnostic", "Inspect Android audio tracks using Shizuku") {
            AlertDialog.Builder(this)
                .setTitle("Before running the test")
                .setMessage("1. Start CODM and enter a match or training range.\\n2. Leave CODM playing sound in the foreground.\\n3. Return to CODM Optimizer without force-stopping CODM, then tap this test.\\n\\nThis reads Android audio diagnostics only. It does not change game files or audio.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("RUN TEST") { _, _ ->
                    withDisplayService { service ->
                        val report = try { service.audioDiagnostics } catch (e: Exception) { "Diagnostic failed: ${e.message}" }
                        val view = TextView(this).apply {
                            text = report
                            textSize = 11f
                            setTextColor(white)
                            setPadding(dp(14), dp(12), dp(14), dp(12))
                            typeface = android.graphics.Typeface.MONOSPACE
                        }
                        val scroll = ScrollView(this).apply { addView(view) }
                        AlertDialog.Builder(this).setTitle("AudioFlinger report").setView(scroll)
                            .setPositiveButton("CLOSE", null).show()
                    }
                }.show()
        }
        actionCard("Audio limitations", "Some Huawei audio routes may ignore app effects", "ⓘ") {
            AlertDialog.Builder(this).setTitle("Audio compatibility").setMessage("Android and EMUI decide which audio effects are active. Discord may switch Bluetooth earbuds to mono call audio.").setPositiveButton("OK", null).show()
        }
    }

    private fun renderRamPage() {
        pageHeading("♜", "RAM Cleaner")
        val memory = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        memory.getMemoryInfo(mi)
        val percent = if (mi.totalMem > 0) (100 - mi.availMem * 100 / mi.totalMem).toInt() else 0
        val ring = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(20), dp(24), dp(20), dp(24))
            background = rounded(Color.rgb(15, 8, 27), dp(100), purple)
        }
        ring.addView(TextView(this).apply { text = "▣"; textSize = 42f; gravity = Gravity.CENTER; setTextColor(purpleBright) })
        ring.addView(TextView(this).apply { text = "$percent%"; textSize = 32f; setTypeface(null, 1); gravity = Gravity.CENTER; setTextColor(white) })
        ring.addView(TextView(this).apply { text = "RAM Used"; textSize = 12f; gravity = Gravity.CENTER; setTextColor(muted) })
        content.addView(ring, LinearLayout.LayoutParams(dp(190), dp(190)).apply { gravity = Gravity.CENTER; bottomMargin = dp(17) })
        TextView(this).apply {
            text = "Free Up Memory & Stop\nBackground Apps"; textSize = 14f; gravity = Gravity.CENTER; setTextColor(white)
            setPadding(0, 0, 0, dp(14))
        }.also { content.addView(it) }
        button("♟   CLEAN ALL & BLOCK BACKGROUND APPS") { confirmAggressiveRamClean() }
        actionCard("Whitelist", "Manage important apps to keep safe") { showRamWhitelist() }
        actionCard("Restore Access", "Undo restrictions applied by the cleaner") { restoreBackgroundApps() }
        infoCard("Keeps CODM Optimizer and essential apps safe", "The optimizer, CODM, Shizuku and Huawei power services are protected. Cleaning can interrupt notifications and sync.", "ⓘ")
    }

    private fun renderBluetoothPage() {
        pageHeading("ᛒ", "Bluetooth Stereo")
        infoCard("♫     )))      ᛒ      (((     ♫", "Keep game audio in stereo while using Discord", "ᛒ")
        infoCard("Status", "Bluetooth status is controlled by Android. Use the quick setup below.", "●")
        button("♬   OPTIMIZE AUDIO") { activateBluetoothStereoMode() }
        infoCard("Quick Setup", "1. Connect your Bluetooth headset\n2. Turn off “Phone calls” in Bluetooth settings\n3. Leave “Media audio” on\n4. Select the phone microphone in Discord")
        button("OPEN BLUETOOTH SETTINGS") { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
    }

    private fun checkForUpdates() {
        Toast.makeText(this, "Checking for updates…", Toast.LENGTH_SHORT).show()
        worker.execute {
            try {
                val api = URL("https://api.github.com/repos/moeneersassman-png/CODM-Texture-Optimizer/releases/latest")
                val connection = (api.openConnection() as HttpURLConnection).apply { connectTimeout = 15000; readTimeout = 20000; setRequestProperty("Accept", "application/vnd.github+json"); setRequestProperty("User-Agent", "CODM-Optimizer-Android") }
                val releaseText = connection.inputStream.bufferedReader().use { it.readText() }; connection.disconnect()
                val release = JSONObject(releaseText)
                val latestVersion = release.optString("tag_name").removePrefix("v")
                val currentVersion = packageManager.getPackageInfo(packageName, 0).versionName ?: "0"
                fun parts(value: String) = value.split(".", "-", "+").map { it.toIntOrNull() ?: 0 }
                fun newer(remote: String, current: String): Boolean { val a = parts(remote); val b = parts(current); for (i in 0 until maxOf(a.size, b.size)) { val av = a.getOrElse(i) { 0 }; val bv = b.getOrElse(i) { 0 }; if (av != bv) return av > bv }; return false }
                if (!newer(latestVersion, currentVersion)) { runOnUiThread { if (!isFinishing) Toast.makeText(this, "You are using the latest version ($currentVersion).", Toast.LENGTH_LONG).show() }; return@execute }
                val assets = release.optJSONArray("assets") ?: throw IllegalStateException("Release has no APK asset.")
                var assetUrl: String? = null
                for (i in 0 until assets.length()) { val asset = assets.getJSONObject(i); if (asset.optString("name") == "CODM-Optimizer.apk") assetUrl = asset.optString("browser_download_url") }
                val url = assetUrl ?: throw IllegalStateException("Latest release does not contain CODM-Optimizer.apk.")
                val dir = File(cacheDir, "updates").apply { mkdirs() }; val apk = File(dir, "CODM-Optimizer.apk")
                val download = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 20000; readTimeout = 60000; setRequestProperty("User-Agent", "CODM-Optimizer-Android") }
                download.inputStream.use { input -> apk.outputStream().use { output -> input.copyTo(output) } }; download.disconnect()
                val archive = packageManager.getPackageArchiveInfo(apk.absolutePath, 0) ?: throw IllegalStateException("Downloaded APK is invalid.")
                if (archive.packageName != packageName) throw IllegalStateException("Downloaded APK is not CODM Optimizer.")
                runOnUiThread { if (!isFinishing) AlertDialog.Builder(this).setTitle("Update available").setMessage("CODM Optimizer $latestVersion is available. Installed: $currentVersion. Android will ask you to confirm installation.").setPositiveButton("INSTALL UPDATE") { _, _ -> installDownloadedUpdate(apk) }.setNegativeButton("LATER", null).show() }
            } catch (error: Exception) { runOnUiThread { if (!isFinishing) AlertDialog.Builder(this).setTitle("Update check failed").setMessage(error.message ?: "Check your internet connection and try again.").setPositiveButton("OK", null).show() } }
        }
    }

    private fun installDownloadedUpdate(apk: File) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) { Toast.makeText(this, "Allow CODM Optimizer to install updates, then tap Check for Updates again.", Toast.LENGTH_LONG).show(); startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))); return }
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", apk)
            val intent = Intent(Intent.ACTION_VIEW).apply { setDataAndType(uri, "application/vnd.android.package-archive"); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK) }
            startActivity(intent)
        } catch (error: Exception) { Toast.makeText(this, "Could not start installer: ${error.message}", Toast.LENGTH_LONG).show() }
    }

    private fun renderSettingsPage() {
        pageHeading("⚙", "Settings")
        actionCard("App Whitelist", "Choose apps to keep safe") { showRamWhitelist() }
        actionCard("Huawei Power Protection", "Keep essential services protected") {
            AlertDialog.Builder(this).setTitle("Huawei protection").setMessage("Huawei PowerGenie, System Manager and HWAPS are excluded from background cleanup. Keep battery and power-management services enabled.").setPositiveButton("OK", null).show()
        }
        actionCard("General Settings", "Customize your experience") {
            AlertDialog.Builder(this).setTitle("General Settings").setMessage("Dark mode and purple accents are enabled. No background FPS unlock or unsupported touch-sampling override is applied.").setPositiveButton("OK", null).show()
        }
        actionCard("About CODM Optimizer", "Version 1.13") { renderPage("about") }
        button("↻   CHECK FOR UPDATES") { checkForUpdates() }
    }

    private fun renderAboutPage() {
        pageHeading("ⓘ", "About")
        val logo = TextView(this).apply {
            text = "♛\nC"; textSize = 46f; gravity = Gravity.CENTER; setTextColor(purpleBright)
            background = rounded(Color.rgb(24, 7, 42), dp(22), purple); setPadding(dp(25), dp(20), dp(25), dp(20))
        }
        content.addView(logo, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER; bottomMargin = dp(12) })
        TextView(this).apply { text = "CODM Optimizer"; textSize = 22f; setTypeface(null, 1); gravity = Gravity.CENTER; setTextColor(white) }.also { content.addView(it) }
        TextView(this).apply { text = "v1.14\n\nPlay Better. Perform Higher."; textSize = 14f; gravity = Gravity.CENTER; setTextColor(purpleBright); setPadding(0, dp(8), 0, dp(20)) }.also { content.addView(it) }
        listOf("Stretch Resolution", "Touch Response Test", "Footstep EQ", "Volume Boost", "RAM Cleaner", "Bluetooth Stereo").forEach {
            TextView(this).apply { text = "✓   $it"; textSize = 14f; setTextColor(Color.rgb(91, 225, 104)); setPadding(dp(20), dp(6), 0, dp(6)) }.also { v -> content.addView(v) }
        }
        TextView(this).apply { text = "\nMade for CODM Players  ♥"; textSize = 12f; gravity = Gravity.CENTER; setTextColor(muted) }.also { content.addView(it) }
    }

    private fun renderToolsPage() {
        pageHeading("⚒", "Tools")
        actionCard("Network Analyzer", "Five connection tests to Cloudflare") { runNetworkTest() }
        actionCard("Thermal Protection", "Read battery temperature and Android thermal status") { checkThermalStatus() }
        actionCard("CPU Benchmark", "Repeatable CPU calculation test; not an FPS measurement") { runBenchmark() }
        actionCard("Device Status", "Refresh available RAM, battery and storage") { refreshStats(); Toast.makeText(this, "Device status refreshed", Toast.LENGTH_SHORT).show() }
        actionCard("Launch CODM", "Open Call of Duty: Mobile") { launchCodm() }
        actionCard("CODM App Settings", "Open Android app settings") { openCodmSettings() }
        actionCard("Android Display Settings", "Open system display settings") { startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
    }

    private fun rounded(color: Int, radius: Int, stroke: Int = Color.rgb(54, 27, 79)): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
            setStroke(dp(1), stroke)
        }

    private fun roundedGradient(top: Int, bottom: Int, radius: Int, stroke: Int): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            intArrayOf(top, bottom)
        ).apply {
            cornerRadius = radius.toFloat()
            setStroke(dp(1), stroke)
        }

    private fun featureCard(title: String, description: String) {
        val box = card()
        box.addView(TextView(this).apply {
            text = title
            setTextColor(white)
            textSize = 15f
            setTypeface(null, 1)
        })
        box.addView(TextView(this).apply {
            text = description
            setTextColor(muted)
            textSize = 12f
            setPadding(0, dp(5), 0, 0)
        })
        content.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(15), dp(14), dp(15), dp(14))
        background = rounded(panel, dp(16))
    }

    private fun statCard(parent: LinearLayout, label: String, initial: String): TextView {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(8), dp(12))
            background = rounded(panel, dp(15))
        }
        val labelView = TextView(this).apply {
            text = label
            setTextColor(muted)
            textSize = 9f
            letterSpacing = .06f
        }
        val value = TextView(this).apply {
            text = initial
            setTextColor(purpleBright)
            textSize = 21f
            setTypeface(null, 1)
            setPadding(0, dp(7), 0, 0)
        }
        box.addView(labelView)
        box.addView(value)
        val lp = LinearLayout.LayoutParams(0, dp(82), 1f)
        lp.rightMargin = dp(6)
        parent.addView(box, lp)
        return value
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean, top: Int) {
        content.addView(TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(null, 1)
            letterSpacing = if (size <= 12) .09f else 0f
            setPadding(dp(2), dp(top), 0, dp(8))
        })
    }

    private fun button(label: String, action: () -> Unit): TextView {
        val view = TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(white)
            setTypeface(null, 1)
            gravity = Gravity.CENTER
            letterSpacing = .025f
            setPadding(dp(14), dp(16), dp(14), dp(16))
            background = roundedGradient(Color.rgb(65, 12, 112), Color.rgb(24, 8, 39), dp(15), purple)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.bottomMargin = dp(8)
        content.addView(view, lp)
        return view
    }

    private fun toggleGamingMode() {
        if (gamingModeOn) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            try {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.isNotificationPolicyAccessGranted) nm.setInterruptionFilter(previousInterruptionFilter)
            } catch (_: Exception) { }
            gamingModeOn = false
            Toast.makeText(this, "Gaming Mode turned off.", Toast.LENGTH_SHORT).show()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        gamingModeOn = true
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 23 && !nm.isNotificationPolicyAccessGranted) {
            AlertDialog.Builder(this)
                .setTitle("Optional: reduce interruptions")
                .setMessage("Gaming Mode is on and the screen will stay awake. To enable Priority interruption filtering, grant Do Not Disturb access in the next screen. You can skip this.")
                .setPositiveButton("OPEN ACCESS SETTINGS") { _, _ ->
                    try { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
                    catch (_: Exception) { Toast.makeText(this, "Could not open Do Not Disturb settings.", Toast.LENGTH_SHORT).show() }
                }
                .setNegativeButton("SKIP", null)
                .show()
        } else {
            try {
                previousInterruptionFilter = nm.currentInterruptionFilter
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            } catch (_: Exception) { }
        }
        Toast.makeText(this, "Gaming Mode on: screen will stay awake.", Toast.LENGTH_SHORT).show()
    }

    private fun runNetworkTest() {
        Toast.makeText(this, "Testing network…", Toast.LENGTH_SHORT).show()
        worker.execute {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork
            val caps = if (network != null) cm.getNetworkCapabilities(network) else null
            val connection = when {
                caps == null -> "No active network"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Other connection"
            }
            val times = mutableListOf<Long>()
            var failures = 0
            repeat(5) {
                val socket = Socket()
                try {
                    val start = System.nanoTime()
                    socket.connect(InetSocketAddress("1.1.1.1", 443), 2500)
                    times.add((System.nanoTime() - start) / 1_000_000)
                } catch (_: Exception) {
                    failures++
                } finally {
                    try { socket.close() } catch (_: Exception) { }
                }
            }
            val result = if (times.isEmpty()) "All 5 connection attempts failed or timed out."
            else {
                val avg = times.average()
                val min = times.minOrNull() ?: 0L
                val max = times.maxOrNull() ?: 0L
                String.format(Locale.US, "Connection: %s\nSuccessful tests: %d/5\nFailed tests: %d/5\nAverage TCP connect time: %.0f ms\nFastest: %d ms\nSlowest: %d ms", connection, times.size, failures, avg, min, max)
            }
            runOnUiThread {
                if (!isFinishing) AlertDialog.Builder(this)
                    .setTitle("Network test results")
                    .setMessage(result + "\n\nThis tests connection setup to 1.1.1.1:443, not latency to the CODM game server.")
                    .setPositiveButton("OK", null).show()
            }
        }
    }

    private fun updateCpuTemperature() {
        try {
            val thermalDir = File("/sys/class/thermal")
            val zones = thermalDir.listFiles { file -> file.isDirectory && file.name.startsWith("thermal_zone") }
            val readings = zones.orEmpty().mapNotNull { zone ->
                try {
                    val type = File(zone, "type").readText().trim().lowercase(Locale.US)
                    // Only accept processor-related zones; do not mislabel battery, skin or GPU sensors as CPU.
                    if (!(type.contains("cpu") || type.contains("soc") || type.contains("tsens") || type == "ap" || type.contains("application processor"))) return@mapNotNull null
                    val raw = File(zone, "temp").readText().trim().toDoubleOrNull() ?: return@mapNotNull null
                    val celsius = if (kotlin.math.abs(raw) >= 1000.0) raw / 1000.0 else raw
                    if (celsius in -20.0..150.0) celsius else null
                } catch (_: Exception) { null }
            }
            if (::cpuValue.isInitialized) cpuValue.text = if (readings.isEmpty()) "Unavailable" else String.format(Locale.US, "%.1f°C", readings.maxOrNull() ?: return)
        } catch (_: Exception) {
            if (::cpuValue.isInitialized) cpuValue.text = "Unavailable"
        }
    }

    private fun checkThermalStatus() {
        val battery = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val tenths = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val batteryText = if (tenths >= 0) String.format(Locale.US, "%.1f°C", tenths / 10.0) else "Unavailable"
        val thermalText = if (Build.VERSION.SDK_INT >= 29) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            when (pm.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "Normal"
                PowerManager.THERMAL_STATUS_LIGHT -> "Light"
                PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
                PowerManager.THERMAL_STATUS_SEVERE -> "Severe"
                PowerManager.THERMAL_STATUS_CRITICAL -> "Critical"
                PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency"
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown level"
                else -> "Unknown"
            }
        } else "Not exposed by this Android version"
        val warning = when {
            Build.VERSION.SDK_INT >= 29 && (getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE -> "\n\nWARNING: Android reports severe thermal stress. Stop playing and let the phone cool."
            tenths >= 450 -> "\n\nWARNING: Battery temperature is high. Stop playing and let the phone cool."
            tenths >= 400 -> "\n\nCaution: Battery is warm. Consider taking a break."
            else -> "\n\nNo high-temperature warning from the available readings."
        }
        AlertDialog.Builder(this)
            .setTitle("Thermal protection")
            .setMessage("Battery temperature: $batteryText\nAndroid thermal status: $thermalText$warning\n\nBattery temperature is not the same as CPU temperature.")
            .setPositiveButton("OK", null).show()
    }

    private fun runBenchmark() {
        Toast.makeText(this, "CPU benchmark running…", Toast.LENGTH_SHORT).show()
        worker.execute {
            val start = System.nanoTime()
            val duration = 2_000_000_000L
            var candidate = 2
            var primes = 0
            while (System.nanoTime() - start < duration) {
                var isPrime = true
                var divisor = 2
                while (divisor * divisor <= candidate) {
                    if (candidate % divisor == 0) { isPrime = false; break }
                    divisor++
                }
                if (isPrime) primes++
                candidate++
            }
            val elapsed = (System.nanoTime() - start) / 1_000_000.0
            runOnUiThread {
                if (!isFinishing) AlertDialog.Builder(this)
                    .setTitle("CPU benchmark complete")
                    .setMessage(String.format(Locale.US, "Primes checked: %d\nNumbers tested: %d\nTest duration: %.0f ms\n\nCompare results on the same phone under similar temperature and battery conditions. This is not an FPS measurement.", primes, candidate - 2, elapsed))
                    .setPositiveButton("OK", null).show()
            }
        }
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
        updateCpuTemperature()
        try {
            val stat = StatFs(android.os.Environment.getDataDirectory().path)
            storageValue.text = String.format(Locale.US, "INTERNAL STORAGE FREE   %.1f GB", stat.availableBytes / 1073741824.0)
        } catch (_: Exception) { storageValue.text = "INTERNAL STORAGE FREE   N/A" }
    }

    private val ramCleanerPrefs get() = getSharedPreferences("ram_cleaner", MODE_PRIVATE)

    // These packages are never targeted, even if Huawei reports one as a user app.
    private fun protectedPackages(): Set<String> = setOf(
        packageName, "com.nova.codmoptimizer", "com.nova.codmoptimizer",
        "com.activision.callofduty.shooter", "com.garena.game.codm", "com.vng.codmvn",
        "moe.shizuku.privileged.api",
        "com.huawei.powergenie", "com.huawei.systemmanager", "com.huawei.android.hwaps"
    )

    private fun getThirdPartyLaunchablePackages(): List<String> {
        val whitelist = ramCleanerPrefs.getStringSet("whitelist_packages", emptySet()).orEmpty()
        return packageManager.getInstalledApplications(0).filter { app ->
            val system = (app.flags and (android.content.pm.ApplicationInfo.FLAG_SYSTEM or
                android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            !system && app.packageName != packageName &&
                app.packageName != "com.nova.codmoptimizer" &&
                app.packageName != "com.nova.codmoptimizer" &&
                app.packageName !in protectedPackages() &&
                app.packageName !in whitelist &&
                packageManager.getLaunchIntentForPackage(app.packageName) != null
        }.map { it.packageName }.distinct().sorted()
    }

    private fun showRamWhitelist() {
        val apps = try {
            packageManager.getInstalledApplications(0)
                .filter { it.packageName !in protectedPackages() &&
                    packageManager.getLaunchIntentForPackage(it.packageName) != null }
                .sortedBy { packageManager.getApplicationLabel(it).toString().lowercase(Locale.US) }
        } catch (e: Exception) {
            Toast.makeText(this, "Could not load installed apps: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }
        if (apps.isEmpty()) {
            Toast.makeText(this, "No launchable apps found.", Toast.LENGTH_SHORT).show()
            return
        }
        val saved = ramCleanerPrefs.getStringSet("whitelist_packages", emptySet()).orEmpty()
        val selected = BooleanArray(apps.size) { apps[it].packageName in saved }
        val labels = apps.map { app ->
            "${packageManager.getApplicationLabel(app)}\n${app.packageName}"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("RAM cleaner whitelist")
            .setMultiChoiceItems(labels, selected) { _, which, checked -> selected[which] = checked }
            .setPositiveButton("SAVE") { _, _ ->
                val newWhitelist = apps.indices.filter { selected[it] }.map { apps[it].packageName }.toSet()
                val newlyProtected = newWhitelist - saved
                val previouslyRestricted = ramCleanerPrefs
                    .getStringSet("restricted_packages", emptySet()).orEmpty()
                val restoreNow = newlyProtected.intersect(previouslyRestricted)
                ramCleanerPrefs.edit().putStringSet("whitelist_packages", newWhitelist).apply()
                if (restoreNow.isEmpty()) {
                    Toast.makeText(this, "Whitelist saved: ${newWhitelist.size} apps protected.", Toast.LENGTH_LONG).show()
                } else {
                    withDisplayService { service ->
                        val result = try { service.manageBackgroundApps(restoreNow.toTypedArray(), false) }
                            catch (e: Exception) { "ERROR: ${e.message}" }
                        if (!result.startsWith("ERROR")) {
                            ramCleanerPrefs.edit().putStringSet(
                                "restricted_packages", previouslyRestricted - restoreNow
                            ).apply()
                        }
                        AlertDialog.Builder(this).setTitle("Whitelist saved")
                            .setMessage("Protected apps: ${newWhitelist.size}\n\n$result\n\nNewly whitelisted apps are excluded from future cleanups.")
                            .setPositiveButton("OK", null).show()
                    }
                }
            }
            .setNegativeButton("CANCEL", null)
            .setNeutralButton("CLEAR ALL", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                        for (i in selected.indices) {
                            selected[i] = false
                            dialog.listView.setItemChecked(i, false)
                        }
                    }
                }
            }.show()
    }

    private fun confirmAggressiveRamClean() {
        val packages = try { getThirdPartyLaunchablePackages() } catch (e: Exception) {
            Toast.makeText(this, "Could not scan apps: ${e.message}", Toast.LENGTH_LONG).show(); return
        }
        if (packages.isEmpty()) {
            Toast.makeText(this, "No eligible third-party apps found.", Toast.LENGTH_SHORT).show(); return
        }
        AlertDialog.Builder(this).setTitle("Aggressive RAM cleanup")
            .setMessage("This will target ${packages.size} launchable third-party apps. CODM, CODM Optimizer, Shizuku and Android system apps are excluded.\n\nApps will be force-stopped and background execution restricted where Android supports it. Notifications, alarms, syncing and downloads may stop. Android may still restart some apps.\n\nContinue?")
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("CLEAN ALL") { _, _ ->
                withDisplayService { service ->
                    val before = readAvailableRam()
                    val result = try { service.manageBackgroundApps(packages.toTypedArray(), true) }
                        catch (e: Exception) { "ERROR: ${e.message}" }
                    if (!result.startsWith("ERROR"))
                        ramCleanerPrefs.edit().putStringSet("restricted_packages", packages.toSet()).apply()
                    android.os.Handler(mainLooper).postDelayed({
                        refreshStats()
                        val change = (readAvailableRam() - before) / 1048576.0
                        AlertDialog.Builder(this).setTitle("RAM cleanup result")
                            .setMessage("$result\n\nAvailable RAM change: ${String.format(Locale.US, "%+.0f MB", change)}\n\nThis does not guarantee higher FPS. Android may restart apps when needed.")
                            .setPositiveButton("OK", null).show()
                    }, 900)
                }
            }.show()
    }

    private fun restoreBackgroundApps() {
        val saved = ramCleanerPrefs.getStringSet("restricted_packages", emptySet()).orEmpty().toList()
        if (saved.isEmpty()) {
            Toast.makeText(this, "No apps restricted by this cleaner are saved.", Toast.LENGTH_SHORT).show(); return
        }
        AlertDialog.Builder(this).setTitle("Restore background access?")
            .setMessage("Allow background execution again for ${saved.size} apps previously restricted by this cleaner?")
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("RESTORE") { _, _ ->
                withDisplayService { service ->
                    val result = try { service.manageBackgroundApps(saved.toTypedArray(), false) }
                        catch (e: Exception) { "ERROR: ${e.message}" }
                    if (!result.startsWith("ERROR")) ramCleanerPrefs.edit().remove("restricted_packages").apply()
                    AlertDialog.Builder(this).setTitle("Background access")
                        .setMessage(result + "\n\nSome manufacturer battery policies may need to be restored separately in system settings.")
                        .setPositiveButton("OK", null).show()
                }
            }.show()
    }

    private fun readAvailableRam(): Long {
        val manager = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return info.availMem
    }

    private fun oneTapProfileLabel(): String {
        return when (displayPrefs.getString("one_tap_profile", "none")) {
            "90" -> "90% resolution"
            "80" -> "80% resolution"
            "70" -> "70% resolution"
            "18" -> "18:9 stretch"
            "20" -> "20:9 stretch"
            "custom" -> "Saved custom resolution"
            "original" -> "Restore original display"
            else -> "Keep current display"
        }
    }

    private fun showOneTapProfilePicker() {
        val values = arrayOf("none", "90", "80", "70", "18", "20", "custom", "original")
        val labels = arrayOf(
            "Keep current display (no change)",
            "90% resolution",
            "80% resolution",
            "70% resolution",
            "18:9 stretch profile",
            "20:9 stretch profile",
            "Saved custom width × height",
            "Restore original display size"
        )
        val selected = values.indexOf(displayPrefs.getString("one_tap_profile", "none")).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("1-Tap CODM display profile")
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                displayPrefs.edit().putString("one_tap_profile", values[which]).apply()
                dialog.dismiss()
                Toast.makeText(this, "1-Tap profile: ${labels[which]}", Toast.LENGTH_SHORT).show()
                if (currentPage == "display") renderPage("display")
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun openHuaweiPerformanceSettings() {
        try {
            startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
        } catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            catch (e: Exception) {
                Toast.makeText(this, "Could not open battery settings: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
        Toast.makeText(this, "If EMUI shows Performance mode, enable it there. Android does not let this app toggle Huawei's proprietary mode directly.", Toast.LENGTH_LONG).show()
    }

    private fun applyOneTapDisplayProfile(service: IDisplayService): String {
        val profile = displayPrefs.getString("one_tap_profile", "none") ?: "none"
        if (profile == "none") return "Display unchanged"
        val status = service.size
        if (profile == "original") {
            val original = displayPrefs.getString("original", null)
                ?: return "No saved original display size; display unchanged"
            val parts = original.split("x")
            val restored = if (original == "reset") service.resetSize()
                else if (parts.size == 2) service.setSize(parts[0].toInt(), parts[1].toInt())
                else "ERROR: invalid saved display size"
            if (!restored.startsWith("ERROR")) displayPrefs.edit().remove("original").apply()
            return if (restored.startsWith("ERROR")) restored else "Original display restored"
        }

        val match = Regex("Physical size:\\s*(\\d+)x(\\d+)").find(status)
            ?: return "ERROR: cannot read physical display size: $status"
        val physicalWidth = match.groupValues[1].toInt()
        val physicalHeight = match.groupValues[2].toInt()
        val target = when (profile) {
            "90", "80", "70" -> {
                val factor = when (profile) { "90" -> .9; "80" -> .8; else -> .7 }
                Pair((physicalWidth * factor).toInt() / 2 * 2, (physicalHeight * factor).toInt() / 2 * 2)
            }
            "18", "20" -> {
                val scaledHeight = (physicalHeight * .8).toInt() / 2 * 2
                val denominator = if (profile == "18") 18 else 20
                Pair((scaledHeight * 9 / denominator).toInt() / 2 * 2, scaledHeight)
            }
            "custom" -> {
                val width = displayPrefs.getInt("custom_width", 0)
                val height = displayPrefs.getInt("custom_height", 0)
                if (width !in 480..4096 || height !in 480..4096) return "ERROR: save a valid custom display profile first"
                Pair(width, height)
            }
            else -> return "ERROR: unknown display profile"
        }

        if (!displayPrefs.contains("original")) {
            val override = Regex("Override size:\\s*(\\d+x\\d+)").find(status)?.groupValues?.get(1) ?: "reset"
            displayPrefs.edit().putString("original", override).commit()
        }
        val result = service.setSize(target.first, target.second)
        return if (result.startsWith("ERROR")) result else "Display changed to ${target.first}×${target.second}"
    }

    private fun runOneTapOptimizer() {
        val gamePackages = listOf("com.activision.callofduty.shooter", "com.garena.game.codm", "com.vng.codmvn")
        val launchIntent = gamePackages.firstNotNullOfOrNull { pkg ->
            try { packageManager.getLaunchIntentForPackage(pkg) } catch (_: Exception) { null }
        }
        if (launchIntent == null) {
            Toast.makeText(this, "CODM not found. Install the game first.", Toast.LENGTH_LONG).show()
            return
        }
        if (!rikka.shizuku.Shizuku.pingBinder()) {
            Toast.makeText(this, "Start Shizuku first, then tap Optimize & Open CODM again.", Toast.LENGTH_LONG).show()
            return
        }
        if (rikka.shizuku.Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            authorizeShizuku()
            Toast.makeText(this, "Grant Shizuku permission, then tap Optimize & Open CODM again.", Toast.LENGTH_LONG).show()
            return
        }

        withDisplayService { service ->
            val progress = AlertDialog.Builder(this)
                .setTitle("Preparing CODM")
                .setMessage("Applying your selected display profile and cleaning eligible background apps…")
                .setCancelable(false)
                .create()
            progress.show()
            worker.execute {
                var displayResult = "Display unchanged"
                var ramResult = "RAM cleanup skipped"
                try {
                    displayResult = applyOneTapDisplayProfile(service)
                } catch (e: Exception) {
                    displayResult = "Display step failed: ${e.message}"
                }
                try {
                    val packages = getThirdPartyLaunchablePackages()
                    if (packages.isNotEmpty()) {
                        ramResult = service.manageBackgroundApps(packages.toTypedArray(), true)
                        if (!ramResult.startsWith("ERROR")) {
                            val previous = ramCleanerPrefs.getStringSet("restricted_packages", emptySet()).orEmpty()
                            ramCleanerPrefs.edit().putStringSet("restricted_packages", previous + packages.toSet()).apply()
                        }
                    } else {
                        ramResult = "No eligible apps to clean (whitelist/protected apps were skipped)"
                    }
                } catch (e: Exception) {
                    ramResult = "RAM cleanup failed: ${e.message}"
                }
                val finalDisplay = displayResult
                val finalRam = ramResult
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    progress.dismiss()
                    refreshStats()
                    val warnings = listOf(finalDisplay, finalRam).filter { it.startsWith("ERROR") || it.contains("failed", true) }
                    Toast.makeText(
                        this,
                        if (warnings.isEmpty()) "CODM optimized. Launching game…" else "Launching CODM with warnings. Check optimization results.",
                        Toast.LENGTH_LONG
                    ).show()
                    try {
                        startActivity(launchIntent)
                    } catch (e: Exception) {
                        AlertDialog.Builder(this).setTitle("CODM launch failed")
                            .setMessage("Display: $finalDisplay\n\nRAM: $finalRam\n\n${e.message}")
                            .setPositiveButton("OK", null).show()
                        return@runOnUiThread
                    }
                }
            }
        }
    }

    private fun launchCodm() {
        val packages = listOf("com.activision.callofduty.shooter", "com.garena.game.codm", "com.vng.codmvn")
        val found = packages.firstNotNullOfOrNull { pkg ->
            try { packageManager.getLaunchIntentForPackage(pkg) } catch (_: Exception) { null }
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