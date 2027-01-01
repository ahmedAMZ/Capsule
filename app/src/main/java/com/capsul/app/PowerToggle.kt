package com.capsul.app

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.RotateDrawable
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.R as M

/** On/Off pill: the power symbol turns and the colors fade when tapped. */
class PowerToggle(context: Context) : MaterialButton(context) {
    private val prefs = context.getSharedPreferences("capsul", Context.MODE_PRIVATE)
    private var on = prefs.getBoolean("enabled", true)
    private var fraction = if (on) 1f else 0f
    private var animator: ValueAnimator? = null
    private val dp = resources.displayMetrics.density

    init {
        // Lies on its side when off, stands upright when on
        icon = RotateDrawable().apply {
            drawable = ContextCompat.getDrawable(context, R.drawable.ic_power)
            fromDegrees = -90f
            toDegrees = 0f
        }
        iconGravity = ICON_GRAVITY_TEXT_START
        iconPadding = (6 * dp).toInt()
        iconSize = (18 * dp).toInt()
        textSize = 14f
        isAllCaps = false
        minWidth = (80 * dp).toInt()
        insetTop = 0
        insetBottom = 0
        render()
        setOnClickListener { switchPower() }
    }

    private fun switchPower() {
        on = !on
        prefs.edit().putBoolean("enabled", on).apply()

        animator?.cancel()
        animator = ValueAnimator.ofFloat(fraction, if (on) 1f else 0f).apply {
            duration = 300
            addUpdateListener {
                fraction = it.animatedValue as Float
                render()
            }
            start()
        }
    }

    private fun blend(off: Int, onColor: Int) = ArgbEvaluator().evaluate(
        fraction, MaterialColors.getColor(this, off), MaterialColors.getColor(this, onColor)) as Int

    private fun render() {
        val background = blend(M.attr.colorSurfaceContainerHighest, androidx.appcompat.R.attr.colorPrimary)
        val content = ColorStateList.valueOf(blend(M.attr.colorOnSurfaceVariant, M.attr.colorOnPrimary))
        backgroundTintList = ColorStateList.valueOf(background)
        setTextColor(content)
        iconTint = content
        cornerRadius = (22 * dp).toInt()
        icon?.level = (fraction * 10_000).toInt()
        text = context.getString(if (on) R.string.s_on else R.string.s_off)
    }
}
