/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.schabi.newpipe.util.ThemeHelper
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Thinner, label-free Material 3 Expressive bottom navigation bar featuring a fluid
 * shape-morphing indicator pill that glides and morphs organically when switching pages
 * (both on tap and during interactive ViewPager swipes).
 */
class MorphingBottomNavBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    data class NavItem(
        val id: Int,
        val title: CharSequence,
        @DrawableRes val iconRes: Int
    )

    fun interface OnItemSelectedListener {
        fun onItemSelected(position: Int)
    }

    private val items = mutableListOf<NavItem>()
    private val icons = mutableListOf<Drawable?>()

    private var selectedIndex = 0
    private var currentPosition = 0f // Continuous float index [0 .. items.size - 1]
    private var morphTravelProgress = 0f // 0 at rest, peaks at 1 mid-transition
    private var lastTapTarget = 0
    private var isDraggingPager = false

    private var listener: OnItemSelectedListener? = null
    private var positionAnimator: ValueAnimator? = null

    private val density = resources.displayMetrics.density
    private val barContentHeightPx = (52f * density).toInt()
    private val iconSizePx = (23f * density).toInt()
    private val indicatorBaseWidthPx = 56f * density
    private val indicatorBaseHeightPx = 32f * density
    private val topHairlinePx = max(1f, 0.75f * density)

    private var bottomInsetPx = 0

    @ColorInt
    private var bgColor: Int = 0
    @ColorInt
    private var indicatorColor: Int = 0
    @ColorInt
    private var activeIconColor: Int = 0
    @ColorInt
    private var inactiveIconColor: Int = 0
    @ColorInt
    private var dividerColor: Int = 0

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val indicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val morphPath = Path()
    private val tempRect = RectF()

    // Expressive M3 emphasized spring-like curve with gentle settle
    private val morphInterpolator = PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f)

    init {
        isClickable = true
        isFocusable = true
        resolveThemeColors()
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            if (bottomInsetPx != navBars.bottom) {
                bottomInsetPx = navBars.bottom
                requestLayout()
            }
            insets
        }
    }

    private fun resolveThemeColors() {
        bgColor = ThemeHelper.resolveColorFromAttr(
            context, com.google.android.material.R.attr.colorSurfaceContainer
        )
        indicatorColor = ThemeHelper.resolveColorFromAttr(
            context, com.google.android.material.R.attr.colorSecondaryContainer
        )
        activeIconColor = ThemeHelper.resolveColorFromAttr(
            context, com.google.android.material.R.attr.colorOnSecondaryContainer
        )
        inactiveIconColor = ThemeHelper.resolveColorFromAttr(
            context, com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        dividerColor = ThemeHelper.resolveColorFromAttr(
            context, com.google.android.material.R.attr.colorOutlineVariant
        )
        bgPaint.color = bgColor
        indicatorPaint.color = indicatorColor
        dividerPaint.color = ColorUtils.setAlphaComponent(dividerColor, 90)
    }

    fun setOnItemSelectedListener(listener: OnItemSelectedListener?) {
        this.listener = listener
    }

    fun setItems(newItems: List<NavItem>, initialSelected: Int = 0) {
        items.clear()
        icons.clear()
        items.addAll(newItems)
        for (item in newItems) {
            val d = ContextCompat.getDrawable(context, item.iconRes)?.mutate()
            icons.add(d)
        }
        val clamped = if (items.isEmpty()) 0 else initialSelected.coerceIn(0, items.lastIndex)
        selectedIndex = clamped
        currentPosition = clamped.toFloat()
        morphTravelProgress = 0f
        invalidate()
    }

    fun getItemCount(): Int = items.size

    fun setSelectedIndex(index: Int, animate: Boolean = true) {
        if (items.isEmpty()) return
        val target = index.coerceIn(0, items.lastIndex)
        if (target == selectedIndex && abs(currentPosition - target) < 0.001f) {
            return
        }
        selectedIndex = target
        lastTapTarget = target
        if (!animate || !isLaidOut) {
            positionAnimator?.cancel()
            currentPosition = target.toFloat()
            morphTravelProgress = 0f
            invalidate()
            return
        }
        animateToPosition(target.toFloat())
    }

    /**
     * Syncs real-time ViewPager drag / scroll with fluid liquid shape morphing.
     */
    fun onPageScrolled(position: Int, positionOffset: Float) {
        if (items.isEmpty()) return
        if (positionAnimator?.isRunning == true && !isDraggingPager) {
            return
        }
        val continuous = (position + positionOffset).coerceIn(0f, items.lastIndex.toFloat())
        currentPosition = continuous
        // Peak morph distortion at half-way between two adjacent pages
        val frac = continuous - floor(continuous)
        morphTravelProgress = sin(frac * PI).toFloat().coerceIn(0f, 1f)
        invalidate()
    }

    fun onPageScrollStateChanged(state: Int) {
        isDraggingPager = state == 1 // ViewPager.SCROLL_STATE_DRAGGING
        if (state == 0) { // SCROLL_STATE_IDLE
            if (positionAnimator?.isRunning != true) {
                currentPosition = selectedIndex.toFloat()
                morphTravelProgress = 0f
                invalidate()
            }
        }
    }

    private fun animateToPosition(target: Float) {
        positionAnimator?.cancel()
        val start = currentPosition
        val distance = abs(target - start)
        if (distance < 0.001f) {
            currentPosition = target
            morphTravelProgress = 0f
            invalidate()
            return
        }
        val durationMs = (270L + (distance * 45L).toLong()).coerceAtMost(380L)
        positionAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = morphInterpolator
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                currentPosition = start + (target - start) * t
                // Expressive bell-curve stretch + shape morph peaking mid-flight
                morphTravelProgress = sin(t * PI).toFloat().coerceIn(0f, 1f)
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredHeight = barContentHeightPx + bottomInsetPx
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = resolveSize(desiredHeight, heightMeasureSpec)
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Surface container background + subtle top hairline
        canvas.drawRect(0f, 0f, w, h, bgPaint)
        canvas.drawRect(0f, 0f, w, topHairlinePx, dividerPaint)

        val count = items.size
        if (count == 0) return

        val slotWidth = w / count
        val contentCenterY = (barContentHeightPx / 2f)

        // 1. Draw the liquid shape-morphing active indicator behind the icons
        drawMorphingIndicator(canvas, slotWidth, contentCenterY)

        // 2. Draw icons only (zero text labels) with synchronized color & spring scale pop
        for (i in 0 until count) {
            val drawable = icons.getOrNull(i) ?: continue
            val proximity = (1f - abs(currentPosition - i)).coerceIn(0f, 1f)
            val tint = ColorUtils.blendARGB(inactiveIconColor, activeIconColor, proximity)
            DrawableCompat.setTint(drawable, tint)

            val scale = 1f + 0.12f * proximity
            val halfSize = (iconSizePx * scale * 0.5f).toInt()
            val cx = (slotWidth * (i + 0.5f)).toInt()
            val cy = contentCenterY.toInt()
            drawable.setBounds(cx - halfSize, cy - halfSize, cx + halfSize, cy + halfSize)
            drawable.draw(canvas)
        }
    }

    /**
     * Draws a uniform Material 3 capsule pill across all tabs at rest.
     * During transitions (tap or interactive swipe), the pill smoothly stretches horizontally
     * and pinches vertically into a fluid droplet before settling cleanly back into the exact
     * same uniform pill shape on the destination tab.
     */
    private fun drawMorphingIndicator(canvas: Canvas, slotWidth: Float, cy: Float) {
        val cx = slotWidth * (currentPosition + 0.5f)

        val baseRx = indicatorBaseWidthPx * 0.5f
        val baseRy = indicatorBaseHeightPx * 0.5f

        // Elastic horizontal stretch + gentle vertical squeeze during motion
        val stretchX = 1f + 0.36f * morphTravelProgress
        val squeezeY = 1f - 0.16f * morphTravelProgress
        val rx = min(baseRx * stretchX, slotWidth * 0.46f)
        val ry = baseRy * squeezeY

        if (morphTravelProgress < 0.005f) {
            // Crisp uniform capsule pill at rest (corner radius = full half-height)
            tempRect.set(cx - rx, cy - ry, cx + rx, cy + ry)
            canvas.drawRoundRect(tempRect, ry, ry, indicatorPaint)
            return
        }

        // Smooth liquid pill morph in flight: subtly pinches top/bottom center while gliding,
        // seamlessly converging back to the exact uniform capsule pill when morphTravelProgress -> 0.
        val waistPinch = 0.14f * morphTravelProgress
        val cornerRadius = ry
        val flatHalfW = max(0f, rx - cornerRadius)

        morphPath.reset()
        val steps = 72
        for (i in 0..steps) {
            val theta = (2.0 * PI * i) / steps
            val cosT = cos(theta).toFloat()
            val sinT = sin(theta).toFloat()

            // Exact stadium/pill parametric contour
            val endSign = if (cosT >= 0f) 1f else -1f
            val px = endSign * flatHalfW + cosT * cornerRadius
            var py = sinT * ry

            // Fluid waist pinch near horizontal center while sliding between tabs
            val normX = (abs(px) / rx).coerceIn(0f, 1f)
            val centerProximity = (1f - normX).pow(2f)
            py *= (1f - waistPinch * centerProximity)

            val x = cx + px
            val y = cy + py
            if (i == 0) {
                morphPath.moveTo(x, y)
            } else {
                morphPath.lineTo(x, y)
            }
        }
        morphPath.close()
        canvas.drawPath(morphPath, indicatorPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (items.isEmpty() || width <= 0) return super.onTouchEvent(event)
        when (event.action) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_UP -> {
                val slotWidth = width.toFloat() / items.size
                val tapped = (event.x / slotWidth).toInt().coerceIn(0, items.lastIndex)
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                setSelectedIndex(tapped, animate = true)
                listener?.onItemSelected(tapped)
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDetachedFromWindow() {
        positionAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}
