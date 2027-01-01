package com.capsul.app

import android.content.Intent
import android.provider.Settings
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.time.LocalDate
import java.util.Date
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.net.URL
import kotlin.concurrent.thread

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = screen()
        header(column, 1)
        section(column, R.string.s_look, Accent.PRIMARY) {
            option("bar", R.drawable.ic_bar, R.string.s_bar, "━━●───  ↔  45%")
            link(R.drawable.ic_test, R.string.s_test) {
                if (getSharedPreferences("capsul", MODE_PRIVATE).getBoolean("enabled", true))
                    sendBroadcast(Intent("test").setPackage(packageName))
                else toast(getString(R.string.s_test_off))
            }
        }
        section(column, R.string.s_prayer_settings, Accent.SECONDARY) {
            val methods = listOf(R.string.s_egypt, R.string.s_makkah, R.string.s_mwl,
                R.string.s_karachi, R.string.s_isna).map { getString(it) }
            val method = prefs.getInt("prayerMethod", 0)
            link(R.drawable.ic_prayer, R.string.s_method, methods[method]) {
                choose(R.string.s_method, methods, method) { save("prayerMethod", it) }
            }
            val madhhabs = listOf(getString(R.string.s_asr_standard), getString(R.string.s_asr_hanafi))
            val asr = prefs.getInt("prayerAsr", 1) - 1
            link(R.drawable.ic_bar, R.string.s_asr_method, madhhabs[asr]) {
                choose(R.string.s_asr_method, madhhabs, asr) { save("prayerAsr", it + 1) }
            }
            val minutes = listOf(10, 15, 20, 30, 45, 60)
            val before = prefs.getInt("prayerBefore", 30)
            link(R.drawable.ic_timer, R.string.s_before, getString(R.string.s_minutes, before)) {
                choose(R.string.s_before, minutes.map { getString(R.string.s_minutes, it) },
                    minutes.indexOf(before)) { save("prayerBefore", minutes[it]) }
            }
            link(R.drawable.ic_update, R.string.s_adjust) { adjust() }
            link(R.drawable.ic_info, R.string.s_today) { showToday() }
        }
        section(column, R.string.s_general, Accent.TERTIARY) {
            link(R.drawable.ic_language, R.string.s_language) {
                startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:$packageName")))
            }
            link(R.drawable.ic_key, R.string.s_permissions) {
                startActivity(Intent(this@SettingsActivity, PermissionsActivity::class.java))
            }
        }
        section(column, R.string.s_updates, Accent.PRIMARY) {
            info(R.drawable.ic_info, "Capsul ${BuildConfig.VERSION_NAME}")
            link(R.drawable.ic_update, R.string.s_update) { checkUpdate() }
        }
    }

    private val prefs by lazy { getSharedPreferences("capsul", MODE_PRIVATE) }

    private fun save(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
        recreate()
    }

    private fun choose(title: Int, items: List<String>, selected: Int, pick: (Int) -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setSingleChoiceItems(items.toTypedArray(), selected) { dialog, i ->
                dialog.dismiss()
                pick(i)
            }
            .show()
    }

    // Minutes added to or taken from one prayer, to match the local mosque
    private fun adjust() {
        val names = Prayer.names.mapIndexed { i, name ->
            "${getString(name)}  (\u200E%+d)".format(prefs.getInt("adj$i", 0))
        }
        choose(R.string.s_adjust, names, -1) { prayer ->
            val offsets = (-15..15).toList()
            choose(Prayer.names[prayer], offsets.map { "\u200E%+d".format(it) },
                offsets.indexOf(prefs.getInt("adj$prayer", 0))) { save("adj$prayer", offsets[it]) }
        }
    }

    private fun showToday(): Unit {
        // No place saved yet: find it first, then show the times
        if (!prefs.contains("lat")) return locate { found ->
            if (isDestroyed) return@locate
            if (found) showToday()
            else {
                toast(getString(R.string.s_no_location))
                if (hasLocation()) startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                else startActivity(Intent(this, PermissionsActivity::class.java))
            }
        }
        val clock = DateFormat.getTimeFormat(this)
        val times = Prayer.day(LocalDate.now().toEpochDay(), prefs)
            .joinToString("\n") { "${getString(it.first)}:  ${clock.format(Date(it.second))}" }
        MaterialAlertDialogBuilder(this).setTitle(R.string.s_today).setMessage(times)
            .setPositiveButton(R.string.s_ok, null).show()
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
