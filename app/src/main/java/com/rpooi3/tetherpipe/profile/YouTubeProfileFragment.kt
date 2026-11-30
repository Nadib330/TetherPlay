/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.profile

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.materialswitch.MaterialSwitch
import com.rpooi3.tetherpipe.auth.YouTubeAuthManager
import com.rpooi3.tetherpipe.auth.YouTubeLoginActivity
import com.rpooi3.tetherpipe.likes.YouTubeLikedVideosFragment
import com.rpooi3.tetherpipe.subscriptions.YouTubeSubscriptionSyncManager
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.schedulers.Schedulers
import org.schabi.newpipe.R
import org.schabi.newpipe.database.history.model.StreamHistoryEntry
import org.schabi.newpipe.local.bookmark.BookmarkFragment
import org.schabi.newpipe.local.history.HistoryRecordManager
import org.schabi.newpipe.util.Localization
import org.schabi.newpipe.util.NavigationHelper
import org.schabi.newpipe.util.image.CoilHelper

class YouTubeProfileFragment : Fragment() {

    private lateinit var avatarView: ShapeableImageView
    private lateinit var nameText: TextView
    private lateinit var subtitleText: TextView
    private lateinit var topSettingsBtn: MaterialCardView

    private lateinit var signedInActions: LinearLayout
    private lateinit var switchAccountBtn: MaterialButton
    private lateinit var signOutBtn: MaterialButton

    private lateinit var signedOutActions: LinearLayout
    private lateinit var signInBtn: MaterialButton
    private lateinit var tokenLoginBtn: MaterialButton

    private lateinit var historyViewAllBtn: MaterialButton
    private lateinit var historyCarousel: RecyclerView
    private lateinit var historyEmptyText: TextView

    private lateinit var accountSyncCard: LinearLayout
    private lateinit var syncNowRow: LinearLayout
    private lateinit var syncStatusText: TextView
    private lateinit var syncProgress: ProgressBar
    private lateinit var tokenRow: LinearLayout
    private lateinit var switchBrowse: MaterialSwitch
    private lateinit var switchSync: MaterialSwitch

    private lateinit var rowBookmarks: LinearLayout
    private lateinit var rowLikedVideos: LinearLayout
    private lateinit var rowDownloads: LinearLayout
    private lateinit var rowHistory: LinearLayout

    private lateinit var historyAdapter: ProfileHistoryAdapter
    private lateinit var historyRecordManager: HistoryRecordManager
    private val disposables = CompositeDisposable()

    private val authListener: () -> Unit = {
        activity?.runOnUiThread {
            if (isAdded) bindAccountState()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val view = inflater.inflate(R.layout.fragment_youtube_profile, container, false)

        avatarView = view.findViewById(R.id.profile_avatar)
        nameText = view.findViewById(R.id.profile_name)
        subtitleText = view.findViewById(R.id.profile_subtitle)
        topSettingsBtn = view.findViewById(R.id.profile_top_settings_button)

        signedInActions = view.findViewById(R.id.profile_signed_in_actions)
        switchAccountBtn = view.findViewById(R.id.profile_switch_account_btn)
        signOutBtn = view.findViewById(R.id.profile_sign_out_btn)

        signedOutActions = view.findViewById(R.id.profile_signed_out_actions)
        signInBtn = view.findViewById(R.id.profile_sign_in_btn)
        tokenLoginBtn = view.findViewById(R.id.profile_token_login_btn)

        historyViewAllBtn = view.findViewById(R.id.profile_history_view_all_btn)
        historyCarousel = view.findViewById(R.id.profile_history_carousel)
        historyEmptyText = view.findViewById(R.id.profile_history_empty)

        accountSyncCard = view.findViewById(R.id.profile_account_sync_card)
        syncNowRow = view.findViewById(R.id.profile_row_sync_now)
        syncStatusText = view.findViewById(R.id.profile_sync_status_text)
        syncProgress = view.findViewById(R.id.profile_sync_progress)
        tokenRow = view.findViewById(R.id.profile_row_token)
        switchBrowse = view.findViewById(R.id.profile_switch_browse)
        switchSync = view.findViewById(R.id.profile_switch_sync)

        rowBookmarks = view.findViewById(R.id.profile_row_bookmarks)
        rowLikedVideos = view.findViewById(R.id.profile_row_liked_videos)
        rowDownloads = view.findViewById(R.id.profile_row_downloads)
        rowHistory = view.findViewById(R.id.profile_row_history)

        historyRecordManager = HistoryRecordManager(requireContext())
        setupHistoryCarousel()
        setupListeners()

        YouTubeAuthManager.addAuthListener(authListener)
        bindAccountState()
        observeWatchHistory()

        return view
    }

    override fun onResume() {
        super.onResume()
        bindAccountState()
    }

    override fun onDestroyView() {
        YouTubeAuthManager.removeAuthListener(authListener)
        disposables.clear()
        super.onDestroyView()
    }

    private fun setupHistoryCarousel() {
        historyAdapter = ProfileHistoryAdapter { entry ->
            val stream = entry.streamEntity
            NavigationHelper.openVideoDetailFragment(
                requireContext(),
                requireActivity().supportFragmentManager,
                stream.serviceId,
                stream.url,
                stream.title,
                null,
                false
            )
        }
        historyCarousel.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        historyCarousel.adapter = historyAdapter
    }

    private fun observeWatchHistory() {
        val d = historyRecordManager.getStreamHistorySortedById()
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ entries ->
                if (!isAdded) return@subscribe
                val distinct = entries.distinctBy { it.streamEntity.url }.take(12)
                historyAdapter.submitList(distinct)
                historyCarousel.visibility = if (distinct.isNotEmpty()) View.VISIBLE else View.GONE
                historyEmptyText.visibility = if (distinct.isEmpty()) View.VISIBLE else View.GONE
            }, {
                if (!isAdded) return@subscribe
                historyCarousel.visibility = View.GONE
                historyEmptyText.visibility = View.VISIBLE
            })
        disposables.add(d)
    }

    private fun setupListeners() {
        topSettingsBtn.setOnClickListener {
            NavigationHelper.openSettings(requireContext())
        }

        signInBtn.setOnClickListener {
            startActivity(YouTubeLoginActivity.createIntent(requireContext()))
        }

        tokenLoginBtn.setOnClickListener {
            startActivity(
                YouTubeLoginActivity.createIntent(
                    requireContext(),
                    openTokenLogin = true
                )
            )
        }

        switchAccountBtn.setOnClickListener {
            startActivity(
                YouTubeLoginActivity.createIntent(
                    requireContext(),
                    switchChannel = true
                )
            )
        }

        signOutBtn.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.popup_logout_dialog_title)
                .setMessage(R.string.popup_logout_dialog_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.popup_logout_keep_data) { _, _ ->
                    YouTubeSubscriptionSyncManager.logoutKeepData(requireContext())
                    Toast.makeText(
                        requireContext(),
                        R.string.youtube_signed_out_toast,
                        Toast.LENGTH_SHORT
                    ).show()
                }
                .setPositiveButton(R.string.popup_logout_clear_data) { _, _ ->
                    val d = YouTubeSubscriptionSyncManager.logoutAndClearData(requireContext())
                        .subscribeOn(Schedulers.io())
                        .observeOn(AndroidSchedulers.mainThread())
                        .subscribe({
                            if (isAdded) {
                                Toast.makeText(
                                    requireContext(),
                                    R.string.youtube_signed_out_toast,
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }, {})
                    disposables.add(d)
                }
                .show()
        }

        syncNowRow.setOnClickListener {
            triggerManualSync()
        }

        tokenRow.setOnClickListener {
            startActivity(
                YouTubeLoginActivity.createIntent(
                    requireContext(),
                    openTokenLogin = true,
                    showCurrentToken = true
                )
            )
        }

        historyViewAllBtn.setOnClickListener {
            NavigationHelper.openStatisticFragment(requireActivity().supportFragmentManager)
        }

        rowBookmarks.setOnClickListener {
            requireActivity().supportFragmentManager.beginTransaction()
                .setCustomAnimations(
                    R.animator.custom_fade_in,
                    R.animator.custom_fade_out,
                    R.animator.custom_fade_in,
                    R.animator.custom_fade_out
                )
                .replace(R.id.fragment_holder, BookmarkFragment())
                .addToBackStack(null)
                .commit()
        }

        rowLikedVideos.setOnClickListener {
            requireActivity().supportFragmentManager.beginTransaction()
                .setCustomAnimations(
                    R.animator.custom_fade_in,
                    R.animator.custom_fade_out,
                    R.animator.custom_fade_in,
                    R.animator.custom_fade_out
                )
                .replace(R.id.fragment_holder, YouTubeLikedVideosFragment())
                .addToBackStack(null)
                .commit()
        }

        rowDownloads.setOnClickListener {
            NavigationHelper.openDownloads(requireActivity())
        }

        rowHistory.setOnClickListener {
            NavigationHelper.openStatisticFragment(requireActivity().supportFragmentManager)
        }
    }

    private fun bindAccountState() {
        val ctx = context ?: return
        val loggedIn = YouTubeAuthManager.isLoggedIn(ctx)

        if (loggedIn) {
            val name = YouTubeAuthManager.getAccountName(ctx).ifBlank {
                getString(R.string.youtube_account_category_title)
            }
            val handle = YouTubeAuthManager.getAccountHandle(ctx)
            val email = YouTubeAuthManager.getAccountEmail(ctx)
            val avatar = YouTubeAuthManager.getAccountAvatar(ctx)

            nameText.text = name
            subtitleText.text = when {
                handle.isNotBlank() -> handle
                email.isNotBlank() -> email
                else -> getString(R.string.youtube_account_signed_in_badge)
            }

            if (avatar.isNotBlank()) {
                CoilHelper.loadAvatar(avatarView, avatar)
            } else {
                avatarView.setImageResource(R.drawable.ic_person)
            }

            signedInActions.visibility = View.VISIBLE
            signedOutActions.visibility = View.GONE
            accountSyncCard.visibility = View.VISIBLE

            switchBrowse.setOnCheckedChangeListener(null)
            switchBrowse.isChecked = YouTubeAuthManager.useLoginForBrowse(ctx)
            switchBrowse.setOnCheckedChangeListener { _, checked ->
                YouTubeAuthManager.setUseLoginForBrowse(ctx, checked)
            }

            switchSync.setOnCheckedChangeListener(null)
            switchSync.isChecked = YouTubeAuthManager.isSubscriptionSyncEnabled(ctx)
            switchSync.setOnCheckedChangeListener { _, checked ->
                YouTubeAuthManager.setSubscriptionSyncEnabled(ctx, checked)
            }
        } else {
            nameText.setText(R.string.profile_guest_name)
            subtitleText.setText(R.string.profile_guest_subtitle)
            avatarView.setImageResource(R.drawable.ic_person)
            signedInActions.visibility = View.GONE
            signedOutActions.visibility = View.VISIBLE
            accountSyncCard.visibility = View.GONE
        }
    }

    private fun triggerManualSync() {
        val ctx = context ?: return
        if (!YouTubeAuthManager.isLoggedIn(ctx)) return

        syncProgress.visibility = View.VISIBLE
        syncStatusText.setText(R.string.youtube_sync_in_progress)

        val d = Single.fromCallable {
            YouTubeSubscriptionSyncManager.syncFromYouTubeBlocking(ctx, force = true)
        }
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ count ->
                if (!isAdded) return@subscribe
                syncProgress.visibility = View.GONE
                val msg = getString(R.string.youtube_sync_complete, count)
                syncStatusText.text = msg
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            }, { err ->
                if (!isAdded) return@subscribe
                syncProgress.visibility = View.GONE
                val msg = getString(R.string.youtube_sync_failed, err.message.orEmpty())
                syncStatusText.text = msg
                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
            })
        disposables.add(d)
    }

    private class ProfileHistoryAdapter(
        private val onClick: (StreamHistoryEntry) -> Unit
    ) : RecyclerView.Adapter<ProfileHistoryAdapter.VH>() {

        private var items: List<StreamHistoryEntry> = emptyList()

        fun submitList(newItems: List<StreamHistoryEntry>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_profile_history_card, parent, false)
            return VH(view)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val entry = items[position]
            val stream = entry.streamEntity
            holder.title.text = stream.title
            holder.uploader.text = stream.uploader
            if (stream.duration > 0) {
                holder.duration.text = Localization.getDurationString(stream.duration)
                holder.duration.visibility = View.VISIBLE
            } else {
                holder.duration.visibility = View.GONE
            }
            CoilHelper.loadThumbnail(holder.thumb, stream.thumbnailUrl)
            holder.itemView.setOnClickListener { onClick(entry) }
        }

        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val thumb: ShapeableImageView = view.findViewById(R.id.profile_history_thumb)
            val duration: TextView = view.findViewById(R.id.profile_history_duration)
            val title: TextView = view.findViewById(R.id.profile_history_title)
            val uploader: TextView = view.findViewById(R.id.profile_history_uploader)
        }
    }
}
