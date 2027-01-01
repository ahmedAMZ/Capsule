package com.capsul.app

import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraManager
import android.os.BatteryManager
import android.content.ComponentName
import android.content.SharedPreferences
import android.graphics.Color
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.format.DateUtils
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import java.util.Locale
import kotlin.math.roundToInt

class CapsuleListener : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { refresh() }
    private var shownKey: String? = null
    private var dismissedKey: String? = null

    private val sessions by lazy { getSystemService(MediaSessionManager::class.java) }
    private val component by lazy { ComponentName(this, CapsuleListener::class.java) }
    private val prefs by lazy { getSharedPreferences("capsul", MODE_PRIVATE) }
    private val prefsChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        dismissedKey = null
        schedule()
    }
    private var torchId: String? = null
    private var pausedPackage: String? = null
    private var player: MediaController? = null
    private val camera by lazy { getSystemService(CameraManager::class.java) }
    private val torch = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (enabled) torchId = cameraId else if (torchId == cameraId) torchId = null
            schedule()
        }
    }

    // Buttons on the capsule card, plus charger plug events
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                "previous" -> player?.transportControls?.skipToPrevious()
                "next" -> player?.transportControls?.skipToNext()
                "toggle" -> player?.let {
                    if (it.playbackState?.state == PlaybackState.STATE_PLAYING) {
                        pausedPackage = it.packageName
                        it.transportControls.pause()
                    } else it.transportControls.play()
                }
                "torchOff" -> torchId?.let { runCatching { camera.setTorchMode(it, false) } }
                "timerStop" -> prefs.edit().putLong("timerEnd", 0).apply()
            }
            schedule()
        }
    }

    private val sessionsChanged =
        MediaSessionManager.OnActiveSessionsChangedListener { schedule() }

    override fun onListenerConnected() {
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName("Capsul").setSound(null, null).build()
        )
        sessions.addOnActiveSessionsChangedListener(sessionsChanged, component, handler)
        prefs.registerOnSharedPreferenceChangeListener(prefsChanged)
        val filter = IntentFilter(Intent.ACTION_POWER_CONNECTED)
        listOf(Intent.ACTION_POWER_DISCONNECTED, "previous", "next", "toggle", "torchOff", "timerStop")
            .forEach(filter::addAction)
        registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        camera.registerTorchCallback(torch, handler)
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder("alerts", NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName("انتهاء المؤقت").build()
        )
        schedule()
    }

    override fun onListenerDisconnected() {
        sessions.removeOnActiveSessionsChangedListener(sessionsChanged)
        prefs.unregisterOnSharedPreferenceChangeListener(prefsChanged)
        unregisterReceiver(receiver)
        camera.unregisterTorchCallback(torch)
        handler.removeCallbacks(tick)
        hide()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != packageName) schedule()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, map: RankingMap, reason: Int) {
        if (sbn.packageName != packageName) schedule()
        else if (reason == REASON_CANCEL) dismissedKey = shownKey
    }

    private fun schedule() {
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 200)
    }

    // Repeats every second only while something is active
    private fun refresh() {
        handler.removeCallbacks(tick)
        if (!prefs.getBoolean("enabled", true)) {
            hide()
            return
        }
        val excluded = prefs.getStringSet("excluded", emptySet()).orEmpty()
        val controllers = sessions.getActiveSessions(component)
            .filter { on("media") && it.packageName !in excluded }
        // Keep a player we paused, so it can be resumed from the capsule
        val player = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: controllers.firstOrNull {
                it.packageName == pausedPackage && it.playbackState?.state == PlaybackState.STATE_PAUSED
            }
        this.player = player
        val download = activeNotifications.orEmpty().firstOrNull {
            val extras = it.notification.extras
            on("downloads") && it.packageName !in excluded &&
                it.packageName != packageName &&
                it.notification.category != Notification.CATEGORY_TRANSPORT &&
                extras.getInt(Notification.EXTRA_PROGRESS_MAX) > 0 &&
                extras.getInt(Notification.EXTRA_PROGRESS) < extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        }
        var end = prefs.getLong("timerEnd", 0)
        if (end in 1..System.currentTimeMillis()) {
            alertTimerDone()
            prefs.edit().putLong("timerEnd", 0).apply()
            end = 0
        }
        val battery = getSystemService(BatteryManager::class.java)
        val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        when {
            end > 0 -> showTimer(end)
            player != null && prefs.getBoolean("mediaFirst", false) -> showMedia(player)
            download != null -> showDownload(download)
            player != null -> showMedia(player)
            torchId != null && on("torch") -> show("torch", base("الكشاف شغال")
                .setShortCriticalText("🔦")
                .addAction(0, "إطفاء", action("torchOff")))
            on("charging") && battery.isCharging && level < 100 -> showCharging(battery)
            else -> {
                hide()
                dismissedKey = null
                return
            }
        }
        handler.postDelayed(tick, 1000)
    }

    private fun showDownload(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras
        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        val percent = (extras.getInt(Notification.EXTRA_PROGRESS) * 100L / max).toInt().coerceIn(0, 100)
        val title = extras.getCharSequence(Notification.EXTRA_TITLE) ?: "تحميل"
        val line = if (on("bar")) line(percent) else "$percent%"
        show(sbn.key, base(title).setShortCriticalText(line)
            .setSmallIcon(statusIcon(sbn))
            .setContentText("$percent%")
            .setContentIntent(sbn.notification.contentIntent)
            .setStyle(NotificationCompat.ProgressStyle()
                .addProgressSegment(NotificationCompat.ProgressStyle.Segment(100))
                .setProgress(percent)))
    }

    private fun showMedia(player: MediaController) {
        val state = player.playbackState ?: return
        val passed = SystemClock.elapsedRealtime() - state.lastPositionUpdateTime
        val moved = if (state.state == PlaybackState.STATE_PLAYING) (passed * state.playbackSpeed).toLong() else 0L
        val position = (state.position + moved).coerceAtLeast(0)
        val duration = player.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val title = player.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "تشغيل"
        val color = if (on("color")) appColor(player.packageName) else Color.GRAY
        val time = DateUtils.formatElapsedTime(position / 1000)
        val builder = base(title)
            .setColor(color)
            .setContentIntent(player.sessionActivity)

        val mediaNotification = activeNotifications.orEmpty()
            .filter { it.packageName == player.packageName }
            .maxByOrNull { if (it.notification.category == Notification.CATEGORY_TRANSPORT) 1 else 0 }
        builder.setSmallIcon(statusIcon(mediaNotification))

        if (duration > 0) {
            val percent = (position * 100 / duration).toInt().coerceIn(0, 100)
            builder.setShortCriticalText(if (on("bar")) line(percent) else time)
                .setContentText("$time / ${DateUtils.formatElapsedTime(duration / 1000)}")
                .setStyle(NotificationCompat.ProgressStyle()
                    .addProgressSegment(NotificationCompat.ProgressStyle.Segment(100).setColor(color))
                    .setProgress(percent))
        } else {
            // Live streams have no length, so show the elapsed time
            builder.setShortCriticalText(time).setContentText(time)
        }
        if (on("controls")) {
            val playing = state.state == PlaybackState.STATE_PLAYING
            builder.addAction(0, "السابق", action("previous"))
                .addAction(0, if (playing) "إيقاف مؤقت" else "تشغيل", action("toggle"))
                .addAction(0, "التالي", action("next"))
        }
        show(player.packageName, builder)
    }

    // The app's own status bar icon; the launcher icon would tint into a solid blob
    private fun statusIcon(sbn: StatusBarNotification?): IconCompat {
        val bitmap = runCatching {
            if (on("icon")) sbn?.notification?.smallIcon?.loadDrawable(this)?.toBitmap(96, 96) else null
        }.getOrNull()
        return if (bitmap != null) IconCompat.createWithBitmap(bitmap)
        else IconCompat.createWithResource(this, R.drawable.ic_blank)
    }

    private fun action(name: String) = PendingIntent.getBroadcast(
        this, 0, Intent(name).setPackage(packageName), PendingIntent.FLAG_IMMUTABLE)

    private fun showCharging(battery: BatteryManager) {
        val status = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val volts = (status?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0) / 1000.0
        // Most phones report microamps, a few report milliamps
        val raw = kotlin.math.abs(battery.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW))
        val amps = if (raw < 20_000) raw / 1_000.0 else raw / 1_000_000.0
        val now = (volts * amps).roundToInt()
        // Limit negotiated with the charger; not every phone provides it
        val maxAmps = (status?.getIntExtra("max_charging_current", 0) ?: 0) / 1_000_000.0
        val maxVolts = (status?.getIntExtra("max_charging_voltage", 0) ?: 0) / 1_000_000.0
        val max = (maxAmps * maxVolts).roundToInt()

        val remaining = battery.computeChargeTimeRemaining()
        val time = if (remaining > 0) {
            val minutes = (remaining + 59_999) / 60_000
            if (minutes < 60) "${minutes}د" else "%d:%02d".format(Locale.US, minutes / 60, minutes % 60)
        } else "…"
        val watts = if (max > 0) max else now

        val details = buildString {
            append(if (remaining > 0) "باقي $time" else "جاري حساب الوقت")
            if (max > 0) append(" • الشاحن ${max}W")
            append(" • الفعلي ${now}W")
        }
        show("charging", base("جاري الشحن")
            .setShortCriticalText("$time ${watts}W")
            .setContentText(details))
    }

    private fun showTimer(end: Long) {
        val left = DateUtils.formatElapsedTime((end - System.currentTimeMillis() + 999) / 1000)
        show("timer", base("المؤقت")
            .setShortCriticalText(left)
            .setContentText(left)
            .addAction(0, "إلغاء", action("timerStop")))
    }

    private fun alertTimerDone() {
        val manager = NotificationManagerCompat.from(this)
        if (manager.areNotificationsEnabled()) manager.notify(2, NotificationCompat.Builder(this, "alerts")
            .setSmallIcon(R.drawable.ic_capsule)
            .setContentTitle("انتهى المؤقت")
            .setAutoCancel(true)
            .build())
    }

    private fun on(key: String) = prefs.getBoolean(key, true)

    private fun line(percent: Int): String {
        val filled = percent * 5 / 100
        return when (prefs.getInt("style", 0)) {
            1 -> "▰".repeat(percent * 6 / 100) + "▱".repeat(6 - percent * 6 / 100)
            2 -> "●".repeat(percent * 6 / 100) + "○".repeat(6 - percent * 6 / 100)
            else -> "━".repeat(filled) + "●" + "─".repeat(5 - filled)
        }
    }

    private val colors = HashMap<String, Int>()

    // Average of the colorful pixels in the app icon
    private fun appColor(pkg: String): Int = colors.getOrPut(pkg) {
        runCatching {
            val bitmap = packageManager.getApplicationIcon(pkg).toBitmap(48, 48)
            val hsv = FloatArray(3)
            var red = 0L
            var green = 0L
            var blue = 0L
            var count = 0
            for (x in 0 until 48) for (y in 0 until 48) {
                val pixel = bitmap.getPixel(x, y)
                Color.colorToHSV(pixel, hsv)
                if (Color.alpha(pixel) > 200 && hsv[1] > 0.4f && hsv[2] > 0.3f) {
                    red += Color.red(pixel)
                    green += Color.green(pixel)
                    blue += Color.blue(pixel)
                    count++
                }
            }
            if (count == 0) Color.GRAY
            else Color.rgb((red / count).toInt(), (green / count).toInt(), (blue / count).toInt())
        }.getOrDefault(Color.GRAY)
    }

    private fun base(title: CharSequence) =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_capsule)
            .setContentTitle(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setRequestPromotedOngoing(true)

    private fun show(key: String, builder: NotificationCompat.Builder) {
        if (key == dismissedKey) return
        shownKey = key
        val manager = NotificationManagerCompat.from(this)
        if (manager.areNotificationsEnabled()) manager.notify(1, builder.build())
    }

    private fun hide() = NotificationManagerCompat.from(this).cancel(1)

    private companion object {
        const val CHANNEL = "capsule"
    }
}
