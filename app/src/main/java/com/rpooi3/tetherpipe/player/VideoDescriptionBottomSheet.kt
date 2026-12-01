/*
 * SPDX-FileCopyrightText: 2026 TetherPlay contributors
 * Material 3 draggable Description Bottom Sheet for the Video Play Screen
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.player

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.text.HtmlCompat
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.FragmentActivity
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import io.reactivex.rxjava3.disposables.CompositeDisposable
import org.schabi.newpipe.R
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.util.Localization
import org.schabi.newpipe.util.NavigationHelper
import org.schabi.newpipe.util.ThemeHelper
import org.schabi.newpipe.util.external_communication.ShareUtils
import org.schabi.newpipe.util.text.TextLinkifier

/**
 * In-place draggable Material 3 Description Bottom Sheet matching ShortsCommentsBottomSheet.
 * Shows full video title, Likes / Views / Upload date stat cards, linkified description with
 * clickable URLs & timestamps, tags, and stream metadata.
 */
object VideoDescriptionBottomSheet {

    @JvmStatic
    fun show(activity: FragmentActivity?, info: StreamInfo?) {
        if (activity == null || info == null) return
        if (activity.isFinishing || activity.isDestroyed) return

        val dialog = BottomSheetDialog(activity, R.style.ThemeOverlay_TetherPipe_BottomSheetDialog)
        val disposables = CompositeDisposable()
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val surfaceColor = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorSurfaceContainerLow
        )
        val surfaceHigh = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorSurfaceContainerHigh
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
        val secondaryContainer = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorSecondaryContainer
        )
        val onSecondaryContainer = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorOnSecondaryContainer
        )
        val outlineVariant = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorOutlineVariant
        )

        val sheetHeight = (activity.resources.displayMetrics.heightPixels * 0.72f).toInt()
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                sheetHeight
            )
            setPadding(0, dp(10), 0, 0)
        }

        // Drag handle pill
        val handle = View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(8)
            }
            setBackgroundResource(R.drawable.bg_m3_about_badge)
            backgroundTintList = ColorStateList.valueOf(onSurfaceVariant).withAlpha(90)
        }
        root.addView(handle)

        // Header row: "Description" + Copy + Close
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(2), dp(10), dp(8))
        }
        val headerTitle = TextView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            text = activity.getString(R.string.player_description_card_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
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
        header.addView(headerTitle)
        header.addView(closeBtn)
        root.addView(header)

        // Subtle divider
        root.addView(
            View(activity).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (0.75f * density).toInt().coerceAtLeast(1)
                )
                setBackgroundColor(outlineVariant)
                alpha = 0.45f
            }
        )

        val scroll = NestedScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            isFillViewport = true
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(28))
        }

        // Full video title
        val titleTv = TextView(activity).apply {
            text = info.name.orEmpty()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(onSurface)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextIsSelectable(true)
            setOnLongClickListener {
                ShareUtils.copyToClipboard(activity, info.name.orEmpty())
                true
            }
        }
        content.addView(titleTv)

        // Stat cards row: Likes · Views · Upload Date
        val statsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14)
                bottomMargin = dp(14)
            }
        }

        fun addStatCard(value: String, label: String) {
            if (value.isBlank()) return
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    marginStart = dp(4)
                    marginEnd = dp(4)
                }
                setBackgroundResource(R.drawable.bg_m3_about_badge)
                backgroundTintList = ColorStateList.valueOf(surfaceHigh)
                setPadding(dp(10), dp(10), dp(10), dp(10))
            }
            card.addView(
                TextView(activity).apply {
                    text = value
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setTextColor(onSurface)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    gravity = Gravity.CENTER
                    maxLines = 1
                }
            )
            card.addView(
                TextView(activity).apply {
                    text = label
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    setTextColor(onSurfaceVariant)
                    gravity = Gravity.CENTER
                    maxLines = 1
                }
            )
            statsRow.addView(card)
        }

        if (info.likeCount >= 0) {
            addStatCard(
                Localization.shortCount(activity, info.likeCount),
                activity.getString(R.string.description_stat_likes)
            )
        }
        if (info.viewCount >= 0) {
            addStatCard(
                Localization.shortCount(activity, info.viewCount),
                activity.getString(R.string.description_stat_views)
            )
        }
        val uploadDateStr = info.uploadDate?.offsetDateTime()?.let {
            java.time.format.DateTimeFormatter
                .ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
                .withLocale(Localization.getAppLocale())
                .format(it)
        } ?: info.textualUploadDate.orEmpty()
        if (uploadDateStr.isNotBlank()) {
            addStatCard(
                uploadDateStr,
                activity.getString(R.string.description_stat_published)
            )
        }
        if (statsRow.childCount > 0) {
            content.addView(statsRow)
        }

        // Description body card
        val descCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setBackgroundResource(R.drawable.bg_m3_about_badge)
            backgroundTintList = ColorStateList.valueOf(surfaceHigh)
            setPadding(dp(14), dp(12), dp(14), dp(14))
        }

        val descTv = TextView(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(onSurface)
            setLinkTextColor(primary)
            setLineSpacing(dp(3).toFloat(), 1f)
            setTextIsSelectable(true)
        }
        val description = info.description ?: Description.EMPTY_DESCRIPTION
        if (description.content().isNullOrBlank()) {
            descTv.setText(R.string.description_empty_message)
            descTv.setTextColor(onSurfaceVariant)
        } else {
            try {
                TextLinkifier.fromDescription(
                    descTv,
                    description,
                    HtmlCompat.FROM_HTML_MODE_COMPACT,
                    info.service,
                    info.url,
                    disposables,
                    TextLinkifier.SET_LINK_MOVEMENT_METHOD
                )
            } catch (_: Throwable) {
                descTv.text = HtmlCompat.fromHtml(
                    description.content().orEmpty(),
                    HtmlCompat.FROM_HTML_MODE_COMPACT
                ).trim()
            }
        }
        descCard.addView(descTv)
        content.addView(descCard)

        // Metadata rows (Category / Licence / Language / Age limit)
        val metaLines = mutableListOf<Pair<String, String>>()
        if (!info.category.isNullOrBlank()) {
            metaLines.add(activity.getString(R.string.metadata_category) to info.category)
        }
        if (!info.licence.isNullOrBlank()) {
            metaLines.add(activity.getString(R.string.metadata_licence) to info.licence)
        }
        if (info.languageInfo != null) {
            val lang = info.languageInfo.getDisplayLanguage(Localization.getAppLocale())
            if (!lang.isNullOrBlank()) {
                metaLines.add(activity.getString(R.string.metadata_language) to lang)
            }
        }
        if (info.ageLimit != StreamExtractor.NO_AGE_LIMIT) {
            metaLines.add(activity.getString(R.string.metadata_age_limit) to "${info.ageLimit}+")
        }

        if (metaLines.isNotEmpty()) {
            val metaContainer = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(14) }
            }
            metaLines.forEach { (label, value) ->
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(dp(2), dp(5), dp(2), dp(5))
                }
                row.addView(
                    TextView(activity).apply {
                        text = "$label: "
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        setTextColor(onSurfaceVariant)
                        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    }
                )
                row.addView(
                    TextView(activity).apply {
                        text = value
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        setTextColor(onSurface)
                    }
                )
                metaContainer.addView(row)
            }
            content.addView(metaContainer)
        }

        // Tags chips
        val tags = info.tags.orEmpty().filter { it.isNotBlank() }.take(16)
        if (tags.isNotEmpty()) {
            val chipGroup = ChipGroup(activity).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(12) }
            }
            tags.forEach { tag ->
                val chip = Chip(activity).apply {
                    text = "#$tag"
                    chipCornerRadius = dp(16).toFloat()
                    chipStrokeWidth = 0f
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    chipBackgroundColor = ColorStateList.valueOf(secondaryContainer)
                    setTextColor(onSecondaryContainer)
                    setOnClickListener {
                        dialog.dismiss()
                        NavigationHelper.openSearch(
                            activity,
                            info.serviceId,
                            tag
                        )
                    }
                }
                chipGroup.addView(chip)
            }
            content.addView(chipGroup)
        }

        scroll.addView(content)
        root.addView(scroll)

        dialog.setContentView(root)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                ?.let { sheet ->
                    sheet.backgroundTintList = ColorStateList.valueOf(surfaceColor)
                    BottomSheetBehavior.from(sheet).apply {
                        peekHeight = sheetHeight
                        state = BottomSheetBehavior.STATE_EXPANDED
                        skipCollapsed = true
                    }
                }
        }
        dialog.setOnDismissListener { disposables.clear() }
        dialog.window?.decorView?.setBackgroundColor(Color.TRANSPARENT)
        dialog.show()
    }
}
