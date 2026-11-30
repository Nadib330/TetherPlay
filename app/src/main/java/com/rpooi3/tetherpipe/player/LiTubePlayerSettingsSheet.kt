/*
 * SPDX-FileCopyrightText: 2026 TetherPlay contributors
 * Player settings sheet inspired by LiTube (https://github.com/HydeYYHH/litube, GPL-3.0)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.DrawableRes
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.schabi.newpipe.R
import org.schabi.newpipe.util.ThemeHelper

/**
 * Clean, rounded Material 3 bottom sheet opened by the LiTube-style Settings gear button
 * in the video player's top bar. Surfaces Quality, Speed, Audio Track, Subtitles, Chapters,
 * Play Queue, Video Fit, Repeat, Mute, Share, and Open in Browser without cluttering the overlay.
 */
object LiTubePlayerSettingsSheet {

    data class ActionItem(
        @DrawableRes val iconRes: Int,
        val title: String,
        val subtitle: String? = null,
        val onClick: () -> Unit
    )

    @JvmStatic
    fun show(context: Context, items: List<ActionItem>, onDismiss: (() -> Unit)? = null) {
        if (items.isEmpty()) return
        val dialog = BottomSheetDialog(context, R.style.ThemeOverlay_TetherPipe_BottomSheetDialog)
        val density = context.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val surfaceColor = ThemeHelper.resolveColorFromAttr(
            context, com.google.android.material.R.attr.colorSurfaceContainerHigh
        )
        val onSurface = ThemeHelper.resolveColorFromAttr(
            context, com.google.android.material.R.attr.colorOnSurface
        )
        val onSurfaceVariant = ThemeHelper.resolveColorFromAttr(
            context, com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        val primary = ThemeHelper.resolveColorFromAttr(
            context, com.google.android.material.R.attr.colorPrimary
        )

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(16))
        }

        // Drag handle pill
        val handle = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(10)
            }
            setBackgroundResource(R.drawable.bg_m3_about_badge)
            backgroundTintList = ColorStateList.valueOf(onSurfaceVariant).withAlpha(90)
        }
        root.addView(handle)

        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
        }

        items.forEach { item ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(2)
                }
                minimumHeight = dp(50)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                setBackgroundResource(R.drawable.bg_m3_context_row_ripple)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialog.dismiss()
                    item.onClick()
                }
            }

            val icon = ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                    marginEnd = dp(16)
                }
                setImageResource(item.iconRes)
                imageTintList = ColorStateList.valueOf(onSurface)
            }
            row.addView(icon)

            val titleTv = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                )
                text = item.title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(onSurface)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            row.addView(titleTv)

            if (!item.subtitle.isNullOrBlank()) {
                val subTv = TextView(context).apply {
                    text = item.subtitle
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(primary)
                    setPadding(dp(12), 0, 0, 0)
                }
                row.addView(subTv)
            }

            listContainer.addView(row)
        }

        val scrollView = ScrollView(context).apply {
            addView(listContainer)
        }
        root.addView(scrollView)

        dialog.setContentView(root)
        dialog.setOnDismissListener { onDismiss?.invoke() }
        dialog.window?.let { win ->
            win.decorView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
        dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let { sheet ->
            sheet.backgroundTintList = ColorStateList.valueOf(surfaceColor)
        }
        dialog.show()
    }
}
