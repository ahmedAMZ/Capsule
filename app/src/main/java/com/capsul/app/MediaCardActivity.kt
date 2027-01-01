package com.capsul.app

import android.content.ComponentName
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.slider.Slider

/** The floating player opened from the capsule card. */
class MediaCardActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaController? = null
    private var dragging = false

    private lateinit var art: ImageView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var elapsed: TextView
    private lateinit var total: TextView
    private lateinit var play: ImageButton
    private lateinit var slider: Slider

    private val tick = object : Runnable {
        override fun run() {
            update()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        art = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF3D6B64.toInt())
            }
            clipToOutline = true
            setOnClickListener { player?.sessionActivity?.send(); finish() }
        }
        title = text(20f, Color.WHITE).apply { gravity = Gravity.CENTER }
        artist = text(14f, MINT).apply { gravity = Gravity.CENTER }
        elapsed = text(12f, MINT)
        total = text(12f, MINT).apply { gravity = Gravity.END }

        slider = Slider(this).apply {
            labelBehavior = com.google.android.material.slider.LabelFormatter.LABEL_GONE
            trackActiveTintList = ColorStateList.valueOf(MINT)
            trackInactiveTintList = ColorStateList.valueOf(0x449DD5CB)
            thumbTintList = ColorStateList.valueOf(MINT)
            // Like the app icon: one rounded line with a round knob
            trackHeight = dp(6)
            thumbWidth = dp(12)
            thumbHeight = dp(12)
            thumbTrackGapSize = 0
            trackStopIndicatorSize = 0
            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) {
                    dragging = true
                }

                override fun onStopTrackingTouch(slider: Slider) {
                    dragging = false
                    val duration = player?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
                    player?.transportControls?.seekTo((slider.value * duration).toLong())
                }
            })
        }

        play = control(R.drawable.ic_play, 64) {
            val controls = player?.transportControls
            if (player?.playbackState?.state == PlaybackState.STATE_PLAYING) controls?.pause()
            else controls?.play()
        }
        // The three buttons sit inside a mint capsule
        val buttons = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(8), dp(20), dp(8))
            background = GradientDrawable().apply {
                setColor(MINT)
                cornerRadius = dp(40).toFloat()
            }
            addView(control(R.drawable.ic_prev, 48) { player?.transportControls?.skipToPrevious() })
            addView(play, LinearLayout.LayoutParams(dp(64), dp(64)).apply {
                marginStart = dp(24)
                marginEnd = dp(24)
            })
            addView(control(R.drawable.ic_next, 48) { player?.transportControls?.skipToNext() })
        }

        val times = LinearLayout(this).apply {
            addView(elapsed, LinearLayout.LayoutParams(0, -2, 1f))
            addView(total, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(22), dp(22), dp(22), dp(22))
            background = GradientDrawable().apply {
                setColor(DARK)
                cornerRadius = dp(32).toFloat()
            }
            addView(art, LinearLayout.LayoutParams(dp(132), dp(132)).apply { bottomMargin = dp(12) })
            addView(title, LinearLayout.LayoutParams(-1, -2))
            addView(artist, LinearLayout.LayoutParams(-1, -2))
            addView(slider, LinearLayout.LayoutParams(-1, -2))
            addView(times, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
            addView(buttons, LinearLayout.LayoutParams(-2, -2))
        }
        setContentView(card, FrameLayout.LayoutParams(-1, dp(420)))
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setGravity(Gravity.TOP)
        window.setLayout(resources.displayMetrics.widthPixels - dp(24), dp(420))
        window.attributes = window.attributes.apply { y = dp(48) }
    }

    override fun onResume() {
        super.onResume()
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    private fun update() {
        val sessions = runCatching {
            getSystemService(MediaSessionManager::class.java)
                .getActiveSessions(ComponentName(this, CapsuleListener::class.java))
        }.getOrDefault(emptyList())
        val current = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: sessions.firstOrNull { it.packageName == player?.packageName }
            ?: sessions.firstOrNull()
        player = current
        val metadata = current?.metadata
        val state = current?.playbackState
        if (current == null || metadata == null || state == null) {
            finish()
            return
        }

        title.text = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
        artist.text = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
        art.setImageBitmap(metadata.art())
        val playing = state.state == PlaybackState.STATE_PLAYING
        play.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)

        val moved = if (playing)
            ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong() else 0L
        val duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val position = (state.position + moved).coerceAtLeast(0)
        slider.visibility = if (duration > 0) View.VISIBLE else View.INVISIBLE
        if (!dragging && duration > 0) slider.value = (position.toFloat() / duration).coerceIn(0f, 1f)
        elapsed.text = DateUtils.formatElapsedTime(position / 1000)
        total.text = if (duration > 0) DateUtils.formatElapsedTime(duration / 1000) else ""
    }

    private fun text(size: Float, color: Int) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun control(icon: Int, size: Int, action: () -> Unit) = ImageButton(this).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(size / 4), dp(size / 4), dp(size / 4), dp(size / 4))
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (size > 60) DARK else Color.TRANSPARENT)
        }
        imageTintList = ColorStateList.valueOf(if (size > 60) MINT else DARK)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        setOnClickListener { action() }
    }

    private companion object {
        val DARK = 0xFF0E3B36.toInt()
        val MINT = 0xFF9DD5CB.toInt()
    }
}
