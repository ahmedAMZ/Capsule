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

        section(column, R.string.s_content) {
            option("downloads", R.string.s_downloads, "⬇ ━━┃───")
            option("finished", R.string.s_finished, "✓")
            option("media", R.string.s_media, "▶ ━┃────")
            option("timer", R.string.s_timer, "⏱ 04:59")
            option("torch", R.string.s_torch, "")
            option("charging", R.string.s_charging, "⚡ 45m 18W")
            option("heat", R.string.s_hot, "🌡 43°C")
            option("screen", R.string.s_screen, "📱 24m")
            option("water", R.string.s_water, "💧")
            option("sleep", R.string.s_sleep, "⏾ 15m › 30m")
        }
    }
}
