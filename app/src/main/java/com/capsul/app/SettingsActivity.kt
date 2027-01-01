package com.capsul.app

import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.Settings
import android.net.Uri
import android.os.Bundle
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
        section(column, R.string.s_backup, Accent.SECONDARY) {
            link(R.drawable.ic_download, R.string.s_export) { exporter.launch("capsul-settings.json") }
            link(R.drawable.ic_update, R.string.s_import) { importer.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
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

    private val exporter = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) toast(getString(
            if (runCatching { Backup.write(this, uri) }.isSuccess) R.string.s_saved else R.string.s_failed))
    }

    private val importer = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val restored = runCatching { Backup.read(this, uri) }.isSuccess
        toast(getString(if (restored) R.string.s_restored else R.string.s_failed))
        if (restored) recreate()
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
