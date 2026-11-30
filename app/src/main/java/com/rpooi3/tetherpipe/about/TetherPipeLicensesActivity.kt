/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.about

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.schabi.newpipe.R
import org.schabi.newpipe.util.ThemeHelper
import org.schabi.newpipe.util.external_communication.ShareUtils

class TetherPipeLicensesActivity : AppCompatActivity() {

    private data class OpenSourceLibrary(
        val name: String,
        val author: String,
        val spdx: String,
        val url: String,
        val notice: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeHelper.setTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tetherpipe_licenses)

        val toolbar = findViewById<MaterialToolbar>(R.id.licenses_toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setHomeAsUpIndicator(R.drawable.ic_nav_back_custom)
        toolbar.setNavigationOnClickListener { finish() }

        findViewById<MaterialButton>(R.id.licenses_read_gpl_button).setOnClickListener {
            showLicenseDialog(
                title = "GNU General Public License v3.0",
                body = GPL_3_SUMMARY,
                websiteUrl = "https://www.gnu.org/licenses/gpl-3.0.en.html"
            )
        }

        val recyclerView = findViewById<RecyclerView>(R.id.licenses_recycler_view)
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = LicensesAdapter(BUNDLED_LIBRARIES) { lib ->
            showLicenseDialog(
                title = "${lib.name} (${lib.spdx})",
                body = "${lib.author}\n\n${lib.notice}",
                websiteUrl = lib.url
            )
        }
    }

    private fun showLicenseDialog(title: String, body: String, websiteUrl: String) {
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val scroll = ScrollView(this)
        val tv = TextView(this).apply {
            text = body
            textSize = 13.5f
            setLineSpacing(0f, 1.25f)
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        scroll.addView(tv)

        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(scroll)
            .setNeutralButton(R.string.licenses_open_website) { _, _ ->
                ShareUtils.openUrlInBrowser(this, websiteUrl)
            }
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private class LicensesAdapter(
        private val items: List<OpenSourceLibrary>,
        private val onClick: (OpenSourceLibrary) -> Unit
    ) : RecyclerView.Adapter<LicensesAdapter.VH>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_tetherpipe_license, parent, false)
            return VH(view)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val lib = items[position]
            holder.name.text = lib.name
            holder.author.text = lib.author
            holder.spdx.text = lib.spdx
            holder.itemView.setOnClickListener { onClick(lib) }
        }

        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val name: TextView = view.findViewById(R.id.license_lib_name)
            val author: TextView = view.findViewById(R.id.license_lib_author)
            val spdx: TextView = view.findViewById(R.id.license_lib_spdx)
        }
    }

    companion object {
        @JvmStatic
        fun createIntent(context: Context): Intent =
            Intent(context, TetherPipeLicensesActivity::class.java)

        private const val GPL_3_SUMMARY =
            "TetherPlay is free software: you can redistribute it and/or modify it under the terms of " +
                "the GNU General Public License as published by the Free Software Foundation, either " +
                "version 3 of the License, or (at your option) any later version.\n\n" +
                "TetherPlay is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; " +
                "without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. " +
                "See the GNU General Public License for more details.\n\n" +
                "Built upon NewPipe (NewPipe e.V.), with YouTube InnerTube authentication and Material 3 " +
                "design inspiration from Metroloop and Metrolist (all licensed under GPL-3.0-or-later)."

        private val BUNDLED_LIBRARIES = listOf(
            OpenSourceLibrary(
                name = "NewPipe",
                author = "TeamNewPipe / NewPipe e.V.",
                spdx = "GPL-3.0",
                url = "https://github.com/TeamNewPipe/NewPipe",
                notice = "Core video streaming client architecture, local playlists, downloads, and playback engine."
            ),
            OpenSourceLibrary(
                name = "NewPipeExtractor",
                author = "TeamNewPipe",
                spdx = "GPL-3.0",
                url = "https://github.com/TeamNewPipe/NewPipeExtractor",
                notice = "Media extraction library for YouTube streams, channels, comments, and search."
            ),
            OpenSourceLibrary(
                name = "LiTube",
                author = "HydeYYHH",
                spdx = "GPL-3.0",
                url = "https://github.com/HydeYYHH/litube",
                notice = "Floating mini-player layout math & chrome, video player controls design, and vertical Shorts player architecture."
            ),
            OpenSourceLibrary(
                name = "Metroloop",
                author = "rpooi3",
                spdx = "GPL-3.0",
                url = "https://github.com/Nadib330/Metroloop",
                notice = "Material 3 Expressive design inspiration and YouTube InnerTube authentication flow."
            ),
            OpenSourceLibrary(
                name = "Metrolist",
                author = "MetrolistGroup",
                spdx = "GPL-3.0",
                url = "https://github.com/MetrolistGroup/Metrolist",
                notice = "YouTube InnerTube account and token sign-in concepts."
            ),
            OpenSourceLibrary(
                name = "AndroidX Media3 / ExoPlayer",
                author = "Google / Android Open Source Project",
                spdx = "Apache-2.0",
                url = "https://github.com/androidx/media",
                notice = "Adaptive media playback engine supporting DASH, HLS, subtitles, and background playback."
            ),
            OpenSourceLibrary(
                name = "Material Components for Android",
                author = "Google",
                spdx = "Apache-2.0",
                url = "https://github.com/material-components/material-components-android",
                notice = "Material 3 / Material You UI components, dynamic color, cards, switches, and navigation."
            ),
            OpenSourceLibrary(
                name = "OkHttp",
                author = "Square, Inc.",
                spdx = "Apache-2.0",
                url = "https://square.github.io/okhttp/",
                notice = "HTTP/2 networking client used for media extraction and YouTube InnerTube requests."
            ),
            OpenSourceLibrary(
                name = "Coil",
                author = "Coil Contributors",
                spdx = "Apache-2.0",
                url = "https://github.com/coil-kt/coil",
                notice = "Kotlin-first image loading library for thumbnails and channel avatars."
            ),
            OpenSourceLibrary(
                name = "RxJava & RxAndroid",
                author = "ReactiveX Contributors",
                spdx = "Apache-2.0",
                url = "https://github.com/ReactiveX/RxJava",
                notice = "Reactive asynchronous streams for UI state, database updates, and network pipelines."
            ),
            OpenSourceLibrary(
                name = "AndroidX Room & Lifecycle",
                author = "Google / Android Open Source Project",
                spdx = "Apache-2.0",
                url = "https://developer.android.com/jetpack/androidx",
                notice = "SQLite persistence for local watch history, subscriptions, bookmarks, and search history."
            ),
            OpenSourceLibrary(
                name = "kotlinx.serialization",
                author = "JetBrains s.r.o.",
                spdx = "Apache-2.0",
                url = "https://github.com/Kotlin/kotlinx.serialization",
                notice = "Kotlin JSON serialization and parsing for YouTube InnerTube API payloads."
            ),
            OpenSourceLibrary(
                name = "Jsoup",
                author = "Jonathan Hedley",
                spdx = "MIT",
                url = "https://jsoup.org/",
                notice = "HTML parsing utilities."
            )
        )
    }
}
