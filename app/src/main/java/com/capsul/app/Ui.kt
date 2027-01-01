package com.capsul.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.Gravity
import com.google.android.material.tabs.TabLayout
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.app.NotificationManagerCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.textview.MaterialTextView

fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

fun Context.hasNotifications() = NotificationManagerCompat.from(this).areNotificationsEnabled()
fun Context.hasListener() = packageName in NotificationManagerCompat.getEnabledListenerPackages(this)
fun Context.hasLiveUpdates() = NotificationManagerCompat.from(this).canPostPromotedNotifications()
fun Context.allGranted() = hasNotifications() && hasListener() && hasLiveUpdates()

/** A scrolling column that stays clear of the system bars. */
fun Activity.screen(): LinearLayout {
    val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val scroll = ScrollView(this).apply { addView(column) }
    scroll.setOnApplyWindowInsetsListener { _, insets ->
        val bars = insets.getInsets(WindowInsets.Type.systemBars())
        column.setPadding(dp(20), bars.top + dp(16), dp(20), bars.bottom + dp(16))
        insets
    }
    setContentView(scroll)
    return column
}

fun LinearLayout.label(value: String, size: Float) = MaterialTextView(context).also {
    it.text = value
    it.textSize = size
    it.setPadding(0, context.dp(12), 0, context.dp(4))
    addView(it)
}

fun LinearLayout.button(value: String, action: () -> Unit) = MaterialButton(context).also {
    it.text = value
    it.setOnClickListener { action() }
    addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT))
}

fun Activity.section(column: LinearLayout, title: Int, rows: LinearLayout.() -> Unit) {
    column.label(getString(title), 14f)
    val content = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(8))
        rows()
    }
    column.addView(MaterialCardView(this).apply {
        radius = dp(24).toFloat()
        strokeWidth = 0
        addView(content)
    })
}

// A switch with a sample of the capsule under it
fun LinearLayout.option(key: String, title: Int, sample: String, default: Boolean = true) {
    val prefs = context.getSharedPreferences("capsul", Context.MODE_PRIVATE)
    addView(MaterialSwitch(context).apply {
        text = context.getString(title)
        textSize = 16f
        minHeight = context.dp(48)
        isChecked = prefs.getBoolean(key, default)
        setOnCheckedChangeListener { _, value -> prefs.edit().putBoolean(key, value).apply() }
    })
    addView(MaterialTextView(context).apply {
        text = sample
        textSize = 12f
        textDirection = View.TEXT_DIRECTION_LTR
        setTextColor(Color.WHITE)
        setPadding(context.dp(10), context.dp(3), context.dp(10), context.dp(3))
        if (key == "torch") setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_torch, 0, 0, 0)
        background = GradientDrawable().apply {
            setColor(0xFF303030.toInt())
            cornerRadius = context.dp(20).toFloat()
        }
    }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = context.dp(10) })
}

/** Title, power pill, and the two tabs side by side. */
fun Activity.header(column: LinearLayout, selected: Int) {
    val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    row.addView(MaterialTextView(this).apply {
        text = "Capsul"
        textSize = 28f
    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    row.addView(PowerToggle(this),
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)))
    column.addView(row)

    val screens = listOf(MainActivity::class.java, SettingsActivity::class.java)
    val tabs = TabLayout(this)
    listOf(R.string.s_content, R.string.s_settings).forEachIndexed { index, title ->
        tabs.addTab(tabs.newTab().setText(title), index == selected)
    }
    tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
        override fun onTabSelected(tab: TabLayout.Tab) {
            startActivity(Intent(this@header, screens[tab.position])
                .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
            finish()
        }

        override fun onTabUnselected(tab: TabLayout.Tab) {}
        override fun onTabReselected(tab: TabLayout.Tab) {}
    })
    column.addView(tabs)
}
