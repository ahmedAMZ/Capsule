package com.capsul.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.widget.Toast
import com.google.android.material.materialswitch.MaterialSwitch
import android.os.Bundle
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

        section(column, R.string.s_cat_media, Accent.PRIMARY) {
            option("media", R.drawable.ic_media, R.string.s_media, "━●────")
            option("call", R.drawable.ic_call, R.string.s_call, "05:12")
            option("record", R.drawable.ic_record, R.string.s_recording, "00:48")
            option("sleep", R.drawable.ic_sleep, R.string.s_sleep, "15m › 30m")
        }
        section(column, R.string.s_cat_downloads, Accent.SECONDARY) {
            option("downloads", R.drawable.ic_download, R.string.s_downloads, "━━●───")
            option("finished", R.drawable.ic_download_done, R.string.s_finished, null)
        }
        section(column, R.string.s_cat_time, Accent.TERTIARY) {
            option("timer", R.drawable.ic_timer, R.string.s_timer, "04:59")
            option("screen", R.drawable.ic_screen, R.string.s_screen, "30m")
            option("water", R.drawable.ic_water, R.string.s_water, "1h › 2h")
            prayer = option("prayer", R.drawable.ic_prayer, R.string.s_prayer, "29:59", false).apply {
                setOnCheckedChangeListener { _, on ->
                    prefs.edit().putBoolean("prayer", on).apply()
                    if (!on) return@setOnCheckedChangeListener
                    if (canLocate()) locate()
                    else requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 2)
                }
            }
        }
        section(column, R.string.s_cat_device, Accent.PRIMARY) {
            option("torch", R.drawable.ic_torch, R.string.s_torch, getString(R.string.s_torch_on))
            option("charging", R.drawable.ic_charging, R.string.s_charging, "45m 18W")
            option("heat", R.drawable.ic_heat, R.string.s_hot, "43°C")
        }
    }

    override fun onResume() {
        super.onResume()
        // Follows the user when they travel
        if (prefs.getBoolean("prayer", false) && canLocate()) locate()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != 2) return
        if (canLocate()) locate() else noLocation()
    }

    private fun canLocate() = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

    private fun locate() {
        getSystemService(LocationManager::class.java)
            .getCurrentLocation(LocationManager.FUSED_PROVIDER, null, mainExecutor) { place ->
                if (place != null) prefs.edit().putFloat("lat", place.latitude.toFloat())
                    .putFloat("lon", place.longitude.toFloat()).apply()
                else if (!prefs.contains("lat")) noLocation()
            }
    }

    // Without a place there are no times, so the switch goes back off
    private fun noLocation() {
        prayer?.isChecked = false
        Toast.makeText(this, R.string.s_no_location, Toast.LENGTH_LONG).show()
    }
}
