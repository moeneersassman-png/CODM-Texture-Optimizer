package com.novaaudioboost

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {
    private var audio: AudioEffectsService? = null
    private var bound = false
    private lateinit var root: LinearLayout
    private lateinit var eqSwitch: Switch
    private lateinit var boostSwitch: Switch
    private lateinit var gainLabel: TextView
    private lateinit var status: TextView
    private lateinit var gainSlider: SeekBar
    private var updating = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            audio = (service as AudioEffectsService.LocalBinder).service()
            refreshUi()
        }
        override fun onServiceDisconnected(name: ComponentName?) { audio = null }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(12, 10, 20)
        window.navigationBarColor = Color.rgb(12, 10, 20)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 90)
        }
        buildUi()
        val intent = Intent(this, AudioEffectsService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        bound = bindService(intent, connection, Context.BIND_AUTO_CREATE)
    }

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(26), dp(20), dp(24))
            setBackgroundColor(Color.rgb(12, 10, 20))
        }
        val scroll = android.widget.ScrollView(this).apply { addView(root) }
        setContentView(scroll)

        text("NOVA", 13, Color.rgb(190, 130, 255), true)
        text("Audio Boost", 30, Color.WHITE, true)
        text("Clearer footsteps. Stronger audio. Simple controls.", 14, Color.LTGRAY, false).apply { setPadding(0, dp(4), 0, dp(22)) }

        val eqCard = card()
        textInto(eqCard, "FOOTSTEPS EQ", 13, Color.rgb(195, 150, 255), true)
        textInto(eqCard, "Emphasises detail in the upper-mid frequencies while reducing some low-end rumble.", 13, Color.LTGRAY, false)
        eqSwitch = Switch(this).apply {
            text = "Enable Footsteps EQ"
            setTextColor(Color.WHITE)
            textSize = 16f
            setOnCheckedChangeListener { _, checked ->
                if (!updating) {
                    val ok = audio?.setEqEnabled(checked) ?: false
                    if (!ok) refreshUi()
                    updateStatus()
                }
            }
        }
        eqCard.addView(eqSwitch, params(top = 12))

        val boostCard = card()
        textInto(boostCard, "VOLUME BOOST", 13, Color.rgb(195, 150, 255), true)
        textInto(boostCard, "Adds up to +6 dB of gain to supported audio output.", 13, Color.LTGRAY, false)
        boostSwitch = Switch(this).apply {
            text = "Enable Volume Boost"
            setTextColor(Color.WHITE)
            textSize = 16f
            setOnCheckedChangeListener { _, checked ->
                if (!updating) {
                    val ok = audio?.setBoostEnabled(checked) ?: false
                    if (!ok) refreshUi()
                    updateStatus()
                }
            }
        }
        boostCard.addView(boostSwitch, params(top = 12))
        gainLabel = textInto(boostCard, "Boost: +2.0 dB", 14, Color.WHITE, true)
        gainSlider = SeekBar(this).apply {
            max = 6
            progress = 2
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    gainLabel.text = "Boost: +${progress}.0 dB"
                    if (fromUser) audio?.setGain(progress)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        boostCard.addView(gainSlider, params(top = 4))

        val info = card()
        textInto(info, "LIVE STATUS", 13, Color.rgb(195, 150, 255), true)
        status = textInto(info, "Connecting to audio engine…", 14, Color.WHITE, false)
        textInto(info, "Keep the notification visible while effects are active. Allow background activity below to reduce Huawei battery restrictions.", 12, Color.LTGRAY, false).apply { setPadding(0, dp(10), 0, 0) }

        val protection = TextView(this).apply {
            text = "PROTECT AUDIO FROM HUAWEI GAME BOOST"
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            background = rounded(Color.rgb(47, 65, 105), 16)
            setPadding(dp(12), dp(15), dp(12), dp(15))
            setOnClickListener {
                try {
                    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                    if (Build.VERSION.SDK_INT >= 23 && !pm.isIgnoringBatteryOptimizations(packageName)) {
                        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:$packageName")))
                    } else {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:$packageName")))
                    }
                } catch (_: Exception) {
                    try {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:$packageName")))
                    } catch (_: Exception) {}
                }
            }
        }
        root.addView(protection, params(top = 14))

        val off = TextView(this).apply {
            text = "TURN EVERYTHING OFF"
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            background = rounded(Color.rgb(74, 35, 95), 16)
            setPadding(0, dp(15), 0, dp(15))
            setOnClickListener {
                audio?.setEqEnabled(false)
                audio?.setBoostEnabled(false)
                refreshUi()
            }
        }
        root.addView(off, params(top = 18))
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(17), dp(17), dp(17), dp(17))
            background = rounded(Color.rgb(27, 22, 39), 20)
        }
        root.addView(c, params(top = 14))
        return c
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean): TextView {
        val t = TextView(this).apply {
            text = value; textSize = size.toFloat(); setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
        root.addView(t, params())
        return t
    }

    private fun textInto(parent: LinearLayout, value: String, size: Int, color: Int, bold: Boolean): TextView {
        val t = TextView(this).apply {
            text = value; textSize = size.toFloat(); setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
        parent.addView(t, params(top = 6))
        return t
    }

    private fun params(top: Int = 0) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    private fun refreshUi() {
        val s = audio ?: return
        updating = true
        eqSwitch.isChecked = s.isEqOn()
        boostSwitch.isChecked = s.isBoostOn()
        gainSlider.progress = s.gainDb()
        gainLabel.text = "Boost: +${s.gainDb()}.0 dB"
        updating = false
        updateStatus()
    }

    private fun updateStatus() {
        val s = audio ?: return
        status.text = when {
            s.isEqOn() && s.isBoostOn() -> "● Both effects are active"
            s.isEqOn() -> "● Footsteps EQ is active"
            s.isBoostOn() -> "● Volume Boost is active"
            s.lastError != null -> "⚠ ${s.lastError}"
            else -> "○ Audio effects are off"
        }
    }

    override fun onResume() { super.onResume(); refreshUi() }
    override fun onDestroy() {
        if (bound) unbindService(connection)
        bound = false
        super.onDestroy()
    }
}
