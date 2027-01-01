package com.capsul.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.appcompat.app.AppCompatActivity

class PermissionsActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        // Refused for good: Android shows no dialog anymore, so open the app's page
        if (code == 2 && results.isNotEmpty() && !hasLocation() &&
            !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION)
        ) startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")))
        render()
    }

    private fun render() {
        val column = screen()
        column.label(getString(R.string.s_welcome), 30f)
        column.label(getString(R.string.s_need), 16f)

        fun step(icon: Int, title: String, why: String, granted: Boolean, grant: () -> Unit) {
            column.step(icon, title, why, getString(if (granted) R.string.s_done else R.string.s_allow), granted, grant)
        }

        step(R.drawable.ic_notifications, getString(R.string.s_notifications), getString(R.string.s_notifications_why), hasNotifications()) {
            if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != 0
            ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            else startActivity(appSettings(Settings.ACTION_APP_NOTIFICATION_SETTINGS))
        }
        step(R.drawable.ic_reading, getString(R.string.s_reading), getString(R.string.s_reading_why),
            hasListener()) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        step(R.drawable.ic_live, "Live Updates", getString(R.string.s_live_why), hasLiveUpdates()) {
            startActivity(appSettings("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS"))
        }

        step(R.drawable.ic_location, getString(R.string.s_location), getString(R.string.s_location_why),
            hasLocation()) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 2)
        }

        column.label("", 8f)
        column.button(getString(R.string.s_next_step)) {
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            finish()
        }.isEnabled = allGranted()
    }

    private fun appSettings(action: String) =
        Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
}
