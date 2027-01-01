package com.capsul.app

import android.app.Notification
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
import androidx.core.graphics.drawable.toBitmap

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
    private val sessionsChanged =
        MediaSessionManager.OnActiveSessionsChangedListener { schedule() }

    override fun onListenerConnected() {
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName("Capsul").setSound(null, null).build()
        )
        sessions.addOnActiveSessionsChangedListener(sessionsChanged, component, handler)
        prefs.registerOnSharedPreferenceChangeListener(prefsChanged)
        schedule()
    }

    override fun onListenerDisconnected() {
        sessions.removeOnActiveSessionsChangedListener(sessionsChanged)
        prefs.unregisterOnSharedPreferenceChangeListener(prefsChanged)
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
        val player = sessions.getActiveSessions(component)
            .firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val download = activeNotifications.orEmpty().firstOrNull {
            val extras = it.notification.extras
            it.packageName != packageName &&
                it.notification.category != Notification.CATEGORY_TRANSPORT &&
                extras.getInt(Notification.EXTRA_PROGRESS_MAX) > 0 &&
                extras.getInt(Notification.EXTRA_PROGRESS) < extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        }
        when {
            download != null -> showDownload(download)
            player != null -> showMedia(player)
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
        val filled = percent * 6 / 100
        val line = "━".repeat(filled) + "─".repeat(6 - filled)
        show(sbn.key, base(title).setShortCriticalText(line)
            .setContentText("$percent%")
            .setContentIntent(sbn.notification.contentIntent)
            .setStyle(NotificationCompat.ProgressStyle()
                .addProgressSegment(NotificationCompat.ProgressStyle.Segment(100))
                .setProgress(percent)))
    }

    private fun showMedia(player: MediaController) {
        val state = player.playbackState ?: return
        val passed = SystemClock.elapsedRealtime() - state.lastPositionUpdateTime
        val position = (state.position + (passed * state.playbackSpeed).toLong()).coerceAtLeast(0)
        val duration = player.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val title = player.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "تشغيل"
        val color = appColor(player.packageName)
        val time = DateUtils.formatElapsedTime(position / 1000)
        val builder = base(title)
            .setColor(color)
            .setContentIntent(player.sessionActivity)

        if (duration > 0) {
            val percent = (position * 100 / duration).toInt().coerceIn(0, 100)
            val filled = percent * 5 / 100
            builder.setShortCriticalText("━".repeat(filled) + "●" + "─".repeat(5 - filled))
                .setContentText("$time / ${DateUtils.formatElapsedTime(duration / 1000)}")
                .setStyle(NotificationCompat.ProgressStyle()
                    .addProgressSegment(NotificationCompat.ProgressStyle.Segment(100).setColor(color))
                    .setProgress(percent))
        } else {
            // Live streams have no length, so show the elapsed time
            builder.setShortCriticalText(time).setContentText(time)
        }
        show(player.packageName, builder)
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
