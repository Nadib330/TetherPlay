/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.settings

import android.os.Bundle
import android.widget.Toast
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rpooi3.tetherpipe.auth.YouTubeAuthManager
import com.rpooi3.tetherpipe.auth.YouTubeLoginActivity
import com.rpooi3.tetherpipe.subscriptions.YouTubeSubscriptionSyncManager
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import org.schabi.newpipe.R
import org.schabi.newpipe.settings.BasePreferenceFragment

class YouTubeAccountSettingsFragment : BasePreferenceFragment() {

    private val disposables = CompositeDisposable()

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResourceRegistry()
        setupListeners()
        refreshAccountUi()
    }

    override fun onResume() {
        super.onResume()
        refreshAccountUi()
    }

    private fun setupListeners() {
        findPreference<Preference>("yt_account_status_pref")?.setOnPreferenceClickListener {
            if (!YouTubeAuthManager.isLoggedIn(requireContext())) {
                startActivity(YouTubeLoginActivity.createIntent(requireContext()))
            } else {
                startActivity(YouTubeLoginActivity.createIntent(requireContext(), switchChannel = true))
            }
            true
        }

        findPreference<Preference>("yt_sign_in_pref")?.setOnPreferenceClickListener {
            startActivity(YouTubeLoginActivity.createIntent(requireContext()))
            true
        }

        findPreference<Preference>("yt_token_login_pref")?.setOnPreferenceClickListener {
            val loggedIn = YouTubeAuthManager.isLoggedIn(requireContext())
            startActivity(
                YouTubeLoginActivity.createIntent(
                    requireContext(),
                    openTokenLogin = true,
                    showCurrentToken = loggedIn
                )
            )
            true
        }

        findPreference<Preference>("yt_switch_channel_pref")?.setOnPreferenceClickListener {
            startActivity(YouTubeLoginActivity.createIntent(requireContext(), switchChannel = true))
            true
        }

        findPreference<Preference>("yt_sign_out_pref")?.setOnPreferenceClickListener {
            val ctx = requireContext()
            val appCtx = ctx.applicationContext
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.popup_logout_dialog_title)
                .setMessage(R.string.popup_logout_dialog_message)
                .setPositiveButton(R.string.popup_logout_clear_data) { _, _ ->
                    disposables.add(
                        YouTubeSubscriptionSyncManager.logoutAndClearData(appCtx)
                            .observeOn(AndroidSchedulers.mainThread())
                            .subscribe({
                                Toast.makeText(appCtx, R.string.youtube_signed_out_toast, Toast.LENGTH_SHORT).show()
                                refreshAccountUi()
                            }, {
                                refreshAccountUi()
                            })
                    )
                }
                .setNeutralButton(R.string.popup_logout_keep_data) { _, _ ->
                    YouTubeSubscriptionSyncManager.logoutKeepData(appCtx)
                    Toast.makeText(appCtx, R.string.youtube_signed_out_toast, Toast.LENGTH_SHORT).show()
                    refreshAccountUi()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            true
        }

        findPreference<SwitchPreferenceCompat>(getString(R.string.youtube_use_login_browse_key))
            ?.setOnPreferenceChangeListener { _, _ ->
                view?.post { YouTubeAuthManager.syncToDownloader(requireContext()) }
                true
            }

        findPreference<Preference>("yt_sync_now_pref")?.setOnPreferenceClickListener {
            val ctx = requireContext()
            if (!YouTubeAuthManager.isLoggedIn(ctx)) {
                startActivity(YouTubeLoginActivity.createIntent(ctx))
                return@setOnPreferenceClickListener true
            }
            Toast.makeText(ctx, R.string.youtube_sync_in_progress, Toast.LENGTH_SHORT).show()
            disposables.add(
                YouTubeSubscriptionSyncManager.syncFromYouTube(ctx, force = true)
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe({ count ->
                        Toast.makeText(
                            ctx,
                            getString(R.string.youtube_sync_complete, count),
                            Toast.LENGTH_SHORT
                        ).show()
                    }, { err ->
                        Toast.makeText(
                            ctx,
                            getString(R.string.youtube_sync_failed, err.message ?: "Error"),
                            Toast.LENGTH_LONG
                        ).show()
                    })
            )
            true
        }
    }

    private fun refreshAccountUi() {
        val ctx = context ?: return
        val loggedIn = YouTubeAuthManager.isLoggedIn(ctx)

        val statusPref = findPreference<Preference>("yt_account_status_pref")
        val signInPref = findPreference<Preference>("yt_sign_in_pref")
        val switchPref = findPreference<Preference>("yt_switch_channel_pref")
        val signOutPref = findPreference<Preference>("yt_sign_out_pref")
        val syncNowPref = findPreference<Preference>("yt_sync_now_pref")

        if (loggedIn) {
            val name = YouTubeAuthManager.getAccountName(ctx).ifBlank { "YouTube Account" }
            val handle = YouTubeAuthManager.getAccountHandle(ctx)
            val email = YouTubeAuthManager.getAccountEmail(ctx)
            val details = listOf(handle, email).filter { it.isNotBlank() }.joinToString(" • ")
            statusPref?.title = name
            statusPref?.summary = details.ifBlank { getString(R.string.youtube_switch_channel_title) }
        } else {
            statusPref?.setTitle(R.string.youtube_not_signed_in)
            statusPref?.setSummary(R.string.youtube_tap_to_sign_in)
        }

        signInPref?.isVisible = !loggedIn
        switchPref?.isVisible = loggedIn
        signOutPref?.isVisible = loggedIn
        syncNowPref?.isEnabled = loggedIn
    }

    override fun onDestroy() {
        disposables.clear()
        super.onDestroy()
    }
}
