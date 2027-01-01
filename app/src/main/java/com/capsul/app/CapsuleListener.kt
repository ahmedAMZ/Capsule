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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.FrameLayout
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

private fun MediaMetadata.art(): Bitmap? = getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
    ?: getBitmap(MediaMetadata.METADATA_KEY_ART)
    ?: getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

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
    private var screenSince = SystemClock.elapsedRealtime()
    private var screenOffAt = 0L
    private var screenHidden = false
    private var breakDone = 0L
    // Downloads in progress, and the last one that finished
    private val running = HashMap<String, StatusBarNotification>()
    private var finished: StatusBarNotification? = null
    private var finishedUntil = 0L
    private var hot = false
    private var heatDone = false
    private var sleepMinutes = 0
    private var sleepAt = 0L
    // Pauses whatever is playing when the sleep timer ends
    private val sleep = Runnable {
        sleepMinutes = 0
        sessions.getActiveSessions(component)
            .filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            .forEach { it.transportControls.pause() }
        schedule()
    }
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
                // Each tap: off, 15 minutes, 30 minutes
                "sleep" -> setSleep(when (sleepMinutes) { 0 -> 15; 15 -> 30; else -> 0 })
                Intent.ACTION_SCREEN_OFF -> screenOffAt = SystemClock.elapsedRealtime()
                // Two minutes with the screen off counts as a rest
                Intent.ACTION_SCREEN_ON -> if (SystemClock.elapsedRealtime() - screenOffAt >= 120_000) {
                    screenSince = SystemClock.elapsedRealtime()
                    screenHidden = false
                    breakDone = 0
                }
                "breakOk" -> breakDone = screenMinutes() / 30
                "drank" -> nextWater(1)
                "waterLater" -> nextWater(2)
                "torchOff" -> torchId?.let { runCatching { camera.setTorchMode(it, false) } }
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
        listOf(Intent.ACTION_POWER_DISCONNECTED, "torchOff", "sleep",
            Intent.ACTION_BATTERY_CHANGED,
            Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, "breakOk", "drank", "waterLater")
            .forEach(filter::addAction)
        registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        camera.registerTorchCallback(torch, handler)
    }

    override fun onListenerDisconnected() {
        sessions.removeOnActiveSessionsChangedListener(sessionsChanged)
        prefs.unregisterOnSharedPreferenceChangeListener(prefsChanged)
        unregisterReceiver(receiver)
        camera.unregisterTorchCallback(torch)
        handler.removeCallbacks(tick)
        setSleep(0)
        hide()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != packageName) schedule()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, map: RankingMap, reason: Int) {
        if (sbn.packageName != packageName) schedule()
        else if (reason == REASON_CANCEL) {
            dismissedKey = shownKey
            if (shownKey == "heat") heatDone = true
            if (shownKey == "screen") screenHidden = true
            if (shownKey == "break") breakDone = screenMinutes() / 30
            if (shownKey == "water") nextWater(1)
            if (shownKey?.startsWith("done:") == true) finished = null
        }
    }

    private fun schedule() {
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 200)
    }

    // Repeats every second only while something is active
    private fun refresh() {
        handler.removeCallbacks(tick)
        if (!on("sleep")) setSleep(0)
        if (!prefs.getBoolean("enabled", true)) {
            setSleep(0)
            hide()
            return
        }
        val excluded = prefs.getStringSet("excluded", emptySet()).orEmpty()
        val controllers = sessions.getActiveSessions(component)
            .filter { on("media") && it.packageName !in excluded }
        val player = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }

        val downloads = activeNotifications.orEmpty().filter {
            val extras = it.notification.extras
            on("downloads") && it.packageName !in excluded &&
                it.packageName != packageName &&
                it.notification.category != Notification.CATEGORY_TRANSPORT &&
                extras.getInt(Notification.EXTRA_PROGRESS_MAX) > 0 &&
                extras.getInt(Notification.EXTRA_PROGRESS) < extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        }
        val download = downloads.firstOrNull()
        checkFinished(downloads)
        val done = finished?.takeIf { on("finished") && SystemClock.elapsedRealtime() < finishedUntil }
        val timer = if (on("timer")) clockTimer() else null
        val battery = getSystemService(BatteryManager::class.java)
        val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        checkHeat()
        val awake = getSystemService(PowerManager::class.java).isInteractive
        val minutes = screenMinutes()
        // The break reminder stays for one minute every half hour
        val breakDue = awake && on("screen") && minutes >= 30 && minutes % 30 == 0L && minutes / 30 != breakDone
        val waterDue = awake && waterDue()
        when {
            hot && !heatDone && on("heat") -> showHeat()
            waterDue -> showWater()
            breakDue -> showBreak(minutes)
            timer != null -> showTimer(timer.first, timer.second)
            done != null -> showFinished(done)
            download != null -> showDownload(download)
            player != null -> showMedia(player)
            torchId != null && on("torch") -> show("torch", base(getString(R.string.s_torch_on))
                .setSmallIcon(R.drawable.ic_torch)
                .setShowWhen(false)
                .addAction(0, getString(R.string.s_turn_off), action("torchOff")))
            on("charging") && battery.isCharging && level < 100 -> showCharging(battery)
            awake && on("screen") && !screenHidden -> showScreen(minutes)
            else -> {
                hide()
                dismissedKey = null
                // Keep checking for the water reminder while the screen is on
                if (awake && on("water")) handler.postDelayed(tick, 30_000)
                return
            }
        }
        handler.postDelayed(tick, 1000)
    }

    private fun setSleep(minutes: Int) {
        handler.removeCallbacks(sleep)
        sleepMinutes = minutes
        if (minutes == 0) return
        sleepAt = SystemClock.elapsedRealtime() + minutes * 60_000L
        handler.postDelayed(sleep, minutes * 60_000L)
    }

    private fun temperature() = (registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10

    // Warns at 42° and resets below 40°, so it does not flicker
    private fun checkHeat() {
        val degrees = temperature()
        if (degrees >= 42) hot = true
        else if (degrees < 40) {
            hot = false
            heatDone = false
        }
    }

    private fun showHeat() {
        val degrees = "${temperature()}°C"
        show("heat", base(getString(R.string.s_hot))
            .setShortCriticalText(degrees)
            .setContentText(degrees))
    }

    private fun screenMinutes() = (SystemClock.elapsedRealtime() - screenSince) / 60_000

    private fun showScreen(minutes: Long) {
        val time = getString(R.string.s_minutes, minutes)
        show("screen", base(getString(R.string.s_screen))
            .setShortCriticalText(time)
            .setContentText(time))
    }

    private fun showBreak(minutes: Long) {
        show("break", base(getString(R.string.s_break))
            .setShortCriticalText(getString(R.string.s_minutes, minutes))
            .setContentText(getString(R.string.s_break))
            .addAction(0, getString(R.string.s_ok), action("breakOk")))
    }

    private fun waterDue(): Boolean {
        if (!on("water")) {
            if (prefs.contains("waterAt")) prefs.edit().remove("waterAt").apply()
            return false
        }
        if (!prefs.contains("waterAt")) nextWater(1)
        return System.currentTimeMillis() >= prefs.getLong("waterAt", 0)
    }

    private fun nextWater(hours: Int) =
        prefs.edit().putLong("waterAt", System.currentTimeMillis() + hours * 3_600_000L).apply()

    private fun showWater() {
        show("water", base(getString(R.string.s_drink))
            .setShortCriticalText("💧")
            .setContentText(getString(R.string.s_drink))
            .addAction(0, getString(R.string.s_drank), action("drank"))
            .addAction(0, getString(R.string.s_later), action("waterLater")))
    }

    // A download that left the list counts as finished only if it was nearly complete,
    // so a cancelled one shows nothing
    private fun checkFinished(downloads: List<StatusBarNotification>) {
        val active = downloads.map { it.key }.toSet()
        val posted = activeNotifications.orEmpty().associateBy { it.key }
        running.keys.filter { it !in active }.forEach { key ->
            val last = running.remove(key) ?: return@forEach
            val now = posted[key]
            val max = now?.notification?.extras?.getInt(Notification.EXTRA_PROGRESS_MAX) ?: 0
            val full = max > 0 && now!!.notification.extras.getInt(Notification.EXTRA_PROGRESS) >= max
            if (full || (max == 0 && percent(last) >= 90)) {
                finished = now ?: last
                finishedUntil = SystemClock.elapsedRealtime() + 8_000
            }
        }
        downloads.forEach { running[it.key] = it }
    }

    private fun percent(sbn: StatusBarNotification): Int {
        val extras = sbn.notification.extras
        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        return if (max > 0) (extras.getInt(Notification.EXTRA_PROGRESS) * 100L / max).toInt() else 0
    }

    private fun showFinished(sbn: StatusBarNotification) {
        show("done:${sbn.key}", base(sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)
                ?: getString(R.string.s_finished))
            .setShortCriticalText("✓")
            .setContentText(getString(R.string.s_finished))
            .setSmallIcon(statusIcon(sbn))
            .setLargeIcon(colorIcon(sbn.packageName))
            .setContentIntent(sbn.notification.contentIntent ?: openApp(sbn.packageName)))
    }

    private fun showDownload(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras
        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        val percent = (extras.getInt(Notification.EXTRA_PROGRESS) * 100L / max).toInt().coerceIn(0, 100)
        val title = extras.getCharSequence(Notification.EXTRA_TITLE) ?: getString(R.string.s_download)
        val builder = base(title)
            .setSmallIcon(statusIcon(sbn))
            .setLargeIcon(colorIcon(sbn.packageName))
            .setContentText("$percent%")
            .setContentIntent(sbn.notification.contentIntent ?: openApp(sbn.packageName))
            .setStyle(NotificationCompat.ProgressStyle()
                .addProgressSegment(NotificationCompat.ProgressStyle.Segment(100))
                .setProgressTrackerIcon(IconCompat.createWithResource(this, R.drawable.ic_dot))
                .setProgress(percent))
        if (on("bar")) builder.setSmallIcon(barIcon(percent)).setShowWhen(false)
        else builder.setShortCriticalText("$percent%")
        show(sbn.key, builder)
    }

    private fun showMedia(player: MediaController) {
        val state = player.playbackState ?: return
        val passed = SystemClock.elapsedRealtime() - state.lastPositionUpdateTime
        val moved = if (state.state == PlaybackState.STATE_PLAYING) (passed * state.playbackSpeed).toLong() else 0L
        val position = (state.position + moved).coerceAtLeast(0)
        val duration = player.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val title = player.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: getString(R.string.s_playing)
        val color = appColor(player.packageName)
        val time = DateUtils.formatElapsedTime(position / 1000)
        val builder = base(title)
            .setColor(color)
            .setSubText(player.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST))

        val mediaNotification = activeNotifications.orEmpty()
            .filter { it.packageName == player.packageName }
            .maxByOrNull { if (it.notification.category == Notification.CATEGORY_TRANSPORT) 1 else 0 }
        // Tapping opens the playing app
        builder.setContentIntent(player.sessionActivity
            ?: mediaNotification?.notification?.contentIntent ?: openApp(player.packageName))
        builder.setSmallIcon(statusIcon(mediaNotification))
            .setLargeIcon(player.metadata?.art() ?: colorIcon(player.packageName))

        if (duration > 0) {
            val percent = (position * 100 / duration).toInt().coerceIn(0, 100)
            if (on("bar")) builder.setSmallIcon(barIcon(percent)).setShowWhen(false)
            else builder.setShortCriticalText(time)
            builder.setContentText("$time / ${DateUtils.formatElapsedTime(duration / 1000)}")
                .setStyle(NotificationCompat.ProgressStyle()
                    .addProgressSegment(NotificationCompat.ProgressStyle.Segment(100).setColor(color))
                    .setProgressTrackerIcon(IconCompat.createWithResource(this, R.drawable.ic_dot).setTint(color))
                    .setProgress(percent))
        } else {
            // Live streams have no length, so show the elapsed time
            builder.setShortCriticalText(time).setContentText(time)
        }
        if (on("sleep")) {
            val left = (sleepAt - SystemClock.elapsedRealtime() + 59_999) / 60_000
            val label = if (sleepMinutes == 0) getString(R.string.s_sleep)
                else getString(R.string.s_sleep_left, left.toInt())
            builder.addAction(0, label, action("sleep"))
        }
        show(player.packageName, builder)
    }

    private fun openApp(pkg: String): PendingIntent? =
        packageManager.getLaunchIntentForPackage(pkg)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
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
            if (minutes < 60) getString(R.string.s_minutes, minutes) else "%d:%02d".format(Locale.US, minutes / 60, minutes % 60)
        } else "…"
        val watts = if (max > 0) max else now

        val details = buildString {
            append(if (remaining > 0) getString(R.string.s_left, time) else getString(R.string.s_estimating))
            if (max > 0) append(" • " + getString(R.string.s_charger, max))
            append(" • " + getString(R.string.s_actual, now))
        }
        show("charging", base(getString(R.string.s_charging_now))
            .setShortCriticalText("$time ${watts}W")
            .setContentText(details))
    }

    // Reads the countdown from the clock app's own notification
    private fun clockTimer(): Pair<StatusBarNotification, Long>? = activeNotifications.orEmpty()
        .filter { "clock" in it.packageName }
        .firstNotNullOfOrNull { sbn -> remaining(sbn.notification)?.let { sbn to it } }

    private fun remaining(n: Notification): Long? {
        if (n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) &&
            n.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
        ) return (n.`when` - System.currentTimeMillis()).takeIf { it > 0 }
        // Some clocks draw the countdown in a custom layout
        return runCatching {
            @Suppress("DEPRECATION")
            val views = n.contentView ?: n.bigContentView
            val chronometer = findChronometer(views!!.apply(applicationContext, FrameLayout(this)))
            chronometer?.takeIf { it.isCountDown }
                ?.let { it.base - SystemClock.elapsedRealtime() }?.takeIf { it > 0 }
        }.getOrNull()
    }

    private fun findChronometer(view: View): Chronometer? = when (view) {
        is Chronometer -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findChronometer(view.getChildAt(it)) }
        else -> null
    }

    private fun showTimer(sbn: StatusBarNotification, left: Long) {
        // The clock already shows its own capsule, so don't add a second one
        if (sbn.notification.extras.getBoolean("android.requestPromotedOngoing")) return hide()
        val time = DateUtils.formatElapsedTime((left + 999) / 1000)
        val builder = base(getString(R.string.s_timer))
            .setShortCriticalText(time)
            .setContentText(time)
            .setSmallIcon(statusIcon(sbn))
            .setContentIntent(sbn.notification.contentIntent)
        sbn.notification.actions?.take(3)?.forEach { builder.addAction(0, it.title, it.actionIntent) }
        show("timer", builder)
    }

    private fun on(key: String) = prefs.getBoolean(key, true)

    // The bar from the app icon, drawn as the capsule's own icon. The system tints it,
    // but keeps the transparency, so the unfilled part stays faded.
    private fun barIcon(percent: Int): IconCompat {
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = 13f
            strokeCap = Paint.Cap.ROUND
        }
        val knob = 15f + 66f * percent.coerceIn(0, 100) / 100
        paint.alpha = 0x66
        canvas.drawLine(15f, 48f, 81f, 48f, paint)
        paint.alpha = 0xFF
        canvas.drawLine(15f, 48f, knob, 48f, paint)
        canvas.drawCircle(knob, 48f, 15f, paint)
        return IconCompat.createWithBitmap(bitmap)
    }

    // Large icons keep their own colors; the system never tints them
    private fun colorIcon(pkg: String): Bitmap? = if (!on("icon")) null else runCatching {
        packageManager.getApplicationIcon(pkg).toBitmap(128, 128)
    }.getOrNull()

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
