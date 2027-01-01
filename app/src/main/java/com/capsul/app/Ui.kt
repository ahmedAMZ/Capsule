package com.capsul.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.Gravity
import com.google.android.material.tabs.TabLayout
import android.graphics.drawable.GradientDrawable
import android.view.View
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import android.view.WindowInsets
import android.graphics.Typeface
import com.google.android.material.color.MaterialColors
import com.google.android.material.R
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

private fun View.tone(attr: Int) = MaterialColors.getColor(this, attr)

private fun LinearLayout.card(rows: LinearLayout.() -> Unit) {
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(16), context.dp(6), context.dp(16), context.dp(6))
        rows()
    }
    addView(MaterialCardView(context).apply {
        radius = context.dp(28).toFloat()
        strokeWidth = 0
        setCardBackgroundColor(tone(R.attr.colorSurfaceContainer))
        addView(content)
    }, LinearLayout.LayoutParams(-1, -2))
}

fun Activity.section(column: LinearLayout, title: Int, rows: LinearLayout.() -> Unit) {
    column.label(getString(title), 15f).apply {
        setTextColor(tone(androidx.appcompat.R.attr.colorPrimary))
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(8), dp(20), dp(8), dp(8))
    }
    column.card(rows)
}

// One line of a card: a capsule-shaped badge, the text, then whatever ends the row
private fun LinearLayout.row(icon: String, title: String, sample: String?, end: View): LinearLayout {
    val row = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(68)
    }
    row.addView(MaterialTextView(context).apply {
        text = icon
        textSize = 16f
        gravity = Gravity.CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        background = GradientDrawable().apply {
            setColor(tone(R.attr.colorSecondaryContainer))
            cornerRadius = context.dp(18).toFloat()
        }
    }, LinearLayout.LayoutParams(context.dp(48), context.dp(36)))
    val words = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(14), context.dp(8), context.dp(12), context.dp(8))
    }
    words.addView(MaterialTextView(context).apply {
        text = title
        textSize = 16f
    })
    if (sample != null) words.addView(MaterialTextView(context).apply {
        text = sample
        textSize = 13f
        textDirection = View.TEXT_DIRECTION_LTR
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        setTextColor(tone(R.attr.colorOnSurfaceVariant))
    })
    row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
    row.addView(end)
    addView(row, LinearLayout.LayoutParams(-1, -2))
    return row
}

// A switch row; tapping anywhere on it flips the switch
fun LinearLayout.option(key: String, icon: String, title: Int, sample: String) {
    val prefs = context.getSharedPreferences("capsul", Context.MODE_PRIVATE)
    val toggle = MaterialSwitch(context).apply {
        contentDescription = context.getString(title)
        isChecked = prefs.getBoolean(key, true)
        setOnCheckedChangeListener { _, value -> prefs.edit().putBoolean(key, value).apply() }
    }
    row(icon, context.getString(title), sample, toggle).setOnClickListener { toggle.toggle() }
}

// A row that opens something
fun LinearLayout.link(icon: String, title: Int, action: () -> Unit) {
    val arrow = MaterialTextView(context).apply {
        text = "›"
        textSize = 24f
    }
    row(icon, context.getString(title), null, arrow).setOnClickListener { action() }
}

/** A permission card with its button. */
fun LinearLayout.step(title: String, why: String, button: String, granted: Boolean, grant: () -> Unit) {
    card {
        label(title, 18f)
        label(why, 14f).setTextColor(tone(R.attr.colorOnSurfaceVariant))
        button(button, grant).isEnabled = !granted
    }
    (getChildAt(childCount - 1).layoutParams as LinearLayout.LayoutParams).topMargin = context.dp(12)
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
    listOf(com.capsul.app.R.string.s_content, com.capsul.app.R.string.s_settings).forEachIndexed { index, title ->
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
