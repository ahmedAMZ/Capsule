package com.capsul.app

import android.content.Context
import android.net.Uri
import org.json.JSONObject

/** Saves the settings to a file and reads them back. The place is left out for privacy. */
object Backup {
    private val switches = listOf("enabled", "media", "call", "record", "downloads", "finished",
        "timer", "screen", "water", "prayer", "torch", "charging", "heat", "bar")
    private val numbers = listOf("prayerMethod", "prayerAsr", "prayerBefore", "adj0", "adj1", "adj2",
        "adj3", "adj4", "waterEvery", "breakEvery", "heatLimit", "torchA", "torchB", "sleepA", "sleepB")

    private fun prefs(context: Context) = context.getSharedPreferences("capsul", Context.MODE_PRIVATE)

    fun write(context: Context, uri: Uri) {
        val saved = prefs(context).all.filterKeys { it in switches || it in numbers }
        context.contentResolver.openOutputStream(uri, "wt")!!.use {
            it.write(JSONObject(saved).toString(2).toByteArray())
        }
    }

    // Reads everything first, so a damaged file changes nothing
    fun read(context: Context, uri: Uri) {
        val text = context.contentResolver.openInputStream(uri)!!.use { it.reader().readText() }
        val json = JSONObject(text)
        val editor = prefs(context).edit()
        var found = 0
        for (key in json.keys()) {
            when {
                key in switches -> editor.putBoolean(key, json.getBoolean(key))
                // Intervals must stay positive, prayer adjustments may be negative
                key in numbers -> editor.putInt(key, json.getInt(key).let {
                    if (key.startsWith("adj")) it.coerceIn(-15, 15)
                    else if (key == "prayerMethod") it.coerceIn(0, 4)
                    else it.coerceIn(1, 120)
                })
                else -> continue
            }
            found++
        }
        require(found > 0)
        editor.apply()
    }
}
