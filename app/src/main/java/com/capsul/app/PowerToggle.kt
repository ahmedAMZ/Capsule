package com.capsul.app

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.view.animation.OvershootInterpolator
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.R as M

/** On/Off pill: morphs its corners and fades its colors when tapped. */
class PowerToggle(context: Context) : MaterialButton(context) {
    private val prefs = context.getSharedPreferences("capsul", Context.MODE_PRIVATE)
    private var on = prefs.getBoolean("enabled", true)
    private var fraction = if (on) 1f else 0f
    private var animator: ValueAnimator? = null
    private val dp = resources.displayMetrics.density

    init {
        setIconResource(R.drawable.ic_power)
        iconGravity = ICON_GRAVITY_TEXT_START
        iconPadding = (6 * dp).toInt()
        iconSize = (18 * dp).toInt()
        textSize = 14f
        isAllCaps = false
        minWidth = (84 * dp).toInt()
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
            duration = 350
            addUpdateListener {
                fraction = it.animatedValue as Float
                render()
            }
            start()
        }

        // Squeeze, then spring back
        scaleX = 0.88f
        scaleY = 0.88f
        animate().scaleX(1f).scaleY(1f).setDuration(400)
            .setInterpolator(OvershootInterpolator(3f)).start()
    }

    private fun blend(off: Int, onColor: Int) = ArgbEvaluator().evaluate(
        fraction, MaterialColors.getColor(this, off), MaterialColors.getColor(this, onColor)) as Int

    private fun render() {
        val background = blend(M.attr.colorSurfaceContainerHighest, androidx.appcompat.R.attr.colorPrimary)
        val content = ColorStateList.valueOf(blend(M.attr.colorOnSurfaceVariant, M.attr.colorOnPrimary))
        backgroundTintList = ColorStateList.valueOf(background)
        setTextColor(content)
        iconTint = content
        // Off: rounded square corners. On: full pill.
        cornerRadius = ((10 + 10 * fraction) * dp).toInt()
        text = context.getString(if (on) R.string.s_on else R.string.s_off)
    }
}
