package com.subcolab.android.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.PorterDuff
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
            setColorFilter(0xFF38BDF8.toInt(), PorterDuff.Mode.SRC_IN)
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
            setColorFilter(0xFFCBD5E1.toInt(), PorterDuff.Mode.SRC_IN)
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
            progressDrawable.setColorFilter(0xFF38BDF8.toInt(), PorterDuff.Mode.SRC_IN)
            thumb.setColorFilter(0xFFF8FAFC.toInt(), PorterDuff.Mode.SRC_IN)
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

        // Bottom Controls Row: Shuffle, Previous, Play/Pause, Next, Stop
        val controlsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        fun makeControlButton(iconRes: Int, sizeDp: Int, desc: String, onClick: () -> Unit): ImageButton {
            return ImageButton(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply {
                    marginStart = dp(6)
                    marginEnd = dp(6)
                }
                setBackgroundColor(0x00000000)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(7), dp(7), dp(7), dp(7))
                setImageResource(iconRes)
                setColorFilter(0xFFF8FAFC.toInt(), PorterDuff.Mode.SRC_IN)
                contentDescription = desc
                setOnClickListener { onClick() }
            }
        }

        val shufBtn = makeControlButton(R.drawable.ic_music_shuffle, 36, "Shuffle") {
            musicController.toggleShuffle()
        }
        shuffleBtn = shufBtn

        val prevBtn = makeControlButton(R.drawable.ic_music_prev, 38, "Previous") {
            musicController.previous()
        }

        val playBg = GradientDrawable().apply {
            setColor(0xFF38BDF8.toInt())
            shape = GradientDrawable.OVAL
        }
        val ppBtn = ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                marginStart = dp(8)
                marginEnd = dp(8)
            }
            background = playBg
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setImageResource(R.drawable.ic_music_pause)
            setColorFilter(0xFF081018.toInt(), PorterDuff.Mode.SRC_IN)
            contentDescription = "Play or Pause"
            setOnClickListener { musicController.togglePlayPause() }
        }
        playPauseBtn = ppBtn

        val nextBtn = makeControlButton(R.drawable.ic_music_next, 38, "Next") {
            musicController.next()
        }

        val repBtn = makeControlButton(R.drawable.ic_music_repeat, 36, "Repeat") {
            musicController.cycleRepeatMode()
        }
        repeatBtn = repBtn

        val stopBtn = makeControlButton(R.drawable.ic_music_stop, 36, "Stop Music") {
            musicController.stopAndClear()
            dismiss()
        }.apply {
            setColorFilter(0xFFF87171.toInt(), PorterDuff.Mode.SRC_IN)
        }

        controlsRow.addView(shufBtn)
        controlsRow.addView(prevBtn)
        controlsRow.addView(ppBtn)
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
        shuffleBtn?.setColorFilter(
            if (state.isShuffle) 0xFF38BDF8.toInt() else 0xFF94A3B8.toInt(),
            PorterDuff.Mode.SRC_IN,
        )
        repeatBtn?.let { btn ->
            btn.setImageResource(
                if (state.repeatMode == RepeatMode.ONE) R.drawable.ic_music_repeat_one
                else R.drawable.ic_music_repeat,
            )
            btn.setColorFilter(
                if (state.repeatMode != RepeatMode.OFF) 0xFF38BDF8.toInt() else 0xFF94A3B8.toInt(),
                PorterDuff.Mode.SRC_IN,
            )
        }

        val artPath = track.coverArtPath
        if (artPath != lastArtPath) {
            lastArtPath = artPath
            artLoadJob?.cancel()
            val cached = ImageBitmapCache.getCachedBitmap(artPath, maxSizePx = 160)
            if (cached != null && !cached.isRecycled) {
                artView?.let { iv ->
                    iv.clearColorFilter()
                    iv.setImageBitmap(cached)
                }
            } else if (!artPath.isNullOrBlank()) {
                artView?.let { iv ->
                    iv.setImageResource(R.drawable.ic_stat_subcolab)
                    iv.setColorFilter(0xFF38BDF8.toInt(), PorterDuff.Mode.SRC_IN)
                }
                artLoadJob = overlayScope.launch {
                    val bmp = ImageBitmapCache.loadBitmap(artPath, maxSizePx = 160)
                    if (lastArtPath == artPath && rootView != null) {
                        artView?.let { iv ->
                            if (bmp != null && !bmp.isRecycled) {
                                iv.clearColorFilter()
                                iv.setImageBitmap(bmp)
                            } else {
                                iv.setImageResource(R.drawable.ic_stat_subcolab)
                                iv.setColorFilter(0xFF38BDF8.toInt(), PorterDuff.Mode.SRC_IN)
                            }
                        }
                    }
                }
            } else {
                artView?.let { iv ->
                    iv.setImageResource(R.drawable.ic_stat_subcolab)
                    iv.setColorFilter(0xFF38BDF8.toInt(), PorterDuff.Mode.SRC_IN)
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
