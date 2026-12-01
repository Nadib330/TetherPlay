/*
 * SPDX-FileCopyrightText: 2026 TetherPlay contributors
 * Player settings sheet & video info dialog ported from LiTube (https://github.com/HydeYYHH/litube, GPL-3.0)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.DrawableRes
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.schabi.newpipe.R
import org.schabi.newpipe.util.ThemeHelper
import org.schabi.newpipe.util.external_communication.ShareUtils

/**
 * Rounded Material 3 bottom sheet matching LiTube's PlayerSheets.MoreSheet:
 * - Grouped action rows with subtle Material dividers, icons, and active-value pills
 * - Safe Activity resolution (prevents WindowManager$BadTokenException when called from PlayerService)
 * - Graceful PopupMenu fallback if ever invoked without a running Activity window token
 * - Built-in copyable Video Info dialog modeled on LiTube's InfoDialog
 */
object LiTubePlayerSettingsSheet {

    data class ActionItem @JvmOverloads constructor(
        @DrawableRes val iconRes: Int,
        val title: String,
        val subtitle: String? = null,
        val dividerBefore: Boolean = false,
        val onClick: () -> Unit
    )

    @JvmStatic
    fun findActivity(context: Context?, anchorView: View? = null): Activity? {
        unwrapActivity(context)?.let { return it }
        var current: Any? = anchorView
        while (current is View) {
            unwrapActivity(current.context)?.let { return it }
            current = current.parent
        }
        return null
    }

    private fun unwrapActivity(ctx: Context?): Activity? {
        var c = ctx
        while (c is ContextWrapper) {
            if (c is Activity) {
                return if (!c.isFinishing && !c.isDestroyed) c else null
            }
            c = c.baseContext
        }
        return null
    }

    @JvmStatic
    fun show(
        hostActivity: Activity?,
        anchorView: View?,
        items: List<ActionItem>,
        onDismiss: (() -> Unit)? = null
    ) {
        if (items.isEmpty()) {
            onDismiss?.invoke()
            return
        }

        val activity = findActivity(hostActivity, anchorView)
        if (activity == null) {
            // Safe fallback when player is detached or running in a windowless service overlay
            val anchor = anchorView
            if (anchor != null && anchor.isAttachedToWindow) {
                try {
                    val popup = PopupMenu(anchor.context, anchor)
                    items.forEachIndexed { idx, item ->
                        val label = if (item.subtitle.isNullOrBlank()) {
                            item.title
                        } else {
                            "${item.title} · ${item.subtitle}"
                        }
                        popup.menu.add(0, idx, idx, label)
                    }
                    popup.setOnMenuItemClickListener { menuItem ->
                        items.getOrNull(menuItem.itemId)?.onClick?.invoke()
                        true
                    }
                    popup.setOnDismissListener { onDismiss?.invoke() }
                    popup.show()
                    return
                } catch (_: Exception) {
                }
            }
            onDismiss?.invoke()
            return
        }

        val dialog = BottomSheetDialog(activity, R.style.ThemeOverlay_TetherPipe_BottomSheetDialog)
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val surfaceColor = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorSurfaceContainerHigh
        )
        val onSurface = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorOnSurface
        )
        val onSurfaceVariant = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        val outlineVariant = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorOutlineVariant
        )
        val primary = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorPrimary
        )

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(18))
        }

        // LiTube-style drag handle pill
        val handle = View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(10)
            }
            setBackgroundResource(R.drawable.bg_m3_about_badge)
            backgroundTintList = ColorStateList.valueOf(onSurfaceVariant).withAlpha(90)
        }
        root.addView(handle)

        val listContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
        }

        items.forEachIndexed { index, item ->
            if (item.dividerBefore && index > 0) {
                val divider = View(activity).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (0.8f * density).toInt().coerceAtLeast(1)
                    ).apply {
                        marginStart = dp(12)
                        marginEnd = dp(12)
                        topMargin = dp(4)
                        bottomMargin = dp(4)
                    }
                    setBackgroundColor(outlineVariant)
                    alpha = 0.5f
                }
                listContainer.addView(divider)
            }

            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(2)
                }
                minimumHeight = dp(52)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                setBackgroundResource(R.drawable.bg_m3_context_row_ripple)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialog.dismiss()
                    item.onClick()
                }
            }

            val icon = ImageView(activity).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                    marginEnd = dp(16)
                }
                setImageResource(item.iconRes)
                imageTintList = ColorStateList.valueOf(onSurface)
            }
            row.addView(icon)

            val titleTv = TextView(activity).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                )
                text = item.title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                setTextColor(onSurface)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            row.addView(titleTv)

            if (!item.subtitle.isNullOrBlank()) {
                val subTv = TextView(activity).apply {
                    text = item.subtitle
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(primary)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setPadding(dp(12), 0, 0, 0)
                    maxLines = 1
                }
                row.addView(subTv)
            }

            listContainer.addView(row)
        }

        val maxHeight = (activity.resources.displayMetrics.heightPixels * 0.72f).toInt()
        val scrollView = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(listContainer)
        }
        root.addView(scrollView)

        dialog.setContentView(root)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                ?.let { sheet ->
                    sheet.backgroundTintList = ColorStateList.valueOf(surfaceColor)
                    if (sheet.height > maxHeight) {
                        sheet.layoutParams = sheet.layoutParams.apply { height = maxHeight }
                    }
                    BottomSheetBehavior.from(sheet).apply {
                        state = BottomSheetBehavior.STATE_EXPANDED
                        skipCollapsed = true
                    }
                }
        }
        dialog.setOnDismissListener { onDismiss?.invoke() }
        dialog.window?.decorView?.setBackgroundColor(Color.TRANSPARENT)
        try {
            dialog.show()
        } catch (_: Exception) {
            onDismiss?.invoke()
        }
    }

    @JvmStatic
    fun showVideoInfoDialog(
        hostActivity: Activity?,
        anchorView: View?,
        title: String?,
        uploader: String?,
        videoId: String?,
        quality: String?,
        audioTrack: String?,
        speed: String?,
        url: String?
    ) {
        val activity = findActivity(hostActivity, anchorView) ?: return
        val lines = buildList {
            if (!title.isNullOrBlank()) add("Title: $title")
            if (!uploader.isNullOrBlank()) add("Channel: $uploader")
            if (!videoId.isNullOrBlank()) add("Video ID: $videoId")
            if (!quality.isNullOrBlank()) add("Quality: $quality")
            if (!audioTrack.isNullOrBlank()) add("Audio: $audioTrack")
            if (!speed.isNullOrBlank()) add("Speed: $speed")
            if (!url.isNullOrBlank()) add("URL: $url")
        }
        val body = lines.joinToString("\n")
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.player_video_info_title)
            .setMessage(body)
            .setPositiveButton(R.string.close, null)
            .setNeutralButton(android.R.string.copy) { _, _ ->
                ShareUtils.copyToClipboard(activity, body)
                Toast.makeText(activity, R.string.msg_copied, Toast.LENGTH_SHORT).show()
            }
            .show()
    }
}
