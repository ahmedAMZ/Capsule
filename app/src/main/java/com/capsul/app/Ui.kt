package com.capsul.app

import android.app.Activity
import android.content.Context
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
