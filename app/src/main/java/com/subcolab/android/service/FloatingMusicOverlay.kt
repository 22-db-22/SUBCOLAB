package com.subcolab.android.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.widget.ImageViewCompat
import com.subcolab.android.MainActivity
import com.subcolab.android.R
import com.subcolab.android.SubcolabApp
import com.subcolab.android.model.MusicPlaybackState
import com.subcolab.android.model.RepeatMode
import com.subcolab.android.player.MusicPlaybackController
import com.subcolab.android.util.AppLogger
import com.subcolab.android.util.ImageBitmapCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Full-width, short-height horizontal rectangular floating music bar displayed over other apps
 * when SUBCOLAB goes to background during music playback (requires SYSTEM_ALERT_WINDOW permission).
 */
class FloatingMusicOverlay(
    private val context: Context,
    private val musicController: MusicPlaybackController,
    private val onDismissRequested: () -> Unit,
) {
    companion object {
        private const val TAG = "FloatingMusicBar"
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var rootView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var containerBgDrawable: GradientDrawable? = null

    private var artView: ImageView? = null
    private var titleView: TextView? = null
    private var artistView: TextView? = null
    private var timeView: TextView? = null
    private var seekBar: SeekBar? = null
    private var shuffleBtn: ImageButton? = null
    private var repeatBtn: ImageButton? = null
    private var playPauseBtn: ImageButton? = null

    private val overlayScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var artLoadJob: Job? = null

    private var currentOpacityFraction: Float = 0.92f
    private var isUserSeeking = false
    private var lastArtPath: String? = null
    private var lastWindowY: Int? = null

    val isShowing: Boolean
        get() = rootView != null

    fun updateOpacity(opacity: Float) {
        currentOpacityFraction = opacity.coerceIn(0.25f, 1.0f)
        val alpha = (currentOpacityFraction * 255f).toInt().coerceIn(64, 255)
        containerBgDrawable?.setColor((alpha shl 24) or 0x000F172A)
    }

    fun showOrUpdate(state: MusicPlaybackState) {
        if (!state.isActiveSession || !Settings.canDrawOverlays(context)) {
            dismiss()
            return
        }
        if (rootView == null) {
            attachWindow()
        }
        bindState(state)
    }

    fun dismiss() {
        artLoadJob?.cancel()
        artLoadJob = null
        SubcolabApp.setFloatingOverlayVisible(false)
        val view = rootView ?: return
        rootView = null
        containerBgDrawable = null
        artView = null
        titleView = null
        artistView = null
        timeView = null
        seekBar = null
        shuffleBtn = null
        repeatBtn = null
        playPauseBtn = null
        lastArtPath = null
        runCatching {
            windowManager.removeViewImmediate(view)
        }.onFailure {
            runCatching { windowManager.removeView(view) }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachWindow() {
        val dp = { value: Int ->
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value.toFloat(),
                context.resources.displayMetrics,
            ).toInt()
        }
        val screenWidth = context.resources.displayMetrics.widthPixels
        val barWidth = (screenWidth - dp(16)).coerceAtLeast(dp(280))

        val bgAlpha = (currentOpacityFraction.coerceIn(0.25f, 1.0f) * 255f).toInt().coerceIn(64, 255)
        val containerBg = GradientDrawable().apply {
            setColor((bgAlpha shl 24) or 0x000F172A)
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), 0x8038BDF8.toInt())
        }
        containerBgDrawable = containerBg

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = containerBg
            setPadding(dp(12), dp(8), dp(10), dp(6))
            elevation = dp(10).toFloat()
        }

        // Top Header Row: Artwork + Title/Artist + Timestamp + Close(X) — draggable to move vertically
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val artBg = GradientDrawable().apply {
            setColor(0xFF1E293B.toInt())
            cornerRadius = dp(8).toFloat()
        }
        val art = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                marginEnd = dp(10)
            }
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = artBg
            clipToOutline = true
            setImageResource(R.drawable.ic_stat_subcolab)
            ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(0xFF38BDF8.toInt()))
        }
        artView = art
        topRow.addView(art)

        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleTv = TextView(context).apply {
            setTextColor(0xFFF8FAFC.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val artistTv = TextView(context).apply {
            setTextColor(0xFF94A3B8.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titleView = titleTv
        artistView = artistTv
        textCol.addView(titleTv)
        textCol.addView(artistTv)
        topRow.addView(textCol)

        val timeTv = TextView(context).apply {
            setTextColor(0xFF38BDF8.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(8), 0, dp(4), 0)
            maxLines = 1
        }
        timeView = timeTv
        topRow.addView(timeTv)

        val closeBtn = ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            setBackgroundColor(0x00000000)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setImageResource(R.drawable.ic_music_close)
            ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(0xFFCBD5E1.toInt()))
            contentDescription = "Hide floating music bar"
            setOnClickListener {
                onDismissRequested()
                dismiss()
            }
        }
        topRow.addView(closeBtn)

        // Tap title/art to open Audio tab, drag top row to move bar vertically
        var initialY = 0
        var initialTouchY = 0f
        var moved = false
        val touchSlopPx = dp(6)
        val screenHeight = context.resources.displayMetrics.heightPixels
        val dragListener = View.OnTouchListener { _, event ->
            val lp = layoutParams ?: return@OnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialY = lp.y
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (kotlin.math.abs(dy) > touchSlopPx) moved = true
                    val maxY = (screenHeight - root.height.coerceAtLeast(dp(120))).coerceAtLeast(0)
                    lp.y = (initialY + dy).coerceIn(0, maxY)
                    lastWindowY = lp.y
                    runCatching { windowManager.updateViewLayout(root, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        runCatching {
                            context.startActivity(MainActivity.createOpenAudioIntent(context))
                        }
                    }
                    true
                }
                else -> false
            }
        }
        textCol.setOnTouchListener(dragListener)
        art.setOnTouchListener(dragListener)

        root.addView(topRow)

        // Middle Row: SeekBar slider for scrubbing track position
        val sb = SeekBar(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(2)
                bottomMargin = dp(0)
            }
            DrawableCompat.setTint(progressDrawable, 0xFF38BDF8.toInt())
            DrawableCompat.setTint(thumb, 0xFFF8FAFC.toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val dur = musicController.state.value.durationMs
                        timeView?.text = "${formatMs(progress.toLong())} / ${formatMs(dur)}"
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {
                    isUserSeeking = true
                }
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    isUserSeeking = false
                    seekBar?.let { musicController.seekTo(it.progress.toLong()) }
                }
            })
        }
        seekBar = sb
        root.addView(sb)

        // Bottom Controls Row: Shuffle, Previous, -10s, Play/Pause, +10s, Next, Repeat, Stop
        val controlsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        fun makeControlButton(
            iconRes: Int,
            sizeDp: Int,
            paddingDp: Int,
            marginDp: Int,
            desc: String,
            tintColor: Int = 0xFFF8FAFC.toInt(),
            onClick: () -> Unit,
        ): ImageButton {
            return ImageButton(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply {
                    marginStart = dp(marginDp)
                    marginEnd = dp(marginDp)
                }
                setBackgroundColor(0x00000000)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(paddingDp), dp(paddingDp), dp(paddingDp), dp(paddingDp))
                setImageResource(iconRes)
                ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(tintColor))
                contentDescription = desc
                setOnClickListener { onClick() }
            }
        }

        val shufBtn = makeControlButton(
            iconRes = R.drawable.ic_music_shuffle,
            sizeDp = 30,
            paddingDp = 6,
            marginDp = 1,
            desc = "Shuffle",
        ) {
            musicController.toggleShuffle()
        }
        shuffleBtn = shufBtn

        val prevBtn = makeControlButton(
            iconRes = R.drawable.ic_music_prev,
            sizeDp = 34,
            paddingDp = 7,
            marginDp = 2,
            desc = "Previous",
        ) {
            musicController.previous()
        }

        val back10Btn = makeControlButton(
            iconRes = R.drawable.ic_replay_10,
            sizeDp = 34,
            paddingDp = 7,
            marginDp = 1,
            desc = "Skip back 10 seconds",
        ) {
            musicController.seekBy(-MusicPlaybackController.SKIP_STEP_MS)
        }

        val playBg = GradientDrawable().apply {
            setColor(0xFF38BDF8.toInt())
            shape = GradientDrawable.OVAL
        }
        val ppBtn = ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            }
            background = playBg
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setImageResource(R.drawable.ic_music_pause)
            ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(0xFF081018.toInt()))
            contentDescription = "Play or Pause"
            setOnClickListener { musicController.togglePlayPause() }
        }
        playPauseBtn = ppBtn

        val fwd10Btn = makeControlButton(
            iconRes = R.drawable.ic_forward_10,
            sizeDp = 34,
            paddingDp = 7,
            marginDp = 1,
            desc = "Skip forward 10 seconds",
        ) {
            musicController.seekBy(MusicPlaybackController.SKIP_STEP_MS)
        }

        val nextBtn = makeControlButton(
            iconRes = R.drawable.ic_music_next,
            sizeDp = 34,
            paddingDp = 7,
            marginDp = 2,
            desc = "Next",
        ) {
            musicController.next()
        }

        val repBtn = makeControlButton(
            iconRes = R.drawable.ic_music_repeat,
            sizeDp = 30,
            paddingDp = 6,
            marginDp = 1,
            desc = "Repeat",
        ) {
            musicController.cycleRepeatMode()
        }
        repeatBtn = repBtn

        val stopBtn = makeControlButton(
            iconRes = R.drawable.ic_music_stop,
            sizeDp = 30,
            paddingDp = 6,
            marginDp = 1,
            desc = "Stop Music",
            tintColor = 0xFFF87171.toInt(),
        ) {
            musicController.stopAndClear()
            dismiss()
        }

        controlsRow.addView(shufBtn)
        controlsRow.addView(prevBtn)
        controlsRow.addView(back10Btn)
        controlsRow.addView(ppBtn)
        controlsRow.addView(fwd10Btn)
        controlsRow.addView(nextBtn)
        controlsRow.addView(repBtn)
        controlsRow.addView(stopBtn)
        root.addView(controlsRow)

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            barWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (lastWindowY ?: dp(48)).coerceIn(0, (screenHeight - dp(120)).coerceAtLeast(0))
        }

        runCatching {
            windowManager.addView(root, params)
            rootView = root
            layoutParams = params
            SubcolabApp.setFloatingOverlayVisible(true)
        }.onFailure { err ->
            SubcolabApp.setFloatingOverlayVisible(false)
            AppLogger.w(TAG, "Failed to attach floating music overlay: ${err.message}")
        }
    }

    private fun bindState(state: MusicPlaybackState) {
        val track = state.currentTrack ?: return
        titleView?.text = track.title
        artistView?.text = track.artist?.takeIf { it.isNotBlank() } ?: "Audio Track"

        val dur = state.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
        val pos = state.positionMs.coerceIn(0L, dur)
        if (!isUserSeeking) {
            timeView?.text = "${formatMs(pos)} / ${formatMs(dur)}"
            seekBar?.let { sb ->
                sb.max = dur.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                sb.progress = pos.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            }
        }

        playPauseBtn?.setImageResource(
            if (state.isPlaying) R.drawable.ic_music_pause else R.drawable.ic_music_play,
        )
        shuffleBtn?.let { btn ->
            val color = if (state.isShuffle) 0xFF38BDF8.toInt() else 0xFF94A3B8.toInt()
            ImageViewCompat.setImageTintList(btn, ColorStateList.valueOf(color))
        }
        repeatBtn?.let { btn ->
            btn.setImageResource(
                if (state.repeatMode == RepeatMode.ONE) R.drawable.ic_music_repeat_one
                else R.drawable.ic_music_repeat,
            )
            val color = if (state.repeatMode != RepeatMode.OFF) 0xFF38BDF8.toInt() else 0xFF94A3B8.toInt()
            ImageViewCompat.setImageTintList(btn, ColorStateList.valueOf(color))
        }

        val artPath = track.coverArtPath
        if (artPath != lastArtPath) {
            lastArtPath = artPath
            artLoadJob?.cancel()
            val cached = ImageBitmapCache.getCachedBitmap(artPath, maxSizePx = 160)
            if (cached != null && !cached.isRecycled) {
                artView?.let { iv ->
                    ImageViewCompat.setImageTintList(iv, null)
                    iv.setImageBitmap(cached)
                }
            } else if (!artPath.isNullOrBlank()) {
                artView?.let { iv ->
                    iv.setImageResource(R.drawable.ic_stat_subcolab)
                    ImageViewCompat.setImageTintList(iv, ColorStateList.valueOf(0xFF38BDF8.toInt()))
                }
                artLoadJob = overlayScope.launch {
                    val bmp = ImageBitmapCache.loadBitmap(artPath, maxSizePx = 160)
                    if (lastArtPath == artPath && rootView != null) {
                        artView?.let { iv ->
                            if (bmp != null && !bmp.isRecycled) {
                                ImageViewCompat.setImageTintList(iv, null)
                                iv.setImageBitmap(bmp)
                            } else {
                                iv.setImageResource(R.drawable.ic_stat_subcolab)
                                ImageViewCompat.setImageTintList(iv, ColorStateList.valueOf(0xFF38BDF8.toInt()))
                            }
                        }
                    }
                }
            } else {
                artView?.let { iv ->
                    iv.setImageResource(R.drawable.ic_stat_subcolab)
                    ImageViewCompat.setImageTintList(iv, ColorStateList.valueOf(0xFF38BDF8.toInt()))
                }
            }
        }
    }

    private fun formatMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return String.format(Locale.US, "%d:%02d", mins, secs)
    }
}
