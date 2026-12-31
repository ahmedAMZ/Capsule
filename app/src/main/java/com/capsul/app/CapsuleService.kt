package com.capsul.app

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

class CapsuleService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var progress = 0

    private val tick = object : Runnable {
        override fun run() {
            progress++
            if (progress > 100) {
                stopSelf()
                return
            }
            show()
            handler.postDelayed(this, 500)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName("Capsul")
                .setSound(null, null)
                .build()
        )
        handler.removeCallbacks(tick)
        progress = 0
        startForeground(1, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        handler.post(tick)
        return START_NOT_STICKY
    }

    private fun build(): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("تحميل تجريبي")
            .setContentText("$progress%")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText("$progress%")
            .setStyle(NotificationCompat.ProgressStyle()
                .addProgressSegment(NotificationCompat.ProgressStyle.Segment(100))
                .setProgress(progress))
            .build()

    // startForeground with the same id updates the notification
    private fun show() =
        startForeground(1, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        const val CHANNEL = "capsule"
    }
}
