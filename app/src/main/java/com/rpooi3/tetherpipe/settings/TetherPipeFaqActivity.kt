/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.card.MaterialCardView
import org.schabi.newpipe.R
import org.schabi.newpipe.util.ThemeHelper

class TetherPipeFaqActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeHelper.setTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tetherpipe_faq)

        val toolbar = findViewById<MaterialToolbar>(R.id.faq_toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setHomeAsUpIndicator(R.drawable.ic_nav_back_custom)
        toolbar.setNavigationOnClickListener { finish() }

        val container = findViewById<LinearLayout>(R.id.faq_items_container)
        val density = resources.displayMetrics.density

        val items = listOf(
            R.string.tetherpipe_faq_q1 to R.string.tetherpipe_faq_a1,
            R.string.tetherpipe_faq_q2 to R.string.tetherpipe_faq_a2,
            R.string.tetherpipe_faq_q3 to R.string.tetherpipe_faq_a3,
            R.string.tetherpipe_faq_q4 to R.string.tetherpipe_faq_a4,
            R.string.tetherpipe_faq_q5 to R.string.tetherpipe_faq_a5
        )

        items.forEach { (qRes, aRes) ->
            val card = MaterialCardView(this).apply {
                radius = 16 * density
                cardElevation = 1 * density
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (12 * density).toInt()
                }
            }
            val inner = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                val pad = (16 * density).toInt()
                setPadding(pad, pad, pad, pad)
            }
            val qView = TextView(this).apply {
                setText(qRes)
                textSize = 16f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            val aView = TextView(this).apply {
                setText(aRes)
                textSize = 14f
                alpha = 0.85f
                setPadding(0, (6 * density).toInt(), 0, 0)
            }
            inner.addView(qView)
            inner.addView(aView)
            card.addView(inner)
            container.addView(card)
        }
    }

    companion object {
        @JvmStatic
        fun createIntent(context: Context): Intent =
            Intent(context, TetherPipeFaqActivity::class.java)
    }
}
