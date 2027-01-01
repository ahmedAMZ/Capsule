package com.capsul.app

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

/** Content and functions: what the capsule shows. */
class MainActivity : AppCompatActivity() {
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
            option("media", R.drawable.ic_media, R.string.s_media, "━┃────")
            option("sleep", R.drawable.ic_sleep, R.string.s_sleep, "15m › 30m")
        }
        section(column, R.string.s_cat_downloads, Accent.SECONDARY) {
            option("downloads", R.drawable.ic_download, R.string.s_downloads, "━━┃───")
            option("finished", R.drawable.ic_download_done, R.string.s_finished, null)
        }
        section(column, R.string.s_cat_time, Accent.TERTIARY) {
            option("timer", R.drawable.ic_timer, R.string.s_timer, "04:59")
            option("screen", R.drawable.ic_screen, R.string.s_screen, "24m")
            option("water", R.drawable.ic_water, R.string.s_water, "1h › 2h")
        }
        section(column, R.string.s_cat_device, Accent.PRIMARY) {
            option("torch", R.drawable.ic_torch, R.string.s_torch, getString(R.string.s_torch_on))
            option("charging", R.drawable.ic_charging, R.string.s_charging, "45m 18W")
            option("heat", R.drawable.ic_heat, R.string.s_hot, "43°C")
        }
    }
}
