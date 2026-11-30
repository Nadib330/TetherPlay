/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * Ported from Metroloop AccountSettings.kt (https://github.com/Nadib330/Metroloop) (GPL-3.0)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.rpooi3.tetherpipe.auth.YouTubeAuthManager
import com.rpooi3.tetherpipe.auth.YouTubeLoginActivity
import com.rpooi3.tetherpipe.subscriptions.YouTubeSubscriptionSyncManager
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import org.schabi.newpipe.BuildConfig
import org.schabi.newpipe.R
import org.schabi.newpipe.util.NavigationHelper
import org.schabi.newpipe.util.image.CoilHelper

class AccountMenuPopupDialog : DialogFragment() {

    private var tokenRevealed = false
    private val disposables = CompositeDisposable()

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = Dialog(requireContext(), theme)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.55f)
        }
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.dialog_account_menu, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        bindState(view)
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            val dm = resources.displayMetrics
            val maxW = (420 * dm.density).toInt()
            val targetW = (dm.widthPixels - (32 * dm.density).toInt()).coerceAtMost(maxW)
            setLayout(targetW, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }
        view?.let { bindState(it) }
    }

    override fun onDestroyView() {
        disposables.clear()
        super.onDestroyView()
    }

    private fun bindState(root: View) {
        val ctx = requireContext()
        val loggedIn = YouTubeAuthManager.isLoggedIn(ctx)

        root.findViewById<ImageButton>(R.id.popup_close_button).setOnClickListener { dismiss() }

        val avatar = root.findViewById<ShapeableImageView>(R.id.popup_account_avatar)
        val nameTv = root.findViewById<TextView>(R.id.popup_account_name)
        val subtitleTv = root.findViewById<TextView>(R.id.popup_account_subtitle)
        val authBtn = root.findViewById<MaterialButton>(R.id.popup_auth_action_button)
        val accountRow = root.findViewById<View>(R.id.popup_account_row)
        val switchChannelRow = root.findViewById<View>(R.id.popup_switch_channel_row)

        val tokenRow = root.findViewById<View>(R.id.popup_token_row)
        val tokenTitle = root.findViewById<TextView>(R.id.popup_token_title)
        val tokenSubtitle = root.findViewById<TextView>(R.id.popup_token_subtitle)

        val togglesGroup = root.findViewById<View>(R.id.popup_toggles_group)
        val useHomeSwitch = root.findViewById<MaterialSwitch>(R.id.popup_use_home_switch)
        val autoSyncSwitch = root.findViewById<MaterialSwitch>(R.id.popup_auto_sync_switch)
        val syncNowRow = root.findViewById<View>(R.id.popup_sync_now_row)
        val syncNowSubtitle = root.findViewById<TextView>(R.id.popup_sync_now_subtitle)
        val syncProgress = root.findViewById<CircularProgressIndicator>(R.id.popup_sync_progress)

        if (loggedIn) {
            val accName = YouTubeAuthManager.getAccountName(ctx)
                .ifBlank { getString(R.string.youtube_account_category_title) }
            val handle = YouTubeAuthManager.getAccountHandle(ctx)
            val email = YouTubeAuthManager.getAccountEmail(ctx)
            val avatarUrl = YouTubeAuthManager.getAccountAvatar(ctx)

            nameTv.text = accName
            subtitleTv.text = when {
                handle.isNotBlank() -> handle
                email.isNotBlank() -> email
                else -> getString(R.string.youtube_account_category_title)
            }
            if (avatarUrl.isNotBlank()) {
                CoilHelper.loadAvatar(avatar, avatarUrl)
            } else {
                avatar.setImageResource(R.drawable.ic_account_circle)
            }

            authBtn.setText(R.string.popup_log_out)
            authBtn.setOnClickListener { showMetroloopLogoutDialog(ctx) }

            accountRow.setOnClickListener {
                dismiss()
                startActivity(YouTubeLoginActivity.createIntent(ctx, switchChannel = true))
            }

            switchChannelRow.visibility = View.VISIBLE
            switchChannelRow.setOnClickListener {
                dismiss()
                startActivity(YouTubeLoginActivity.createIntent(ctx, switchChannel = true))
            }

            // Metroloop 2-tap token reveal pattern
            tokenTitle.setText(R.string.youtube_token_login_title)
            tokenSubtitle.text = if (tokenRevealed) {
                getString(R.string.popup_token_shown_hint)
            } else {
                getString(R.string.popup_tap_to_show_token)
            }
            tokenRow.setOnClickListener {
                if (!tokenRevealed) {
                    tokenRevealed = true
                    tokenSubtitle.text = getString(R.string.popup_token_shown_hint)
                } else {
                    dismiss()
                    startActivity(
                        YouTubeLoginActivity.createIntent(
                            ctx,
                            openTokenLogin = true,
                            showCurrentToken = true
                        )
                    )
                }
            }

            togglesGroup.visibility = View.VISIBLE
            useHomeSwitch.setOnCheckedChangeListener(null)
            useHomeSwitch.isChecked = YouTubeAuthManager.useLoginForBrowse(ctx)
            useHomeSwitch.setOnCheckedChangeListener { _, isChecked ->
                YouTubeAuthManager.setUseLoginForBrowse(ctx, isChecked)
            }
            root.findViewById<View>(R.id.popup_use_home_row).setOnClickListener {
                useHomeSwitch.toggle()
            }

            autoSyncSwitch.setOnCheckedChangeListener(null)
            autoSyncSwitch.isChecked = YouTubeAuthManager.isSubscriptionSyncEnabled(ctx)
            autoSyncSwitch.setOnCheckedChangeListener { _, isChecked ->
                YouTubeAuthManager.setSubscriptionSyncEnabled(ctx, isChecked)
                if (isChecked) {
                    triggerSyncNow(ctx, syncProgress, syncNowSubtitle)
                }
            }
            root.findViewById<View>(R.id.popup_auto_sync_row).setOnClickListener {
                autoSyncSwitch.toggle()
            }

            syncNowRow.setOnClickListener {
                triggerSyncNow(ctx, syncProgress, syncNowSubtitle)
            }
        } else {
            tokenRevealed = false
            avatar.setImageResource(R.drawable.ic_account_circle)
            nameTv.setText(R.string.popup_sign_in)
            subtitleTv.setText(R.string.youtube_tap_to_sign_in)
            authBtn.setText(R.string.popup_sign_in)

            val launchSignIn = View.OnClickListener {
                dismiss()
                startActivity(YouTubeLoginActivity.createIntent(ctx))
            }
            authBtn.setOnClickListener(launchSignIn)
            accountRow.setOnClickListener(launchSignIn)
            switchChannelRow.visibility = View.GONE

            tokenTitle.setText(R.string.youtube_token_login_title)
            tokenSubtitle.setText(R.string.youtube_token_login_summary)
            tokenRow.setOnClickListener {
                dismiss()
                startActivity(
                    YouTubeLoginActivity.createIntent(
                        ctx,
                        openTokenLogin = true,
                        showCurrentToken = false
                    )
                )
            }
            togglesGroup.visibility = View.GONE
        }

        root.findViewById<View>(R.id.popup_settings_row).setOnClickListener {
            dismiss()
            NavigationHelper.openSettings(ctx)
        }
        root.findViewById<View>(R.id.popup_downloads_row).setOnClickListener {
            dismiss()
            NavigationHelper.openDownloads(requireActivity())
        }
        root.findViewById<View>(R.id.popup_history_row).setOnClickListener {
            val fm = activity?.supportFragmentManager
            dismiss()
            if (fm != null) {
                NavigationHelper.openStatisticFragment(fm)
            }
        }
        root.findViewById<TextView>(R.id.popup_about_version).text =
            "${getString(R.string.app_name)} ${BuildConfig.VERSION_NAME}"
        root.findViewById<View>(R.id.popup_about_row).setOnClickListener {
            dismiss()
            NavigationHelper.openAbout(ctx)
        }
    }

    private fun triggerSyncNow(
        ctx: Context,
        progress: CircularProgressIndicator,
        subtitle: TextView
    ) {
        progress.visibility = View.VISIBLE
        subtitle.setText(R.string.youtube_sync_in_progress)
        val appContext = ctx.applicationContext
        disposables.add(
            YouTubeSubscriptionSyncManager.syncFromYouTube(appContext, force = true)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(
                    { count ->
                        progress.visibility = View.GONE
                        subtitle.text = appContext.getString(R.string.youtube_sync_complete, count)
                        Toast.makeText(
                            appContext,
                            appContext.getString(R.string.youtube_sync_complete, count),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    { err ->
                        progress.visibility = View.GONE
                        subtitle.setText(R.string.popup_sync_now_summary)
                        Toast.makeText(
                            appContext,
                            appContext.getString(
                                R.string.youtube_sync_failed,
                                err.message ?: "Unknown error"
                            ),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                )
        )
    }

    /**
     * Ported from Metroloop AccountSettings: offers Clear Data vs Keep Data on logout.
     */
    private fun showMetroloopLogoutDialog(ctx: Context) {
        val appContext = ctx.applicationContext
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.popup_logout_dialog_title)
            .setMessage(R.string.popup_logout_dialog_message)
            .setPositiveButton(R.string.popup_logout_clear_data) { _, _ ->
                disposables.add(
                    YouTubeSubscriptionSyncManager.logoutAndClearData(appContext)
                        .observeOn(AndroidSchedulers.mainThread())
                        .subscribe(
                            {
                                Toast.makeText(
                                    appContext,
                                    R.string.youtube_signed_out_toast,
                                    Toast.LENGTH_SHORT
                                ).show()
                                dismissAllowingStateLoss()
                            },
                            { dismissAllowingStateLoss() }
                        )
                )
            }
            .setNeutralButton(R.string.popup_logout_keep_data) { _, _ ->
                YouTubeSubscriptionSyncManager.logoutKeepData(appContext)
                Toast.makeText(
                    appContext,
                    R.string.youtube_signed_out_toast,
                    Toast.LENGTH_SHORT
                ).show()
                dismissAllowingStateLoss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    companion object {
        private const val TAG = "AccountMenuPopupDialog"

        @JvmStatic
        fun show(activity: androidx.fragment.app.FragmentActivity) {
            show(activity.supportFragmentManager)
        }

        @JvmStatic
        fun show(fragmentManager: FragmentManager) {
            if (fragmentManager.findFragmentByTag(TAG) != null) return
            AccountMenuPopupDialog().show(fragmentManager, TAG)
        }
    }
}
