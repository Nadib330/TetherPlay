/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * Visual design inspired by Metroloop AboutScreen.kt (https://github.com/Nadib330/Metroloop)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.about

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.rpooi3.tetherpipe.settings.TetherPipeFaqActivity
import org.schabi.newpipe.BuildConfig
import org.schabi.newpipe.R
import org.schabi.newpipe.util.ThemeHelper
import org.schabi.newpipe.util.external_communication.ShareUtils

class TetherPipeAboutActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeHelper.setTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tetherpipe_about)

        val toolbar = findViewById<MaterialToolbar>(R.id.about_toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setHomeAsUpIndicator(R.drawable.ic_nav_back_custom)
        toolbar.setNavigationOnClickListener { finish() }

        findViewById<TextView>(R.id.about_version_badge).text = BuildConfig.VERSION_NAME

        findViewById<View>(R.id.about_app_card).setOnClickListener {
            ShareUtils.openUrlInBrowser(this, APP_GITHUB_REPO_URL)
        }

        findViewById<MaterialButton>(R.id.about_github_button).setOnClickListener {
            ShareUtils.openUrlInBrowser(this, APP_GITHUB_REPO_URL)
        }

        findViewById<MaterialButton>(R.id.about_website_button).setOnClickListener {
            ShareUtils.openUrlInBrowser(this, DEVELOPER_WEBSITE_URL)
        }

        findViewById<View>(R.id.about_row_metroloop).setOnClickListener {
            ShareUtils.openUrlInBrowser(this, METROLOOP_GITHUB_URL)
        }

        findViewById<View>(R.id.about_row_newpipe).setOnClickListener {
            ShareUtils.openUrlInBrowser(this, NEWPIPE_GITHUB_URL)
        }

        findViewById<View>(R.id.about_row_litube).setOnClickListener {
            ShareUtils.openUrlInBrowser(this, LITUBE_GITHUB_URL)
        }

        findViewById<View>(R.id.about_row_metrolist).setOnClickListener {
            ShareUtils.openUrlInBrowser(this, METROLIST_GITHUB_URL)
        }

        findViewById<View>(R.id.about_row_faq).setOnClickListener {
            startActivity(TetherPipeFaqActivity.createIntent(this))
        }

        findViewById<View>(R.id.about_row_licenses).setOnClickListener {
            startActivity(TetherPipeLicensesActivity.createIntent(this))
        }
    }

    companion object {
        private const val APP_GITHUB_REPO_URL = "https://github.com/Nadib330/TetherPlay"
        private const val DEVELOPER_WEBSITE_URL = "https://rpooi3.42web.io"
        private const val METROLOOP_GITHUB_URL = "https://github.com/Nadib330/Metroloop"
        private const val NEWPIPE_GITHUB_URL = "https://github.com/TeamNewPipe/NewPipe"
        private const val LITUBE_GITHUB_URL = "https://github.com/HydeYYHH/litube"
        private const val METROLIST_GITHUB_URL = "https://github.com/MetrolistGroup/Metrolist"

        @JvmStatic
        fun createIntent(context: Context): Intent =
            Intent(context, TetherPipeAboutActivity::class.java)
    }
}
