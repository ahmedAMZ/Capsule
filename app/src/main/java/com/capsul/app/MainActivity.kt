package com.capsul.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textview.MaterialTextView
import org.json.JSONObject
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences("capsul", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!allGranted()) {
            startActivity(Intent(this, PermissionsActivity::class.java))
            finish()
            return
        }
        val column = screen()
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(MaterialTextView(this).apply {
            text = "Capsul"
            textSize = 28f
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(PowerToggle(this),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)))
        column.addView(header)

        fun option(title: String, key: String, default: Boolean = true) {
            column.addView(MaterialSwitch(this).apply {
                text = title
                textSize = 16f
                minHeight = dp(56)
                isChecked = prefs.getBoolean(key, default)
                setOnCheckedChangeListener { _, value -> prefs.edit().putBoolean(key, value).apply() }
            })
        }
        column.label("المحتوى", 14f)
        option("تقدم التحميلات", "downloads")
        option("الموسيقى والفيديو", "media")
        option("الأولوية للميديا على التحميل", "mediaFirst", false)
        option("أزرار التحكم في الميديا", "controls")
        option("الكشاف", "torch")
        option("الشحن", "charging")
        column.label("الشكل", 14f)
        option("شريط تقدم بدل الأرقام", "bar")
        option("أيقونة التطبيق المشغّل", "icon")
        option("تلوين الشريط بلون التطبيق", "color")
        column.label("", 8f)
        column.button("بدء مؤقت") { pickTimer() }
        column.button("شكل الشريط") { pickStyle() }
        column.button("استثناء تطبيقات") { pickExcluded() }
        column.button("الأذونات") { startActivity(Intent(this, PermissionsActivity::class.java)) }
        column.button("البحث عن تحديث") { checkUpdate() }
    }

    private fun pickTimer() {
        val minutes = listOf(1, 5, 10, 15, 30, 60)
        MaterialAlertDialogBuilder(this)
            .setTitle("مدة المؤقت")
            .setItems(minutes.map { "$it دقيقة" }.toTypedArray()) { _, i ->
                prefs.edit().putLong("timerEnd", System.currentTimeMillis() + minutes[i] * 60_000L).apply()
            }
            .show()
    }

    private fun pickStyle() {
        MaterialAlertDialogBuilder(this)
            .setTitle("شكل الشريط")
            .setSingleChoiceItems(arrayOf("━━●───", "▰▰▰▱▱▱", "●●●○○○"), prefs.getInt("style", 0)) { dialog, i ->
                prefs.edit().putInt("style", i).apply()
                dialog.dismiss()
            }
            .show()
    }

    private fun pickExcluded() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        val excluded = prefs.getStringSet("excluded", emptySet()).orEmpty().toMutableSet()
        MaterialAlertDialogBuilder(this)
            .setTitle("تطبيقات لا تظهر في الكبسولة")
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(),
                BooleanArray(apps.size) { apps[it].first in excluded }) { _, i, checked ->
                if (checked) excluded.add(apps[i].first) else excluded.remove(apps[i].first)
            }
            .setPositiveButton("حفظ") { _, _ -> prefs.edit().putStringSet("excluded", excluded).apply() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun checkUpdate() {
        thread {
            val result = runCatching {
                val release = JSONObject(URL(
                    "https://api.github.com/repos/${BuildConfig.REPO}/releases/latest").readText())
                val latest = release.getString("tag_name").removePrefix("v").toInt()
                if (latest <= BuildConfig.VERSION_CODE) null
                else release.getJSONArray("assets").getJSONObject(0).getString("browser_download_url")
            }
            runOnUiThread {
                result.onFailure { toast("تعذر البحث عن تحديث") }
                result.onSuccess { url ->
                    if (url == null) toast("أنت على أحدث إصدار")
                    else startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            }
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
