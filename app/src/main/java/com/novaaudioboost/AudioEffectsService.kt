package com.novaaudioboost

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.content.pm.ServiceInfo

class AudioEffectsService : Service() {
    inner class LocalBinder : Binder() { fun service() = this@AudioEffectsService }
    private val binder = LocalBinder()
    private val prefs by lazy { getSharedPreferences("audio_settings", MODE_PRIVATE) }
    private var eq: Equalizer? = null
    private var loudness: LoudnessEnhancer? = null
    private var gainMb = 2000
    var lastError: String? = null
        private set

    override fun onCreate() {
        super.onCreate()
        createChannel()
        gainMb = prefs.getInt("gain_mb", 2000).coerceIn(0, 6000)
        try { eq = Equalizer(0, 0) } catch (e: Exception) { lastError = "EQ unavailable: ${e.message}" }
        try {
            loudness = LoudnessEnhancer(0)
            loudness?.setTargetGain(gainMb)
        } catch (e: Exception) { lastError = "Volume boost unavailable: ${e.message}" }
        if (prefs.getBoolean("eq_on", false)) setEqEnabled(true)
        if (prefs.getBoolean("boost_on", false)) setBoostEnabled(true)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_ALL) {
            setEqEnabled(false); setBoostEnabled(false)
        }
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        updateForegroundState()
        return START_STICKY
    }

    fun setEqEnabled(enabled: Boolean): Boolean {
        return try {
            val effect = eq ?: Equalizer(0, 0).also { eq = it }
            if (enabled && effect.numberOfBands > 0) {
                val range = effect.bandLevelRange
                for (i in 0 until effect.numberOfBands.toInt()) {
                    val hz = effect.getCenterFreq(i.toShort()) / 1000
                    val desired = when {
                        hz < 100 -> -500
                        hz < 300 -> -300
                        hz < 1000 -> 0
                        hz < 2000 -> 200
                        hz < 6000 -> 400
                        hz < 12000 -> 200
                        else -> 0
                    }
                    effect.setBandLevel(i.toShort(), desired.coerceIn(range[0].toInt(), range[1].toInt()).toShort())
                }
            }
            effect.enabled = enabled
            val actual = effect.enabled == enabled
            prefs.edit().putBoolean("eq_on", actual).apply()
            lastError = if (actual) null else "Android did not keep the EQ enabled."
            updateForegroundState()
            actual
        } catch (e: Exception) {
            lastError = "EQ failed: ${e.message}"
            prefs.edit().putBoolean("eq_on", false).apply()
            false
        }
    }

    fun setBoostEnabled(enabled: Boolean): Boolean {
        return try {
            val effect = loudness ?: LoudnessEnhancer(0).also { loudness = it }
            effect.setTargetGain(gainMb)
            effect.enabled = enabled
            val actual = effect.enabled == enabled
            prefs.edit().putBoolean("boost_on", actual).apply()
            lastError = if (actual) null else "Android did not keep Volume Boost enabled."
            updateForegroundState()
            actual
        } catch (e: Exception) {
            lastError = "Volume Boost failed: ${e.message}"
            prefs.edit().putBoolean("boost_on", false).apply()
            false
        }
    }

    fun setGain(db: Int) {
        gainMb = (db * 1000).coerceIn(0, 6000)
        prefs.edit().putInt("gain_mb", gainMb).apply()
        try { loudness?.setTargetGain(gainMb) } catch (e: Exception) { lastError = e.message }
    }

    fun isEqOn() = try { eq?.enabled == true } catch (_: Exception) { false }
    fun isBoostOn() = try { loudness?.enabled == true } catch (_: Exception) { false }
    fun gainDb() = gainMb / 1000

    private fun updateForegroundState() {
        if (isEqOn() || isBoostOn()) {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } else {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE)
            else @Suppress("DEPRECATION") stopForeground(true)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Audio effects", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Shows when Nova Audio Boost is keeping audio effects active."
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 2, Intent(this, AudioEffectsService::class.java).setAction(ACTION_STOP_ALL), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val status = when {
            isEqOn() && isBoostOn() -> "Footsteps EQ and Volume Boost active"
            isEqOn() -> "Footsteps EQ active"
            isBoostOn() -> "Volume Boost active"
            else -> "Audio effects ready"
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle("Nova Audio Boost").setContentText(status)
            .setContentIntent(open).setOngoing(isEqOn() || isBoostOn())
            .addAction(android.R.drawable.ic_media_pause, "Turn off", stop).build()
    }

    override fun onDestroy() {
        try { eq?.release() } catch (_: Exception) {}
        try { loudness?.release() } catch (_: Exception) {}
        eq = null; loudness = null
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "nova_audio_effects"
        const val NOTIFICATION_ID = 4102
        const val ACTION_STOP_ALL = "com.novaaudioboost.STOP_ALL"
    }
}
