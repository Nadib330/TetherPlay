/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * Visual design inspired by Metroloop Material3SettingsGroup.kt
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.settings

import android.annotation.SuppressLint
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceGroupAdapter
import androidx.preference.PreferenceScreen
import androidx.preference.PreferenceViewHolder
import androidx.preference.TwoStatePreference
import org.schabi.newpipe.R

/**
 * Applies Metroloop Material 3 Expressive segmented card corners (24dp outer / 6dp inner, 4dp gaps)
 * and 40dp primary-tinted icon badges across every preference screen.
 */
@SuppressLint("RestrictedApi")
class M3ExpressivePreferenceAdapter(
    preferenceGroup: PreferenceGroup
) : PreferenceGroupAdapter(preferenceGroup) {

    override fun onBindViewHolder(holder: PreferenceViewHolder, position: Int) {
        super.onBindViewHolder(holder, position)
        val pref = getItem(position) ?: return
        if (pref is PreferenceCategory) return

        val card = holder.findViewById(R.id.pref_card_container) ?: return
        val prevIsItem = position > 0 && getItem(position - 1) !is PreferenceCategory
        val nextIsItem = position < itemCount - 1 && getItem(position + 1) !is PreferenceCategory

        val bgRes = when {
            !prevIsItem && !nextIsItem -> R.drawable.bg_m3_card_single
            !prevIsItem && nextIsItem -> R.drawable.bg_m3_card_top
            prevIsItem && nextIsItem -> R.drawable.bg_m3_card_middle
            else -> R.drawable.bg_m3_card_bottom
        }
        card.setBackgroundResource(bgRes)

        val density = holder.itemView.resources.displayMetrics.density
        val gapPx = (4 * density).toInt()
        val topPad = if (prevIsItem) gapPx else (2 * density).toInt()
        val bottomPad = if (nextIsItem) 0 else (6 * density).toInt()
        val sidePad = (16 * density).toInt()
        holder.itemView.setPadding(sidePad, topPad, sidePad, bottomPad)

        val iconFrame = holder.findViewById(R.id.icon_frame)
        if (iconFrame != null) {
            iconFrame.visibility = if (pref.icon != null) View.VISIBLE else View.GONE
        }

        val chevron = holder.findViewById(R.id.pref_chevron) as? ImageView
        if (chevron != null) {
            val widgetFrame = holder.findViewById(android.R.id.widget_frame) as? ViewGroup
            val hasWidget = widgetFrame != null && widgetFrame.childCount > 0 &&
                widgetFrame.visibility == View.VISIBLE
            val ctx = holder.itemView.context
            val isNavigable = pref is PreferenceScreen || pref.fragment != null ||
                pref.key == ctx.getString(R.string.about_pref_key) ||
                pref.key == ctx.getString(R.string.faq_pref_key) ||
                pref.key == ctx.getString(R.string.open_links_pref_key)
            chevron.visibility = if (isNavigable && !hasWidget && pref !is TwoStatePreference) {
                View.VISIBLE
            } else {
                View.GONE
            }
        }
    }
}
