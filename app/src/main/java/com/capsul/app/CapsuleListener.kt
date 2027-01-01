package com.capsul.app

import android.app.AlarmManager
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
import android.graphics.drawable.Drawable
import android.graphics.Paint
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.telecom.TelecomManager
import android.view.View
import android.view.ViewGroup
import android.widget.AbsSeekBar
import android.widget.Chronometer
import android.widget.ProgressBar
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
    // The newest capsule is on top; swiping its card away shows the one before it
    private var shownKind: String? = null
    private val skipped = mutableSetOf<String>()
    // The kinds now active, oldest first
    private val arrived = LinkedHashSet<String>()

    private val sessions by lazy { getSystemService(MediaSessionManager::class.java) }
    private val component by lazy { ComponentName(this, CapsuleListener::class.java) }
    private val prefs by lazy { getSharedPreferences("capsul", MODE_PRIVATE) }
    private val prefsChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        // The app's own bookkeeping doesn't bring skipped cards back
        if (key != "waterAt" && key != "lat" && key != "lon") skipped.clear()
        schedule()
    }
    private var torchId: String? = null
    // The flashlight's auto-off timer
    private var torchAt = 0L
    private var torchMinutes = 0
    private val torchTimeout = Runnable { endTorch() }
    private var prayerAlarm = 0L
    // When each call or recording was first seen, for apps that give no start time
    private val since = HashMap<String, Long>()
    // Apps showing a capsule of their own right now
    private var ownCapsule = emptySet<String>()
    private var posted = ""
    private var postedWhen = 0L
    private var testUntil = 0L
    // The last app that played, and when it was paused
    private var lastPlayer: String? = null
    private var pausedAt = 0L
    private var screenSince = SystemClock.elapsedRealtime()
    private var screenOffAt = 0L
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
            if (enabled) torchId = cameraId else if (torchId == cameraId) {
                torchId = null
                setTorchTimer(0)
            }
            schedule()
        }
    }

    // Buttons on the capsule card, plus charger plug events
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                // Tapping the running timer again cancels it
                "sleepA", "sleepB" -> duration(intent.action!!).let {
                    setSleep(if (sleepMinutes == it) 0 else it)
                }
                Intent.ACTION_SCREEN_OFF -> screenOffAt = SystemClock.elapsedRealtime()
                // Two minutes with the screen off counts as a rest
                Intent.ACTION_SCREEN_ON -> if (SystemClock.elapsedRealtime() - screenOffAt >= 120_000) {
                    screenSince = SystemClock.elapsedRealtime()
                    breakDone = 0
                }
                Intent.ACTION_POWER_CONNECTED -> {
                    skipped.remove("charging")
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    if (shownKey == "charging") hide()
                }
                "test" -> {
                    testUntil = SystemClock.elapsedRealtime() + 8_000
                }
                // An old wake-up for a timer that was changed does nothing
                "torchTimeout" -> if (torchAt > 0 && SystemClock.elapsedRealtime() >= torchAt) endTorch()
                // Tapping the running timer again cancels it
                "torchA", "torchB" -> duration(intent.action!!).let {
                    setTorchTimer(if (torchMinutes == it) 0 else it)
                }
                "playPause" -> lastController()?.let {
                    if (it.playbackState?.state == PlaybackState.STATE_PLAYING) it.transportControls.pause()
                    else it.transportControls.play()
                }
                "breakOk" -> breakDone = screenMinutes() / breakEvery()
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
        listOf(Intent.ACTION_POWER_DISCONNECTED, "torchOff", "sleepA", "sleepB",
            Intent.ACTION_BATTERY_CHANGED,
            Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, "breakOk", "drank", "waterLater",
            "playPause", "torchA", "torchB", "torchTimeout", "test", "prayer", Intent.ACTION_TIME_TICK, Intent.ACTION_TIMEZONE_CHANGED)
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
            when (shownKind) {
                "test" -> testUntil = 0
                else -> shownKind?.let(skipped::add)
            }
            posted = ""
            if (shownKey == "heat") heatDone = true
            if (shownKey == "break") breakDone = screenMinutes() / breakEvery()
            if (shownKey == "water") nextWater(1)
            if (shownKey?.startsWith("done:") == true) finished = null
            schedule()
        }
    }

    private fun schedule() {
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 200)
    }

    // Repeats every few seconds only while something is active
    private fun refresh() {
        handler.removeCallbacks(tick)
        if (!prefs.getBoolean("enabled", true)) {
            setSleep(0)
            hide()
            return
        }
        ownCapsule = activeNotifications.orEmpty()
            .filter { it.packageName != packageName && hasOwnCapsule(it.notification) }
            .map { it.packageName }.toSet()
        val controllers = sessions.getActiveSessions(component)
            .filter { on("media") && it.packageName !in ownCapsule }
        val player = currentPlayer(controllers)

        val downloads = others().filter {
            on("downloads") &&
                it.packageName != packageName &&
                it.notification.category != Notification.CATEGORY_TRANSPORT &&
                percent(it) in 0..99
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
        val breakDue = awake && on("screen") && minutes >= breakEvery() && minutes % breakEvery() == 0L &&
            minutes / breakEvery() != breakDone
        val waterDue = awake && waterDue()
        val prayer = prayerSoon()
        since.keys.retainAll(activeNotifications.orEmpty().map { it.key }.toSet())
        val call = if (on("call")) internetCall() else null
        val recording = if (on("record")) recording() else null
        // Plugged in, not "charging": a full or paused battery keeps the capsule too
        val plugged = on("charging") && (registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

        val shows = buildMap<String, () -> Unit> {
            if (hot && !heatDone && on("heat")) put("heat") { showHeat() }
            if (call != null) put("call") {
                showLive("call", call, R.string.s_call, R.drawable.ic_call,
                    call.notification.actions?.take(3).orEmpty())
            }
            if (recording != null) put("record") {
                showLive("record", recording, R.string.s_recording, R.drawable.ic_record,
                    listOfNotNull(stopAction(recording.notification)))
            }
            if (waterDue) put("water") { showWater() }
            if (breakDue) put("break") { showBreak(minutes) }
            if (timer != null) put("timer") { showTimer(timer.first, timer.second) }
            if (done != null) put("done") { showFinished(done) }
            if (download != null) put("download") { showDownload(download) }
            if (prayer != null)
                put("prayer") { showPrayer(prayer.first, prayer.second) }
            if (player != null) put("media") { showMedia(player) }
            if (torchId != null && on("torch")) put("torch") { showTorch() }
            if (plugged) put("charging") { showCharging(battery) }
        }
        // What ended leaves the line, what just started joins at the end
        arrived.retainAll(shows.keys)
        arrived.addAll(shows.keys)
        val open = arrived.toList().asReversed()
        skipped.retainAll(arrived)
        // After the last one, start again; a single card stays swiped away
        if (open.size > 1 && skipped.size == open.size) skipped.clear()
        val kind = open.firstOrNull { it !in skipped }

        when {
            SystemClock.elapsedRealtime() < testUntil -> show("test".also { shownKind = it }, base(getString(R.string.s_test))
                .setContentText("45%")
                .setShortCriticalText(if (on("bar")) line(45) else "45%")
                .setStyle(NotificationCompat.ProgressStyle()
                    .addProgressSegment(NotificationCompat.ProgressStyle.Segment(100))
                    .setProgressTrackerIcon(IconCompat.createWithResource(this, R.drawable.ic_dot))
                    .setProgress(45)))
            kind != null -> {
                shownKind = kind
                shows.getValue(kind)()
            }
            else -> {
                hide()
                // Keep checking for the water reminder while the screen is on
                if (awake && on("water")) handler.postDelayed(tick, 30_000)
                return
            }
        }
        handler.postDelayed(tick, 3000)
    }

    // The next prayer once it is close enough; before that, sets a wake-up for it
    private fun prayerSoon(): Pair<Int, Long>? {
        if (!prefs.getBoolean("prayer", false) || !prefs.contains("lat")) return null
        val now = System.currentTimeMillis()
        val next = Prayer.next(now, prefs) ?: return null
        val start = next.second - prefs.getInt("prayerBefore", 30) * 60_000L
        if (now >= start) return next
        if (prayerAlarm != start) {
            prayerAlarm = start
            getSystemService(AlarmManager::class.java)
                .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, start, action("prayer"))
        }
        return null
    }

    // The system draws the countdown itself, so it stays correct while the phone sleeps
    private fun showPrayer(name: Int, at: Long) {
        val title = getString(R.string.s_prayer_title, getString(name))
        show("prayer:$at", base(title)
            .setSmallIcon(R.drawable.ic_prayer)
            .setWhen(at)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(at - System.currentTimeMillis()))
    }

    // Whatever is playing; a paused one stays for a minute so it can be resumed
    private fun currentPlayer(controllers: List<MediaController>): MediaController? {
        val playing = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        if (playing != null) {
            lastPlayer = playing.packageName
            pausedAt = 0
            return playing
        }
        val paused = controllers.firstOrNull {
            it.packageName == lastPlayer && it.playbackState?.state == PlaybackState.STATE_PAUSED
        } ?: return null
        val now = SystemClock.elapsedRealtime()
        if (pausedAt == 0L) pausedAt = now
        return paused.takeIf { now - pausedAt < 60_000 }
    }

    private fun lastController() = sessions.getActiveSessions(component)
        .firstOrNull { it.packageName == lastPlayer }

    // Any app's internet call in progress; the phone's own calls are left to the system
    private fun internetCall(): StatusBarNotification? {
        val dialer = getSystemService(TelecomManager::class.java).defaultDialerPackage
        return others().firstOrNull {
            val n = it.notification
            // 1 is ringing and 3 is screening; a ringing call also asks for the full screen
            val type = n.extras.getInt("android.callType")
            it.packageName != packageName && it.packageName != dialer &&
                it.packageName != "com.android.server.telecom" &&
                n.category == Notification.CATEGORY_CALL &&
                n.flags and Notification.FLAG_ONGOING_EVENT != 0 &&
                type != 1 && type != 3 && (type == 2 || n.fullScreenIntent == null)
        }
    }

    // A voice or screen recorder: an ongoing notification about recording that can be stopped
    private fun recording() = others().firstOrNull {
        val n = it.notification
        val words = "${it.packageName} ${n.extras.getCharSequence(Notification.EXTRA_TITLE) ?: ""}"
        it.packageName != packageName && n.category != Notification.CATEGORY_CALL &&
            // The system has its own chip for screen recording
            it.packageName != "com.android.systemui" &&
            n.flags and Notification.FLAG_ONGOING_EVENT != 0 &&
            (words.contains("record", ignoreCase = true) || "تسجيل" in words) &&
            stopAction(n) != null
    }

    private fun stopAction(n: Notification) = n.actions?.firstOrNull { action ->
        listOf("stop", "done", "save", "إيقاف", "ايقاف", "حفظ").any {
            action.title?.contains(it, ignoreCase = true) == true
        }
    }

    // A running clock since the start, with the app's own buttons
    private fun showLive(kind: String, sbn: StatusBarNotification, title: Int, icon: Int,
                         actions: List<Notification.Action>) {
        val n = sbn.notification
        val first = since.getOrPut(sbn.key) { System.currentTimeMillis() }
        val start = if (n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)) n.`when` else first
        val builder = base(n.extras.getCharSequence(Notification.EXTRA_TITLE) ?: getString(title))
            .setContentText(getString(title))
            .setSmallIcon(icon)
            .setLargeIcon(colorIcon(sbn.packageName))
            .setContentIntent(n.contentIntent ?: openApp(sbn.packageName))
            .setWhen(start)
            .setShowWhen(true)
            .setUsesChronometer(true)
        actions.forEach { builder.addAction(0, it.title, it.actionIntent) }
        show("$kind:${sbn.key}", builder)
    }

    // A promoted Live Update, or a call style that the system turns into a chip.
    // 0x40000 is Notification.FLAG_PROMOTED_ONGOING.
    private fun hasOwnCapsule(n: Notification) = n.flags and 0x40000 != 0 ||
        n.extras.getBoolean("android.requestPromotedOngoing") ||
        n.extras.getString(Notification.EXTRA_TEMPLATE)?.endsWith("CallStyle") == true

    private fun others() = activeNotifications.orEmpty().filter { it.packageName !in ownCapsule }

    private fun showTorch() {
        fun label(minutes: Int) = (if (torchMinutes == minutes) "✓ " else "") +
            getString(R.string.s_minutes, minutes)
        val builder = base(getString(R.string.s_torch_on))
            .setSmallIcon(R.drawable.ic_torch)
            .setShowWhen(false)
            .addAction(0, getString(R.string.s_turn_off), action("torchOff"))
            .setContentText(getString(R.string.s_auto_off))
            .addAction(0, label(duration("torchA")), action("torchA"))
            .addAction(0, label(duration("torchB")), action("torchB"))
        if (torchAt > 0) builder
            .setWhen(System.currentTimeMillis() + torchAt - SystemClock.elapsedRealtime())
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
        show("torch", builder)
    }

    private fun setTorchTimer(minutes: Int) {
        handler.removeCallbacks(torchTimeout)
        torchAt = 0
        torchMinutes = minutes
        if (minutes == 0) return
        torchAt = SystemClock.elapsedRealtime() + minutes * 60_000L
        handler.postDelayed(torchTimeout, minutes * 60_000L)
        // Backup for when the phone sleeps with the screen off
        getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP, torchAt, action("torchTimeout"))
    }

    private fun endTorch() {
        torchId?.let { runCatching { camera.setTorchMode(it, false) } }
        setTorchTimer(0)
        schedule()
    }

    // The function's icon on a round badge, colored like its section
    private fun accent(key: String) = when (key.substringBefore(':')) {
        "timer", "water", "break", "prayer" -> Accent.ORANGE
        "torch", "charging", "heat" -> Accent.YELLOW
        "done" -> Accent.SKY
        else -> Accent.PINK
    }

    private fun badge(icon: Drawable, accent: Accent): Bitmap {
        val bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = accent.container
        canvas.drawCircle(64f, 64f, 64f, paint)
        icon.mutate().setTint(accent.content)
        icon.setBounds(28, 28, 100, 100)
        icon.draw(canvas)
        return bitmap
    }

    private fun duration(name: String) = prefs.getInt(name,
        when (name) { "torchA" -> 5; "torchB" -> 10; "sleepA" -> 15; else -> 30 })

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
        val limit = prefs.getInt("heatLimit", 42)
        if (degrees >= limit) hot = true
        else if (degrees < limit - 2) {
            hot = false
            heatDone = false
        }
    }

    private fun showHeat() {
        val degrees = "${temperature()}°C"
        show("heat", base(getString(R.string.s_hot))
            .setSmallIcon(R.drawable.ic_heat)
            .setShortCriticalText(degrees)
            .setContentText(degrees))
    }

    private fun breakEvery() = prefs.getInt("breakEvery", 30)

    private fun screenMinutes() = (SystemClock.elapsedRealtime() - screenSince) / 60_000

    private fun showBreak(minutes: Long) {
        show("break", base(getString(R.string.s_break))
            .setSmallIcon(R.drawable.ic_break)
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

    private fun nextWater(times: Int) =
        prefs.edit().putLong("waterAt", System.currentTimeMillis() + times * prefs.getInt("waterEvery", 60) * 60_000L).apply()

    private fun showWater() {
        show("water", base(getString(R.string.s_drink))
            .setSmallIcon(R.drawable.ic_water)
            .setShowWhen(false)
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

    // Progress from a standard bar, a bar in a custom layout, or a percentage in the text; -1 if none
    private fun percent(sbn: StatusBarNotification): Int {
        val n = sbn.notification
        val max = n.extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        if (max > 0) return (n.extras.getInt(Notification.EXTRA_PROGRESS) * 100L / max).toInt()
        // Only ongoing ones from here, so an offer like "50% off" is not taken for progress
        if (n.flags and Notification.FLAG_ONGOING_EVENT == 0) return -1
        val bar = runCatching {
            @Suppress("DEPRECATION")
            val views = n.bigContentView ?: n.contentView
            findBar(views!!.apply(applicationContext, FrameLayout(this)))
        }.getOrNull()
        if (bar != null) return (bar.progress * 100L / bar.max).toInt()
        val text = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT)
            .joinToString(" ") { n.extras.getCharSequence(it)?.toString().orEmpty() }
        return Regex("(\\p{Nd}{1,3})\\s?[%٪]").find(text)?.groupValues?.get(1)?.toInt()
            ?.takeIf { it <= 100 } ?: -1
    }

    private fun findBar(view: View): ProgressBar? = when {
        view.visibility != View.VISIBLE -> null
        view is ProgressBar -> view.takeIf { it !is AbsSeekBar && !it.isIndeterminate && it.max > 0 }
        view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findBar(view.getChildAt(it)) }
        else -> null
    }

    private fun showFinished(sbn: StatusBarNotification) {
        show("done:${sbn.key}", base(sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)
                ?: getString(R.string.s_finished))
            .setContentText(getString(R.string.s_finished))
            .setSmallIcon(R.drawable.ic_download_done)
            .setShowWhen(false)
            .setLargeIcon(colorIcon(sbn.packageName))
            .setContentIntent(sbn.notification.contentIntent ?: openApp(sbn.packageName)))
    }

    private fun showDownload(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras
        val percent = percent(sbn).coerceIn(0, 100)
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
        builder.setShortCriticalText(if (on("bar")) line(percent) else "$percent%")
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
            if (on("bar")) builder.setShortCriticalText(line(percent))
            builder.setContentText(DateUtils.formatElapsedTime(duration / 1000))
                .setStyle(NotificationCompat.ProgressStyle()
                    .addProgressSegment(NotificationCompat.ProgressStyle.Segment(100).setColor(color))
                    .setProgressTrackerIcon(IconCompat.createWithResource(this, R.drawable.ic_dot).setTint(color))
                    .setProgress(percent))
        } else {
            // Live streams have no length, so show the elapsed time
            builder.setContentText(getString(R.string.s_playing))
        }
        val playing = state.state == PlaybackState.STATE_PLAYING
        if (playing) builder.setWhen(System.currentTimeMillis() - position).setShowWhen(true).setUsesChronometer(true)
        else builder.setSmallIcon(R.drawable.ic_pause).setShortCriticalText(time)
        builder.addAction(0, getString(if (playing) R.string.s_pause else R.string.s_resume), action("playPause"))
        if (playing) {
            for (name in listOf("sleepA", "sleepB")) {
                val minutes = duration(name)
                val label = (if (sleepMinutes == minutes) "✓ " else "") +
                    getString(R.string.s_sleep_for, minutes)
                builder.addAction(0, label, action(name))
            }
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
            sbn?.notification?.smallIcon?.loadDrawable(this)?.toBitmap(96, 96)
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
            .setSmallIcon(R.drawable.ic_charging)
            .setShortCriticalText(
                if (battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) >= 100) "100%"
                else "$time ${watts}W")
            .setContentText(details))
    }

    // Reads the countdown from the clock app's own notification
    private fun clockTimer(): Pair<StatusBarNotification, Long>? = others()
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
        val builder = base(getString(R.string.s_timer))
            .setWhen(System.currentTimeMillis() + left)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setSmallIcon(statusIcon(sbn))
            .setContentIntent(sbn.notification.contentIntent)
        sbn.notification.actions?.take(3)?.forEach { builder.addAction(0, it.title, it.actionIntent) }
        show("timer", builder)
    }

    private fun on(key: String) = prefs.getBoolean(key, true)

    // Thick for the finished part, a dot handle, thin for the rest.
    // The left-to-right mark keeps the direction in Arabic.
    private fun line(percent: Int): String {
        val filled = percent.coerceIn(0, 100) * 5 / 100
        return "\u200E" + "━".repeat(filled) + "●" + "─".repeat(5 - filled)
    }

    // Large icons keep their own colors; the system never tints them
    private fun colorIcon(pkg: String): Bitmap? = runCatching {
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
        shownKey = key
        val manager = NotificationManagerCompat.from(this)
        if (!manager.areNotificationsEnabled()) return
        var n = builder.build()
        // Cards without artwork or an app's icon show what they are about
        if (n.getLargeIcon() == null) {
            n.smallIcon?.loadDrawable(this)?.let { n = builder.setLargeIcon(badge(it, accent(key))).build() }
        }
        val counting = n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        // Reposted at least every 10 seconds, to pick up late artwork
        val content = listOf(key, SystemClock.elapsedRealtime() / 10_000, counting,
            n.extras.getCharSequence(Notification.EXTRA_TITLE),
            n.extras.getCharSequence(Notification.EXTRA_TEXT),
            n.extras.getCharSequence("android.shortCriticalText"),
            n.extras.getInt(Notification.EXTRA_PROGRESS),
            n.actions?.joinToString { it.title.toString() }).joinToString("|")
        if (content == posted && (!counting || kotlin.math.abs(n.`when` - postedWhen) < 1500)) return
        posted = content
        postedWhen = n.`when`
        manager.notify(1, n)
    }

    private fun hide() {
        posted = ""
        NotificationManagerCompat.from(this).cancel(1)
    }

    private companion object {
        const val CHANNEL = "capsule"
    }
}
