/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * Floating mini-player ported from LiTube (https://github.com/HydeYYHH/litube, GPL-3.0)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Outline
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import androidx.core.view.isVisible
import coil3.load
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.ui.AspectRatioFrameLayout
import org.schabi.newpipe.R
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.player.Player
import org.schabi.newpipe.util.NavigationHelper
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * In-app floating video mini-player implementing LiTube's MiniPlayerWindow + MiniPlayerChrome:
 * - 16:9 live video card with 16dp rounded corners & subtle translucent stroke
 * - Free drag + edge snapping (MiniPlayerLayout.snapX)
 * - Pinch-to-resize (190dp–320dp on phones, 240dp–420dp on tablets)
 * - Drag past left/right edge to tuck away into a 24dp peek tab with expand chevron
 * - Drag onto bottom close target to dismiss
 * - Tap-to-toggle overlay chrome: Queue (top-start), Close (top-end), Restore (center),
 *   and Previous / Play-Pause / Next (bottom-center) with proportional spacing.
 */
class LiTubeMiniPlayerHost(
    private val context: Context,
    private val rootContainer: FrameLayout
) {
    interface Callbacks {
        fun onRestoreWatchScreen()
        fun onCloseMiniPlayer()
        fun onOpenQueue()
    }

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val handler = Handler(Looper.getMainLooper())

    private val card: FrameLayout = rootContainer.findViewById(R.id.litube_mini_card)
    private val closeTarget: View = rootContainer.findViewById(R.id.litube_mini_close_target)
    private val thumbnail: ImageView = rootContainer.findViewById(R.id.litube_mini_thumbnail)
    private val aspectFrame: AspectRatioFrameLayout = rootContainer.findViewById(R.id.litube_mini_aspect_frame)
    private val textureView: TextureView = rootContainer.findViewById(R.id.litube_mini_texture_view)

    private val controlsLayer: View = rootContainer.findViewById(R.id.litube_mini_controls_layer)
    private val queueBtn: ImageButton = rootContainer.findViewById(R.id.litube_mini_queue_btn)
    private val closeBtn: ImageButton = rootContainer.findViewById(R.id.litube_mini_close_btn)
    private val restoreBtn: ImageButton = rootContainer.findViewById(R.id.litube_mini_restore_btn)
    private val prevBtn: ImageButton = rootContainer.findViewById(R.id.litube_mini_prev_btn)
    private val playPauseBtn: ImageButton = rootContainer.findViewById(R.id.litube_mini_play_pause_btn)
    private val playContainer: View = rootContainer.findViewById(R.id.litube_mini_play_container)
    private val loadingSpinner: ProgressBar = rootContainer.findViewById(R.id.litube_mini_loading_spinner)
    private val nextBtn: ImageButton = rootContainer.findViewById(R.id.litube_mini_next_btn)
    private val collapsedTab: FrameLayout = rootContainer.findViewById(R.id.litube_mini_collapsed_tab)
    private val collapsedChevron: ImageView = rootContainer.findViewById(R.id.litube_mini_collapsed_chevron)

    private var callbacks: Callbacks? = null
    private var boundPlayer: Player? = null
    private var miniSurface: Surface? = null
    private var isShowing = false
    private var controlsVisible = false
    private var collapsedSide: MiniPlayerLayout.CollapsedSide? = null

    private var currentWidthDp: Int = MiniPlayerLayout.NO_WIDTH_OVERRIDE_DP
    private var bottomDockHeightPx: Int = (56 * density).roundToInt()
    private var hasPositionedOnce = false

    private val autoHideRunnable = Runnable { setControlsVisible(false) }

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (collapsedSide != null) return false
                val screenWidthDp = getScreenWidthDp()
                val baseDp = if (currentWidthDp == MiniPlayerLayout.NO_WIDTH_OVERRIDE_DP) {
                    MiniPlayerLayout.defaultWidthDp(screenWidthDp)
                } else {
                    currentWidthDp
                }
                val nextDp = MiniPlayerLayout.clampWidthDp(
                    screenWidthDp,
                    (baseDp * detector.scaleFactor).roundToInt()
                )
                if (nextDp != currentWidthDp) {
                    currentWidthDp = nextDp
                    applyCardSize(nextDp)
                    clampCardInsideParent()
                }
                return true
            }
        }
    )

    init {
        val radiusPx = MiniPlayerLayout.CORNER_DP * density
        card.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
        card.clipToOutline = true

        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                miniSurface?.release()
                miniSurface = Surface(surface)
                if (isShowing) {
                    attachVideoSurfaceToMini()
                }
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit

            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                detachVideoSurfaceFromMini()
                miniSurface?.release()
                miniSurface = null
                return true
            }

            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
        }

        queueBtn.setOnClickListener {
            scheduleAutoHide()
            callbacks?.onOpenQueue()
        }
        closeBtn.setOnClickListener {
            dismissAnimated()
        }
        restoreBtn.setOnClickListener {
            callbacks?.onRestoreWatchScreen()
        }
        prevBtn.setOnClickListener {
            scheduleAutoHide()
            boundPlayer?.playPrevious()
            syncPlaybackState()
        }
        nextBtn.setOnClickListener {
            scheduleAutoHide()
            boundPlayer?.playNext()
            syncPlaybackState()
        }
        playPauseBtn.setOnClickListener {
            scheduleAutoHide()
            boundPlayer?.playPause()
            syncPlaybackState()
        }
        collapsedTab.setOnClickListener {
            expandFromCollapsedEdge()
        }

        setupTouchGestures()
    }

    fun setCallbacks(cb: Callbacks?) {
        callbacks = cb
    }

    fun setBottomDockHeightPx(heightPx: Int) {
        bottomDockHeightPx = heightPx.coerceAtLeast(0)
        if (isShowing && collapsedSide == null) {
            clampCardInsideParent()
        }
    }

    fun updateMetadata(thumbnails: List<Image>?) {
        val url = thumbnails?.lastOrNull()?.url ?: thumbnails?.firstOrNull()?.url
        if (!url.isNullOrBlank()) {
            thumbnail.load(url)
        }
    }

    fun show(player: Player?, thumbnails: List<Image>? = null) {
        boundPlayer = player
        if (thumbnails != null) {
            updateMetadata(thumbnails)
        }
        val wasShowing = isShowing
        isShowing = true
        collapsedSide = null
        collapsedTab.visibility = View.GONE
        rootContainer.visibility = View.VISIBLE
        rootContainer.bringToFront()
        rootContainer.requestLayout()

        val screenWidthDp = getScreenWidthDp()
        val widthDp = if (currentWidthDp == MiniPlayerLayout.NO_WIDTH_OVERRIDE_DP) {
            MiniPlayerLayout.defaultWidthDp(screenWidthDp)
        } else {
            MiniPlayerLayout.clampWidthDp(screenWidthDp, currentWidthDp)
        }
        currentWidthDp = widthDp
        applyCardSize(widthDp)

        val positionAndReveal = {
            if (isShowing) {
                if (!hasPositionedOnce) {
                    placeAtDefaultBottomEnd()
                    hasPositionedOnce = true
                } else {
                    clampCardInsideParent()
                }
                attachVideoSurfaceToMini()
                syncPlaybackState()
                if (!wasShowing) {
                    card.alpha = 0f
                    card.scaleX = 0.88f
                    card.scaleY = 0.88f
                    card.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(MiniPlayerLayout.TRANSITION_MS)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
            }
        }

        if (rootContainer.width > 0 && rootContainer.height > 0) {
            rootContainer.post(positionAndReveal)
        } else {
            rootContainer.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(
                    v: View,
                    left: Int, top: Int, right: Int, bottom: Int,
                    oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int
                ) {
                    if (v.width > 0 && v.height > 0) {
                        v.removeOnLayoutChangeListener(this)
                        positionAndReveal()
                    }
                }
            })
        }
    }

    fun hide(restoreMainSurface: Boolean = true) {
        handler.removeCallbacks(autoHideRunnable)
        isShowing = false
        controlsVisible = false
        controlsLayer.visibility = View.GONE
        closeTarget.visibility = View.GONE
        collapsedSide = null
        collapsedTab.visibility = View.GONE
        if (restoreMainSurface) {
            detachVideoSurfaceFromMini()
        }
        rootContainer.visibility = View.GONE
    }

    fun isShowing(): Boolean = isShowing

    fun syncPlaybackState(playerOverride: Player? = null) {
        val p = playerOverride ?: boundPlayer ?: return
        boundPlayer = p
        val exo: ExoPlayer? = p.exoPlayer
        val isLoading = p.isLoading || (exo != null && exo.playbackState == com.google.android.exoplayer2.Player.STATE_BUFFERING)
        val isEnded = exo != null && exo.playbackState == com.google.android.exoplayer2.Player.STATE_ENDED
        val isPlaying = p.isPlaying

        if (isLoading) {
            playPauseBtn.visibility = View.INVISIBLE
            loadingSpinner.visibility = View.VISIBLE
        } else {
            loadingSpinner.visibility = View.GONE
            playPauseBtn.visibility = View.VISIBLE
            playPauseBtn.setImageResource(
                when {
                    isEnded -> R.drawable.ic_litube_replay
                    isPlaying -> R.drawable.ic_litube_player_pause
                    else -> R.drawable.ic_litube_player_play
                }
            )
        }

        val queue = p.playQueue
        val hasPrev = queue != null && queue.index > 0
        val hasNext = queue != null && queue.index < queue.size() - 1
        prevBtn.isEnabled = hasPrev
        prevBtn.alpha = if (hasPrev) 0.92f else 0.35f
        nextBtn.isEnabled = hasNext
        nextBtn.alpha = if (hasNext) 0.92f else 0.35f

        val isAudioOnly = p.audioPlayerSelected()
        textureView.visibility = if (isAudioOnly) View.INVISIBLE else View.VISIBLE
        thumbnail.visibility = if (isAudioOnly || !isPlaying) View.VISIBLE else View.INVISIBLE
    }

    private fun attachVideoSurfaceToMini() {
        val p = boundPlayer ?: return
        val exo = p.exoPlayer ?: return
        if (p.audioPlayerSelected()) {
            textureView.visibility = View.INVISIBLE
            thumbnail.visibility = View.VISIBLE
            return
        }
        val vs = exo.videoSize
        if (vs.width > 0 && vs.height > 0) {
            aspectFrame.setAspectRatio((vs.width * vs.pixelWidthHeightRatio) / vs.height.toFloat())
        }
        if (miniSurface == null && textureView.isAvailable) {
            textureView.surfaceTexture?.let { miniSurface = Surface(it) }
        }
        miniSurface?.let { surf ->
            if (surf.isValid) {
                exo.setVideoSurface(surf)
                textureView.visibility = View.VISIBLE
                thumbnail.visibility = View.INVISIBLE
            }
        }
    }

    private fun detachVideoSurfaceFromMini() {
        val exo = boundPlayer?.exoPlayer ?: return
        miniSurface?.let { surf ->
            exo.clearVideoSurface(surf)
        }
    }

    private fun applyCardSize(widthDp: Int) {
        val heightDp = MiniPlayerLayout.computeHeightDp(widthDp)
        val lp = card.layoutParams
        lp.width = (widthDp * density).roundToInt()
        lp.height = (heightDp * density).roundToInt()
        card.layoutParams = lp

        // Proportional gap between prev / play / next matching LiTube MiniPlayerLayout.controlGap
        val gapPx = (MiniPlayerLayout.controlGap(widthDp, getScreenWidthDp()) * density).roundToInt()
        val playLp = playContainer.layoutParams as? ViewGroup.MarginLayoutParams
        if (playLp != null && (playLp.marginStart != gapPx || playLp.marginEnd != gapPx)) {
            playLp.marginStart = gapPx
            playLp.marginEnd = gapPx
            playContainer.layoutParams = playLp
        }
    }

    private fun placeAtDefaultBottomEnd() {
        val parentW = rootContainer.width
        val parentH = rootContainer.height
        if (parentW <= 0 || parentH <= 0) return
        val marginPx = MiniPlayerLayout.outerMarginDp(getScreenWidthDp()) * density
        val targetX = (parentW - card.layoutParams.width - marginPx).coerceAtLeast(marginPx)
        val targetY = (parentH - card.layoutParams.height - bottomDockHeightPx - marginPx)
            .coerceAtLeast(marginPx)
        card.x = targetX
        card.y = targetY
    }

    private fun clampCardInsideParent() {
        val parentW = rootContainer.width
        val parentH = rootContainer.height
        if (parentW <= 0 || parentH <= 0) return
        val marginPx = MiniPlayerLayout.outerMarginDp(getScreenWidthDp()) * density
        card.x = card.x.coerceIn(marginPx, maxOf(marginPx, parentW - card.layoutParams.width - marginPx))
        card.y = MiniPlayerLayout.clampY(
            currentY = card.y,
            viewHeightPx = card.layoutParams.height,
            parentHeightPx = parentH,
            topMarginPx = marginPx + getTopSafeInsetPx(),
            bottomMarginPx = bottomDockHeightPx + marginPx
        )
    }

    private fun setControlsVisible(visible: Boolean) {
        handler.removeCallbacks(autoHideRunnable)
        controlsVisible = visible && collapsedSide == null
        controlsLayer.animate().cancel()
        if (controlsVisible) {
            syncPlaybackState()
            controlsLayer.alpha = 0f
            controlsLayer.visibility = View.VISIBLE
            controlsLayer.animate().alpha(1f).setDuration(160).start()
            scheduleAutoHide()
        } else {
            controlsLayer.animate()
                .alpha(0f)
                .setDuration(150)
                .withEndAction { controlsLayer.visibility = View.GONE }
                .start()
        }
    }

    private fun scheduleAutoHide() {
        handler.removeCallbacks(autoHideRunnable)
        handler.postDelayed(autoHideRunnable, 3200L)
    }

    private fun dismissAnimated() {
        handler.removeCallbacks(autoHideRunnable)
        card.animate()
            .alpha(0f)
            .scaleX(0.82f)
            .scaleY(0.82f)
            .setDuration(MiniPlayerLayout.DISMISS_MS)
            .withEndAction {
                card.alpha = 1f
                card.scaleX = 1f
                card.scaleY = 1f
                hide(restoreMainSurface = false)
                callbacks?.onCloseMiniPlayer()
            }
            .start()
    }

    private fun expandFromCollapsedEdge() {
        val parentW = rootContainer.width
        if (parentW <= 0) return
        val marginPx = MiniPlayerLayout.outerMarginDp(getScreenWidthDp()) * density
        val targetX = if (collapsedSide == MiniPlayerLayout.CollapsedSide.LEFT) {
            marginPx
        } else {
            maxOf(marginPx, parentW - card.width - marginPx)
        }
        collapsedSide = null
        collapsedTab.visibility = View.GONE
        card.animate()
            .x(targetX)
            .setDuration(MiniPlayerLayout.TRANSITION_MS)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouchGestures() {
        var downRawX = 0f
        var downRawY = 0f
        var startCardX = 0f
        var startCardY = 0f
        var dragging = false
        var scaling = false

        card.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            if (scaleDetector.isInProgress) {
                scaling = true
                return@setOnTouchListener true
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startCardX = card.x
                    startCardY = card.y
                    dragging = false
                    scaling = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (scaling) return@setOnTouchListener true
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && hypot(dx, dy) > touchSlop) {
                        dragging = true
                        setControlsVisible(false)
                        if (collapsedSide == null) {
                            closeTarget.visibility = View.VISIBLE
                            closeTarget.alpha = 0f
                            closeTarget.animate().alpha(1f).setDuration(140).start()
                        }
                    }
                    if (dragging) {
                        card.x = startCardX + dx
                        card.y = startCardY + dy
                        val overClose = isCardOverCloseTarget()
                        closeTarget.scaleX = if (overClose) 1.2f else 1f
                        closeTarget.scaleY = if (overClose) 1.2f else 1f
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    closeTarget.visibility = View.GONE
                    closeTarget.scaleX = 1f
                    closeTarget.scaleY = 1f

                    if (scaling) {
                        scaling = false
                        snapCardAfterInteraction(0f, 0f)
                        return@setOnTouchListener true
                    }

                    if (!dragging) {
                        if (collapsedSide != null) {
                            expandFromCollapsedEdge()
                        } else {
                            setControlsVisible(!controlsVisible)
                        }
                        return@setOnTouchListener true
                    }

                    if (isCardOverCloseTarget()) {
                        dismissAnimated()
                    } else {
                        val dx = event.rawX - downRawX
                        val dy = event.rawY - downRawY
                        snapCardAfterInteraction(dx, dy)
                    }
                    dragging = false
                    true
                }

                else -> false
            }
        }
    }

    private fun isCardOverCloseTarget(): Boolean {
        if (!closeTarget.isVisible) return false
        val cardCenterX = card.x + card.width / 2f
        val cardCenterY = card.y + card.height / 2f
        val pad = 28f * density
        return cardCenterX >= closeTarget.x - pad &&
            cardCenterX <= closeTarget.x + closeTarget.width + pad &&
            cardCenterY >= closeTarget.y - pad &&
            cardCenterY <= closeTarget.y + closeTarget.height + pad
    }

    private fun snapCardAfterInteraction(dx: Float, dy: Float) {
        val parentW = rootContainer.width
        val parentH = rootContainer.height
        if (parentW <= 0 || parentH <= 0) return

        val thresholdPx = MiniPlayerLayout.COLLAPSE_THRESHOLD_DP * density
        val marginPx = MiniPlayerLayout.outerMarginDp(getScreenWidthDp()) * density
        val targetY = MiniPlayerLayout.clampY(
            currentY = card.y,
            viewHeightPx = card.height,
            parentHeightPx = parentH,
            topMarginPx = marginPx + getTopSafeInsetPx(),
            bottomMarginPx = bottomDockHeightPx + marginPx
        )

        val foldSide = MiniPlayerLayout.collapseSide(
            leftPx = card.x,
            widthPx = card.width.toFloat(),
            parentWidthPx = parentW,
            dx = dx,
            dy = dy,
            thresholdPx = thresholdPx
        )

        if (foldSide != null) {
            collapsedSide = foldSide
            val peekPx = MiniPlayerLayout.COLLAPSED_PEEK_DP * density
            val targetX = if (foldSide == MiniPlayerLayout.CollapsedSide.LEFT) {
                peekPx - card.width
            } else {
                parentW - peekPx
            }
            val lp = collapsedTab.layoutParams as FrameLayout.LayoutParams
            lp.gravity = if (foldSide == MiniPlayerLayout.CollapsedSide.LEFT) Gravity.END else Gravity.START
            collapsedTab.layoutParams = lp
            collapsedChevron.rotation = if (foldSide == MiniPlayerLayout.CollapsedSide.RIGHT) 180f else 0f
            collapsedTab.visibility = View.VISIBLE
            setControlsVisible(false)

            card.animate()
                .x(targetX)
                .y(targetY)
                .setDuration(MiniPlayerLayout.TRANSITION_MS)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            collapsedSide = null
            collapsedTab.visibility = View.GONE
            val targetX = MiniPlayerLayout.snapX(card.x, card.width, parentW, marginPx)
            card.animate()
                .x(targetX)
                .y(targetY)
                .setDuration(MiniPlayerLayout.TRANSITION_MS)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    private fun getScreenWidthDp(): Int = context.resources.configuration.screenWidthDp

    private fun getTopSafeInsetPx(): Float = (28f * density)
}
