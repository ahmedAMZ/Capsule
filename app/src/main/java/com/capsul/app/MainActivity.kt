package com.capsul.app

import android.Manifest
import android.content.Intent
import android.widget.Toast
import com.google.android.material.materialswitch.MaterialSwitch
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity

/** Content and functions: what the capsule shows. */
class MainActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences("capsul", MODE_PRIVATE) }
    private var prayer: MaterialSwitch? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!allGranted()) {
            startActivity(Intent(this, PermissionsActivity::class.java))
            finish()
            return
        }
        val column = screen()
        header(column, 0)

        section(column, R.string.s_cat_media, Accent.PINK) {
            option("media", R.drawable.ic_media, R.string.s_media, getString(R.string.s_d_media)).opens("media")
            option("call", R.drawable.ic_call, R.string.s_call, getString(R.string.s_d_call))
            option("record", R.drawable.ic_record, R.string.s_recording, getString(R.string.s_d_record))
        }
        section(column, R.string.s_cat_downloads, Accent.SKY) {
            option("downloads", R.drawable.ic_download, R.string.s_downloads, getString(R.string.s_d_downloads))
            option("finished", R.drawable.ic_download_done, R.string.s_finished, getString(R.string.s_d_finished))
        }
        section(column, R.string.s_cat_time, Accent.ORANGE) {
            option("timer", R.drawable.ic_timer, R.string.s_timer, getString(R.string.s_d_timer))
            option("screen", R.drawable.ic_screen, R.string.s_screen, getString(R.string.s_d_screen)).opens("screen")
            option("water", R.drawable.ic_water, R.string.s_water, getString(R.string.s_d_water)).opens("water")
            prayer = option("prayer", R.drawable.ic_prayer, R.string.s_prayer, getString(R.string.s_d_prayer), false).apply {
                opens("prayer")
                setOnCheckedChangeListener { _, on ->
                    prefs.edit().putBoolean("prayer", on).apply()
                    if (!on) return@setOnCheckedChangeListener
                    if (hasLocation()) findPlace()
                    else requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 2)
                }
            }
        }
        section(column, R.string.s_cat_device, Accent.YELLOW) {
            option("torch", R.drawable.ic_torch, R.string.s_torch, getString(R.string.s_d_torch)).opens("torch")
            option("charging", R.drawable.ic_charging, R.string.s_charging, getString(R.string.s_d_charging))
            option("heat", R.drawable.ic_heat, R.string.s_hot, getString(R.string.s_d_heat)).opens("heat")
        }
    }

    // The switch sits in its row; tapping the rest of the row opens that capsule's settings
    private fun MaterialSwitch.opens(key: String) = (parent as View).setOnClickListener {
        startActivity(Intent(this@MainActivity, CapsuleActivity::class.java).putExtra("key", key))
    }

    override fun onResume() {
        super.onResume()
        // Follows the user when they travel
        if (hasLocation()) findPlace()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != 2) return
        if (hasLocation()) findPlace() else noLocation()
    }

    private fun findPlace() = locate { found -> if (!found && prefs.getBoolean("prayer", false)) noLocation() }

    // Without a place there are no times, so the switch goes back off
    private fun noLocation() {
        prayer?.isChecked = false
        Toast.makeText(this, R.string.s_no_location, Toast.LENGTH_LONG).show()
    }
}
