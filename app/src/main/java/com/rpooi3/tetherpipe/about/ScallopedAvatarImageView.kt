/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.about

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Clips the displayed avatar into a Material 3 Expressive 10-lobe scalloped / wavy-circle
 * ("Cookie") silhouette matching the Metroloop developer card design.
 */
class ScallopedAvatarImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatImageView(context, attrs, defStyleAttr) {

    private val clipPath = Path()
    private var lastW = 0
    private var lastH = 0

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildPath(w, h)
    }

    private fun rebuildPath(w: Int, h: Int) {
        lastW = w
        lastH = h
        clipPath.reset()
        if (w <= 0 || h <= 0) return

        val cx = w / 2f
        val cy = h / 2f
        val maxR = min(w, h) / 2f
        val baseR = maxR * 0.925f
        val amplitude = maxR * 0.068f
        val lobes = 10
        val steps = 180

        for (i in 0..steps) {
            val theta = (2.0 * Math.PI * i) / steps - Math.PI / 2.0
            val r = baseR + amplitude * cos(lobes * theta).toFloat()
            val x = cx + r * cos(theta).toFloat()
            val y = cy + r * sin(theta).toFloat()
            if (i == 0) {
                clipPath.moveTo(x, y)
            } else {
                clipPath.lineTo(x, y)
            }
        }
        clipPath.close()
    }

    override fun onDraw(canvas: Canvas) {
        if (width != lastW || height != lastH) {
            rebuildPath(width, height)
        }
        val save = canvas.save()
        canvas.clipPath(clipPath)
        super.onDraw(canvas)
        canvas.restoreToCount(save)
    }
}
