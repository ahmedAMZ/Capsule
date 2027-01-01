package com.capsul.app

import android.content.Intent
import android.provider.Settings
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject
import java.net.URL
import kotlin.concurrent.thread

class SettingsActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences("capsul", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = screen()
        header(column, 1)
        section(column, R.string.s_look, Accent.PRIMARY) {
            option("bar", R.drawable.ic_bar, R.string.s_bar, "▆▆┃▂▂▂  ↔  45%")
            option("icon", R.drawable.ic_apps, R.string.s_icon, "▆┃▂▂▂▂")
        }
        section(column, R.string.s_apps, Accent.SECONDARY) {
            link(R.drawable.ic_block, R.string.s_excluded) { pickExcluded() }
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
