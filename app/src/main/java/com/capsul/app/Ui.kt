package com.capsul.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.view.Gravity
import com.google.android.material.tabs.TabLayout
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.content.res.ColorStateList
import android.widget.ImageView
import androidx.appcompat.content.res.AppCompatResources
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
fun Context.hasLocation() = checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
    android.content.pm.PackageManager.PERMISSION_GRANTED
fun Context.allGranted() = hasNotifications() && hasListener() && hasLiveUpdates() && hasLocation()

/** A scrolling column that stays clear of the system bars. */
fun Activity.screen(): LinearLayout {
    val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val scroll = ScrollView(this).apply { addView(column) }
    scroll.setBackgroundColor(MaterialColors.getColor(scroll, R.attr.colorSurfaceContainer))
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

// A Material Symbol in a round tonal badge, as in Android 16 Settings
private fun View.badge(icon: Int, container: Int, content: Int) = ImageView(context).apply {
    setImageResource(icon)
    imageTintList = ColorStateList.valueOf(content)
    scaleType = ImageView.ScaleType.CENTER_INSIDE
    setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    background = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(container)
    }
}

/** The badge colors of Android 16 Settings: a pastel circle with a deep icon. */
enum class Accent(val container: Int, val content: Int) {
    PINK(0xFFFFD8EF.toInt(), 0xFF8C0053.toInt()),
    SKY(0xFFC2E7FF.toInt(), 0xFF004A77.toInt()),
    BLUE(0xFFD3E3FD.toInt(), 0xFF0842A0.toInt()),
    ORANGE(0xFFFFDCC3.toInt(), 0xFF753403.toInt()),
    YELLOW(0xFFFFE08A.toInt(), 0xFF584400.toInt())
}

// Android 16 groups: one surface per row, large corners outside, small ones inside
private fun LinearLayout.segment() {
    val big = context.dp(24).toFloat()
    val small = context.dp(4).toFloat()
    for (i in 0 until childCount) {
        val row = getChildAt(i)
        val top = if (i == 0) big else small
        val bottom = if (i == childCount - 1) big else small
        val shape = GradientDrawable().apply {
            setColor(tone(R.attr.colorSurfaceBright))
            cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
        }
        row.background = RippleDrawable(
            ColorStateList.valueOf(tone(androidx.appcompat.R.attr.colorControlHighlight)), shape, null)
        if (i > 0) (row.layoutParams as LinearLayout.LayoutParams).topMargin = context.dp(2)
    }
}

fun Activity.section(column: LinearLayout, title: Int, accent: Accent, rows: LinearLayout.() -> Unit) {
    column.label(getString(title), 14f).apply {
        setTextColor(tone(androidx.appcompat.R.attr.colorPrimary))
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(8), dp(20), dp(8), dp(8))
    }
    val group = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        tag = accent
        rows()
        segment()
    }
    column.addView(group, LinearLayout.LayoutParams(-1, -2))
}

// One line of a group: the badge, the text, then whatever ends the row
private fun LinearLayout.row(icon: Int, title: String, sample: String?, end: View?): LinearLayout {
    val accent = tag as Accent
    val row = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(72)
        setPadding(context.dp(16), 0, context.dp(16), 0)
    }
    row.addView(badge(icon, accent.container, accent.content),
        LinearLayout.LayoutParams(context.dp(40), context.dp(40)))
    val words = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(16), context.dp(10), context.dp(12), context.dp(10))
    }
    words.addView(MaterialTextView(context).apply {
        text = title
        textSize = 16f
    })
    if (sample != null) words.addView(MaterialTextView(context).apply {
        text = sample
        textSize = 13f
        textDirection = View.TEXT_DIRECTION_LOCALE
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        setTextColor(tone(R.attr.colorOnSurfaceVariant))
    })
    row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
    if (end != null) row.addView(end)
    addView(row, LinearLayout.LayoutParams(-1, -2))
    return row
}

// A switch row; tapping anywhere on it flips the switch
fun LinearLayout.option(key: String, icon: Int, title: Int, sample: String?, default: Boolean = true): MaterialSwitch {
    val prefs = context.getSharedPreferences("capsul", Context.MODE_PRIVATE)
    val toggle = MaterialSwitch(context).apply {
        contentDescription = context.getString(title)
        // Check mark on the thumb when on, cross when off
        thumbIconDrawable = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_checked),
                AppCompatResources.getDrawable(context, com.capsul.app.R.drawable.ic_check))
            addState(intArrayOf(),
                AppCompatResources.getDrawable(context, com.capsul.app.R.drawable.ic_close))
        }
        isChecked = prefs.getBoolean(key, default)
        setOnCheckedChangeListener { _, value -> prefs.edit().putBoolean(key, value).apply() }
    }
    row(icon, context.getString(title), sample, toggle).setOnClickListener { toggle.toggle() }
    return toggle
}

// A row that opens something
fun LinearLayout.link(icon: Int, title: Int, sample: String? = null, action: () -> Unit) {
    row(icon, context.getString(title), sample, null).setOnClickListener { action() }
}

// A row that only shows information
fun LinearLayout.info(icon: Int, title: String) {
    row(icon, title, null, null)
}

/** A permission card with its button. */
fun LinearLayout.step(icon: Int, title: String, why: String, button: String, granted: Boolean, grant: () -> Unit) {
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(16), context.dp(16), context.dp(16), context.dp(10))
    }
    content.addView(badge(icon, Accent.BLUE.container, Accent.BLUE.content),
        LinearLayout.LayoutParams(context.dp(40), context.dp(40)))
    content.label(title, 18f)
    content.label(why, 14f).setTextColor(tone(R.attr.colorOnSurfaceVariant))
    content.button(button, grant).apply {
        isEnabled = !granted
        if (granted) setIconResource(com.capsul.app.R.drawable.ic_check)
        iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
    }
    addView(MaterialCardView(context).apply {
        radius = context.dp(24).toFloat()
        strokeWidth = 0
        setCardBackgroundColor(tone(R.attr.colorSurfaceBright))
        addView(content)
    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(12) })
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
    tabs.setBackgroundColor(android.graphics.Color.TRANSPARENT)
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

/** Saves where the phone is for the prayer times, then says whether a place is known. */
fun Context.locate(done: (Boolean) -> Unit) {
    val prefs = getSharedPreferences("capsul", Context.MODE_PRIVATE)
    if (!hasLocation()) return done(false)
    val manager = getSystemService(LocationManager::class.java)
    manager.getCurrentLocation(LocationManager.FUSED_PROVIDER, null, mainExecutor) { current ->
        // With no fresh fix, the last place any provider saw is close enough
        val place = current ?: manager.getProviders(true)
            .firstNotNullOfOrNull { manager.getLastKnownLocation(it) }
        if (place != null) prefs.edit().putFloat("lat", place.latitude.toFloat())
            .putFloat("lon", place.longitude.toFloat()).apply()
        done(prefs.contains("lat"))
    }
}
