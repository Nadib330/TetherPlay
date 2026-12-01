/*
 * SPDX-FileCopyrightText: 2026 TetherPlay contributors
 * Chapters bottom sheet ported from LiTube (https://github.com/HydeYYHH/litube, GPL-3.0)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.player

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.schabi.newpipe.R
import org.schabi.newpipe.extractor.stream.StreamSegment
import org.schabi.newpipe.util.Localization
import org.schabi.newpipe.util.ThemeHelper

/**
 * Material 3 Chapters bottom sheet inspired by LiTube's ChaptersSheet.kt:
 * - Lists every StreamSegment with rounded 16:9 thumbnail, title, and start–end timestamp range
 * - Highlights the currently playing chapter with colorSecondaryContainer
 * - Auto-scrolls to the active chapter on open
 * - Tapping a chapter seeks immediately and displays a brief jump feedback toast
 */
object LiTubeChaptersSheet {

    @JvmStatic
    fun chapterIndexAt(chapters: List<StreamSegment>, positionMs: Long): Int {
        if (chapters.isEmpty()) return -1
        val posSec = positionMs / 1000L
        var active = 0
        for (i in chapters.indices) {
            if (chapters[i].startTimeSeconds <= posSec) {
                active = i
            } else {
                break
            }
        }
        return active
    }

    @JvmStatic
    fun show(
        hostActivity: Activity?,
        anchorView: View?,
        chapters: List<StreamSegment>,
        durationSeconds: Long,
        currentPositionMs: Long,
        fallbackThumbnailUrl: String?,
        onSeek: (Long) -> Unit,
        onDismiss: (() -> Unit)? = null
    ) {
        val activity = LiTubePlayerSettingsSheet.findActivity(hostActivity, anchorView)
        if (activity == null || chapters.isEmpty()) {
            onDismiss?.invoke()
            return
        }

        val dialog = BottomSheetDialog(activity, R.style.ThemeOverlay_TetherPipe_BottomSheetDialog)
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val surfaceColor = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorSurfaceContainerHigh
        )
        val secondaryContainer = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorSecondaryContainer
        )
        val onSecondaryContainer = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorOnSecondaryContainer
        )
        val onSurface = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorOnSurface
        )
        val onSurfaceVariant = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        val primary = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorPrimary
        )

        val currentIndex = chapterIndexAt(chapters, currentPositionMs)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(12))
        }

        // Drag handle
        val handle = View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(8)
            }
            setBackgroundResource(R.drawable.bg_m3_about_badge)
            backgroundTintList = ColorStateList.valueOf(onSurfaceVariant).withAlpha(90)
        }
        root.addView(handle)

        // Header: "Chapters" + count + Close button
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(4), dp(10), dp(8))
        }
        val titleTv = TextView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            text = "${activity.getString(R.string.chapters)} (${chapters.size})"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(onSurface)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val closeBtn = ImageButton(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            setBackgroundResource(R.drawable.bg_m3_context_row_ripple)
            setImageResource(R.drawable.ic_litube_close)
            imageTintList = ColorStateList.valueOf(onSurface)
            contentDescription = activity.getString(R.string.close)
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(titleTv)
        header.addView(closeBtn)
        root.addView(header)

        // RecyclerView of chapters
        val maxListHeight = (activity.resources.displayMetrics.heightPixels * 0.58f).toInt()
        val recycler = RecyclerView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            layoutManager = LinearLayoutManager(activity)
            clipToPadding = false
            setPadding(dp(12), dp(2), dp(12), dp(12))
        }

        recycler.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount(): Int = chapters.size

            override fun onCreateViewHolder(
                parent: ViewGroup,
                viewType: Int
            ): RecyclerView.ViewHolder {
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = dp(6)
                    }
                    setPadding(dp(10), dp(8), dp(12), dp(8))
                    isClickable = true
                    isFocusable = true
                }

                val thumb = ImageView(activity).apply {
                    id = View.generateViewId()
                    layoutParams = LinearLayout.LayoutParams(dp(96), dp(54)).apply {
                        marginEnd = dp(12)
                    }
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(Color.parseColor("#222222"))
                    val radius = dp(10).toFloat()
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) {
                            outline.setRoundRect(0, 0, view.width, view.height, radius)
                        }
                    }
                    clipToOutline = true
                }

                val textCol = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    )
                }

                val chapterTitle = TextView(activity).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                }

                val timeRange = TextView(activity).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setPadding(0, dp(3), 0, 0)
                }

                textCol.addView(chapterTitle)
                textCol.addView(timeRange)
                row.addView(thumb)
                row.addView(textCol)
                row.tag = Triple(thumb, chapterTitle, timeRange)
                return object : RecyclerView.ViewHolder(row) {}
            }

            @Suppress("UNCHECKED_CAST")
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val row = holder.itemView as LinearLayout
                val (thumb, chapterTitle, timeRange) =
                    row.tag as Triple<ImageView, TextView, TextView>
                val seg = chapters[position]
                val isCurrent = position == currentIndex

                val thumbUrl = seg.previewUrl?.takeIf { it.isNotBlank() } ?: fallbackThumbnailUrl
                if (!thumbUrl.isNullOrBlank()) {
                    thumb.load(thumbUrl)
                } else {
                    thumb.setImageDrawable(null)
                }

                chapterTitle.text = seg.title.ifBlank { activity.getString(R.string.chapters) }
                chapterTitle.setTextColor(if (isCurrent) onSecondaryContainer else onSurface)

                val startSec = seg.startTimeSeconds.toLong()
                val endSec = chapters.getOrNull(position + 1)?.startTimeSeconds?.toLong()
                    ?.takeIf { it > startSec }
                    ?: durationSeconds.takeIf { it > startSec }
                val startStr = Localization.getDurationString(startSec)
                val rangeStr = if (endSec != null) {
                    "$startStr – ${Localization.getDurationString(endSec)}"
                } else {
                    startStr
                }
                timeRange.text = rangeStr
                timeRange.setTextColor(if (isCurrent) primary else onSurfaceVariant)

                row.setBackgroundResource(R.drawable.bg_m3_about_badge)
                row.backgroundTintList = ColorStateList.valueOf(
                    if (isCurrent) secondaryContainer else Color.TRANSPARENT
                )

                row.setOnClickListener {
                    val targetMs = seg.startTimeSeconds * 1000L
                    onSeek(targetMs)
                    Toast.makeText(
                        activity,
                        "${seg.title.ifBlank { startStr }} ($startStr)",
                        Toast.LENGTH_SHORT
                    ).show()
                    dialog.dismiss()
                }
            }
        }

        if (currentIndex > 0) {
            recycler.scrollToPosition(currentIndex)
        }
        root.addView(recycler)

        dialog.setContentView(root)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                ?.let { sheet ->
                    sheet.backgroundTintList = ColorStateList.valueOf(surfaceColor)
                    if (recycler.height > maxListHeight) {
                        recycler.layoutParams =
                            recycler.layoutParams.apply { height = maxListHeight }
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
}
