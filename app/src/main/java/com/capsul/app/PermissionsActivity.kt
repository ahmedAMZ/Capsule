package com.capsul.app

import android.Manifest
import android.content.Intent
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
        render()
    }

    private fun render() {
        val column = screen()
        column.label("أهلاً في Capsul", 30f)
        column.label("محتاجين 3 أذونات عشان الكبسولة تشتغل", 16f)

        fun step(title: String, why: String, granted: Boolean, grant: () -> Unit) {
            column.label(title, 20f)
            column.label(why, 14f)
            column.button(if (granted) "✓ تم" else "السماح", grant).isEnabled = !granted
        }

        step("الإشعارات", "لعرض الكبسولة", hasNotifications()) {
            if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != 0
            ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            else startActivity(appSettings(Settings.ACTION_APP_NOTIFICATION_SETTINGS))
        }
        step("قراءة الإشعارات", "لمعرفة تقدم التحميل ووقت التشغيل. لو الإذن رمادي: معلومات التطبيق ← ⋮ ← Allow restricted settings",
            hasListener()) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        step("Live Updates", "لظهور الكبسولة في شريط الإشعارات", hasLiveUpdates()) {
            startActivity(appSettings("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS"))
        }

        column.label("", 8f)
        column.button("متابعة") {
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            finish()
        }.isEnabled = allGranted()
    }

    private fun appSettings(action: String) =
        Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
}
