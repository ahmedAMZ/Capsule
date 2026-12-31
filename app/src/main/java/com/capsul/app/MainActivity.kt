package com.capsul.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val start = Button(this).apply {
            text = "شغّل الكبسولة"
            setOnClickListener { startCapsule() }
        }
        setContentView(LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(start)
        })
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun startCapsule() {
        val manager = NotificationManagerCompat.from(this)
        if (!manager.areNotificationsEnabled()) {
            toast("فعّل الإشعارات الأول")
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            return
        }
        if (!manager.canPostPromotedNotifications()) {
            toast("فعّل Live Updates للتطبيق")
            startActivity(Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS")
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            return
        }
        startForegroundService(Intent(this, CapsuleService::class.java))
        toast("ارجع للشاشة الرئيسية وشوف شريط الإشعارات")
    }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
