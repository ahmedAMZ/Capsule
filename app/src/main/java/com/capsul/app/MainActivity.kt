package com.capsul.app

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.textview.MaterialTextView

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
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(MaterialTextView(this).apply {
            text = "Capsul"
            textSize = 28f
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(PowerToggle(this),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)))
        column.addView(header)

        section(column, R.string.s_content) {
            option("downloads", R.string.s_downloads, "⬇ ▬▬▬───")
            option("media", R.string.s_media, "▶ ▬▬────")
            option("timer", R.string.s_timer, "⏱ 04:59")
            option("torch", R.string.s_torch, "")
            option("charging", R.string.s_charging, "⚡ 45m 18W")
        }
        section(column, R.string.s_functions) {
            option("controls", R.string.s_controls, "◀◀  ❚❚  ▶▶")
            option("mediaFirst", R.string.s_media_first, "▶ › ⬇", false)
        }
        column.label("", 8f)
        column.button(getString(R.string.s_settings)) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }
}
