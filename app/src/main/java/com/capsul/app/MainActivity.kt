package com.capsul.app

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.View
import com.google.android.material.card.MaterialCardView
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

        section(column, R.string.s_content) {
            option("downloads", R.string.s_downloads, "⬇ ━━●───")
            option("media", R.string.s_media, "▶ ━●────")
            option("mediaFirst", R.string.s_media_first, "▶ › ⬇", false)
            option("controls", R.string.s_controls, "⏮ ⏯ ⏭")
            option("timer", R.string.s_timer, "⏱ 04:59")
            option("torch", R.string.s_torch, "● 🔦")
            option("charging", R.string.s_charging, "⚡ 45m 18W")
        }
        section(column, R.string.s_look) {
            option("bar", R.string.s_bar, "━━●───  ↔  45%")
            option("icon", R.string.s_icon, "▶ ━●────")
            option("color", R.string.s_color, "🟥 ━━●───")
            button(getString(R.string.s_style)) { pickStyle() }
        }
        section(column, R.string.s_general) {
            button(getString(R.string.s_excluded)) { pickExcluded() }
            button(getString(R.string.s_language)) {
                startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:$packageName")))
            }
            button(getString(R.string.s_permissions)) {
                startActivity(Intent(this@MainActivity, PermissionsActivity::class.java))
            }
            button(getString(R.string.s_update)) { checkUpdate() }
        }
    }

    private fun section(column: LinearLayout, title: Int, rows: LinearLayout.() -> Unit) {
        column.label(getString(title), 14f)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            rows()
        }
        column.addView(MaterialCardView(this).apply {
            radius = dp(24).toFloat()
            strokeWidth = 0
            addView(content)
        })
    }

    // A switch with a sample of the capsule under it
    private fun LinearLayout.option(key: String, title: Int, sample: String, default: Boolean = true) {
        addView(MaterialSwitch(context).apply {
            text = getString(title)
            textSize = 16f
            minHeight = dp(48)
            isChecked = prefs.getBoolean(key, default)
            setOnCheckedChangeListener { _, value -> prefs.edit().putBoolean(key, value).apply() }
        })
        addView(MaterialTextView(context).apply {
            text = sample
            textSize = 12f
            textDirection = View.TEXT_DIRECTION_LTR
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(3), dp(10), dp(3))
            background = GradientDrawable().apply {
                setColor(0xFF303030.toInt())
                cornerRadius = dp(20).toFloat()
            }
        }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(10) })
    }

    private fun pickStyle() {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.s_style))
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
            .setTitle(getString(R.string.s_excluded))
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(),
                BooleanArray(apps.size) { apps[it].first in excluded }) { _, i, checked ->
                if (checked) excluded.add(apps[i].first) else excluded.remove(apps[i].first)
            }
            .setPositiveButton(getString(R.string.s_save)) { _, _ -> prefs.edit().putStringSet("excluded", excluded).apply() }
            .setNegativeButton(getString(R.string.s_cancel), null)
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
                result.onFailure { toast(getString(R.string.s_update_failed)) }
                result.onSuccess { url ->
                    if (url == null) toast(getString(R.string.s_latest))
                    else startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            }
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
