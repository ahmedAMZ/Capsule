package com.capsul.app

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.time.LocalDate
import java.util.Date

/** The settings of one kind of capsule, named by the "key" extra. */
class CapsuleActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences("capsul", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = screen()
        val key = intent.getStringExtra("key").orEmpty()
        val title = Kinds.names[if (key == "screen") "break" else key] ?: return finish()
        column.label(getString(title), 30f)
        when (key) {
            "water" -> section(column, R.string.s_reminders, Accent.PRIMARY) {
                number(R.drawable.ic_water, R.string.s_water_every, "waterEvery", 60,
                    listOf(30, 45, 60, 90, 120), R.string.s_minutes) { remove("waterAt") }
            }
            "screen" -> section(column, R.string.s_reminders, Accent.PRIMARY) {
                number(R.drawable.ic_break, R.string.s_break_every, "breakEvery", 30,
                    listOf(20, 30, 45, 60), R.string.s_minutes)
            }
            "heat" -> section(column, R.string.s_reminders, Accent.PRIMARY) {
                number(R.drawable.ic_heat, R.string.s_heat_limit, "heatLimit", 42,
                    listOf(38, 40, 42, 44, 46), R.string.s_degrees)
            }
            "torch" -> section(column, R.string.s_durations, Accent.PRIMARY) {
                val times = listOf(1, 2, 5, 10, 15, 30)
                number(R.drawable.ic_torch, R.string.s_torch_first, "torchA", 5, times, R.string.s_minutes)
                number(R.drawable.ic_torch, R.string.s_torch_second, "torchB", 10, times, R.string.s_minutes)
            }
            "media" -> section(column, R.string.s_durations, Accent.PRIMARY) {
                val times = listOf(5, 10, 15, 20, 30, 45, 60)
                number(R.drawable.ic_sleep, R.string.s_sleep_first, "sleepA", 15, times, R.string.s_minutes)
                number(R.drawable.ic_sleep, R.string.s_sleep_second, "sleepB", 30, times, R.string.s_minutes)
            }
            "prayer" -> section(column, R.string.s_prayer_settings, Accent.PRIMARY) {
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
                number(R.drawable.ic_timer, R.string.s_before, "prayerBefore", 30,
                    listOf(10, 15, 20, 30, 45, 60), R.string.s_minutes)
                link(R.drawable.ic_update, R.string.s_adjust) { adjust() }
                link(R.drawable.ic_info, R.string.s_today) { showToday() }
            }
        }
    }

    // A row showing a number, tapped to pick another one
    private fun LinearLayout.number(icon: Int, title: Int, key: String, default: Int,
                                    options: List<Int>, format: Int,
                                    also: SharedPreferences.Editor.() -> Unit = {}) {
        val current = prefs.getInt(key, default)
        link(icon, title, this@CapsuleActivity.getString(format, current)) {
            choose(title, options.map { this@CapsuleActivity.getString(format, it) },
                options.indexOf(current)) {
                prefs.edit().apply(also).apply()
                save(key, options[it])
            }
        }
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

    private fun save(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
        recreate()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
