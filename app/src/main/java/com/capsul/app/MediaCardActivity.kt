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

fun MediaMetadata.art(): Bitmap? = getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
    ?: getBitmap(MediaMetadata.METADATA_KEY_ART)
    ?: getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

/** The floating player opened from the capsule card. */
class MediaCardActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaController? = null
    private var dragging = false

    private lateinit var art: ImageView
    private lateinit var appIcon: ImageView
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
            setOnClickListener { player?.sessionActivity?.send(); finish() }
        }
        val shade = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x33000000, 0x99000000.toInt(), 0xF2000000.toInt()))
        }
        appIcon = ImageView(this)
        title = text(20f, Color.WHITE)
        artist = text(14f, 0xCCFFFFFF.toInt())
        elapsed = text(12f, 0xCCFFFFFF.toInt())
        total = text(12f, 0xCCFFFFFF.toInt()).apply { gravity = Gravity.END }

        slider = Slider(this).apply {
            labelBehavior = com.google.android.material.slider.LabelFormatter.LABEL_GONE
            trackActiveTintList = ColorStateList.valueOf(Color.WHITE)
            trackInactiveTintList = ColorStateList.valueOf(0x66FFFFFF)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            // Like the app icon: one rounded line with a round knob
            trackHeight = dp(5)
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

        play = control(R.drawable.ic_play, 72) {
            val controls = player?.transportControls
            if (player?.playbackState?.state == PlaybackState.STATE_PLAYING) controls?.pause()
            else controls?.play()
        }
        val buttons = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(control(R.drawable.ic_prev, 56) { player?.transportControls?.skipToPrevious() })
            addView(play, LinearLayout.LayoutParams(dp(72), dp(72)).apply {
                marginStart = dp(28)
                marginEnd = dp(28)
            })
            addView(control(R.drawable.ic_next, 56) { player?.transportControls?.skipToNext() })
        }

        val times = LinearLayout(this).apply {
            addView(elapsed, LinearLayout.LayoutParams(0, -2, 1f))
            addView(total, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(dp(20), dp(20), dp(20), dp(20))
            addView(appIcon, LinearLayout.LayoutParams(dp(32), dp(32)))
            addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
            addView(title)
            addView(artist)
            addView(slider, LinearLayout.LayoutParams(-1, -2))
            addView(times)
            addView(buttons, LinearLayout.LayoutParams(-1, -2))
        }

        val card = FrameLayout(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = GradientDrawable().apply {
                setColor(0xFF161A1A.toInt())
                cornerRadius = dp(32).toFloat()
            }
            clipToOutline = true
            addView(art, -1, -1)
            addView(shade, -1, -1)
            addView(content, -1, -1)
        }
        setContentView(card, FrameLayout.LayoutParams(-1, dp(340)))
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setGravity(Gravity.TOP)
        window.setLayout(resources.displayMetrics.widthPixels - dp(24), dp(340))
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
        appIcon.setImageDrawable(runCatching { packageManager.getApplicationIcon(current.packageName) }.getOrNull())

        val cover = metadata.art()
        art.setImageBitmap(cover)
        play.backgroundTintList = ColorStateList.valueOf(accent(cover))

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

    // A light version of the cover's average color
    private fun accent(cover: Bitmap?): Int {
        if (cover == null) return Color.WHITE
        val small = Bitmap.createScaledBitmap(cover.copy(Bitmap.Config.ARGB_8888, false), 1, 1, true)
        val hsv = FloatArray(3)
        Color.colorToHSV(small.getPixel(0, 0), hsv)
        hsv[1] = hsv[1].coerceAtMost(0.55f)
        hsv[2] = 0.95f
        return Color.HSVToColor(hsv)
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
            setColor(if (size > 60) Color.WHITE else 0x22FFFFFF)
        }
        if (size > 60) imageTintList = ColorStateList.valueOf(Color.BLACK)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        setOnClickListener { action() }
    }
}
