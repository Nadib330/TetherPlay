/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * Ported from LiTube MiniPlayerLayout.kt (https://github.com/HydeYYHH/litube, GPL-3.0)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.player

import kotlin.math.abs
import kotlin.math.roundToInt

object MiniPlayerLayout {

    const val NO_WIDTH_OVERRIDE_DP = -1
    const val CORNER_DP = 16
    const val STROKE_COLOR = 0x26FFFFFF
    const val SCRIM_COLOR = 0x66000000
    private const val COMPACT_BREAKPOINT_DP = 600
    private const val COMPACT_MIN_WIDTH_DP = 190
    private const val COMPACT_MAX_WIDTH_DP = 320
    private const val LARGE_MIN_WIDTH_DP = 240
    private const val LARGE_MAX_WIDTH_DP = 420
    private const val MIN_OUTER_MARGIN_DP = 12
    private const val MAX_OUTER_MARGIN_DP = 24
    private const val MIN_BOTTOM_DOCK_DP = 56
    private const val CONTROL_GAP_DP = 18
    const val CONTROL_SIDE_DP = 30
    const val CONTROL_PLAY_DP = 34
    const val TRANSITION_MS = 260L
    const val DISMISS_MS = 240L
    const val COLLAPSED_PEEK_DP = 24
    const val COLLAPSE_THRESHOLD_DP = 48

    enum class CollapsedSide { LEFT, RIGHT }

    data class Spec(
        val widthDp: Int,
        val heightDp: Int,
        val rightMarginDp: Int,
        val bottomMarginDp: Int
    )

    @JvmStatic
    fun isCompactScreen(screenWidthDp: Int): Boolean = screenWidthDp < COMPACT_BREAKPOINT_DP

    private fun minWidthDpForScreen(screenWidthDp: Int): Int =
        if (isCompactScreen(screenWidthDp)) COMPACT_MIN_WIDTH_DP else LARGE_MIN_WIDTH_DP

    @JvmStatic
    fun outerMarginDp(screenWidthDp: Int): Int =
        (screenWidthDp / 30f).roundToInt().coerceIn(MIN_OUTER_MARGIN_DP, MAX_OUTER_MARGIN_DP)

    @JvmStatic
    fun clampWidthDp(screenWidthDp: Int, widthDp: Int): Int {
        val screenMax = (screenWidthDp - 2 * outerMarginDp(screenWidthDp)).coerceAtLeast(1)
        val maxWidth = minOf(
            screenMax,
            if (isCompactScreen(screenWidthDp)) COMPACT_MAX_WIDTH_DP else LARGE_MAX_WIDTH_DP
        )
        return widthDp.coerceIn(minOf(minWidthDpForScreen(screenWidthDp), maxWidth), maxWidth)
    }

    @JvmStatic
    fun defaultWidthDp(screenWidthDp: Int): Int =
        clampWidthDp(screenWidthDp, minWidthDpForScreen(screenWidthDp))

    @JvmStatic
    fun computeHeightDp(widthDp: Int): Int = widthDp * 9 / 16

    @JvmStatic
    fun computeSpec(screenWidthDp: Int, bottomInsetDp: Int, widthOverrideDp: Int): Spec {
        val widthDp = if (widthOverrideDp == NO_WIDTH_OVERRIDE_DP) {
            defaultWidthDp(screenWidthDp)
        } else {
            clampWidthDp(screenWidthDp, widthOverrideDp)
        }
        val margin = outerMarginDp(screenWidthDp)
        return Spec(
            widthDp = widthDp,
            heightDp = computeHeightDp(widthDp),
            rightMarginDp = margin,
            bottomMarginDp = margin + maxOf(bottomInsetDp, MIN_BOTTOM_DOCK_DP)
        )
    }

    @JvmStatic
    fun controlGap(widthDp: Int, screenWidthDp: Int): Int {
        val referenceWidthDp = minWidthDpForScreen(screenWidthDp)
        if (referenceWidthDp <= 0) return CONTROL_GAP_DP
        val referenceCenterDistanceDp =
            CONTROL_SIDE_DP / 2f + CONTROL_GAP_DP + CONTROL_PLAY_DP / 2f
        val targetCenterDistanceDp = referenceCenterDistanceDp * widthDp / referenceWidthDp
        val computedGapDp = targetCenterDistanceDp -
            CONTROL_SIDE_DP / 2f -
            CONTROL_PLAY_DP / 2f
        return computedGapDp.roundToInt().coerceAtLeast(4)
    }

    @JvmStatic
    fun collapseSide(
        leftPx: Float,
        widthPx: Float,
        parentWidthPx: Int,
        dx: Float,
        dy: Float,
        thresholdPx: Float
    ): CollapsedSide? = when {
        parentWidthPx <= 0 || abs(dx) < thresholdPx || abs(dx) <= abs(dy) * 1.3f -> null
        leftPx < -thresholdPx -> CollapsedSide.LEFT
        leftPx + widthPx > parentWidthPx + thresholdPx -> CollapsedSide.RIGHT
        else -> null
    }

    @JvmStatic
    fun snapX(
        currentX: Float,
        viewWidthPx: Int,
        parentWidthPx: Int,
        edgeMarginPx: Float
    ): Float {
        val minX = edgeMarginPx
        val maxX = maxOf(minX, parentWidthPx - viewWidthPx - edgeMarginPx)
        val clamped = currentX.coerceIn(minX, maxX)
        return if (abs(clamped - minX) <= abs(maxX - clamped)) minX else maxX
    }

    @JvmStatic
    fun clampY(
        currentY: Float,
        viewHeightPx: Int,
        parentHeightPx: Int,
        topMarginPx: Float,
        bottomMarginPx: Float
    ): Float {
        val maxY = maxOf(topMarginPx, parentHeightPx - viewHeightPx - bottomMarginPx)
        return currentY.coerceIn(topMarginPx, maxY)
    }
}
