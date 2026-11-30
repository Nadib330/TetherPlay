/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.local.subscription

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rpooi3.tetherpipe.auth.YouTubeAuthManager
import com.rpooi3.tetherpipe.auth.YouTubeLoginActivity
import com.rpooi3.tetherpipe.subscriptions.YouTubeSubscriptionSyncManager
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.schedulers.Schedulers
import org.schabi.newpipe.BaseFragment
import org.schabi.newpipe.R
import org.schabi.newpipe.database.subscription.SubscriptionEntity
import org.schabi.newpipe.databinding.FragmentSubscriptionBinding
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.info_list.InfoListAdapter
import org.schabi.newpipe.info_list.ItemViewMode
import org.schabi.newpipe.util.NavigationHelper
import org.schabi.newpipe.util.OnClickGesture
import org.schabi.newpipe.util.ThemeHelper

/**
 * YouTube Account-Synced Subscriptions Fragment.
 * Replaces NewPipe's local-only subscription & import/export method with live YouTube account sync.
 */
class SubscriptionFragment : BaseFragment() {

    private var _binding: FragmentSubscriptionBinding? = null
    private val binding get() = _binding!!

    private lateinit var subscriptionManager: SubscriptionManager
    private lateinit var infoListAdapter: InfoListAdapter
    private val disposables = CompositeDisposable()

    private var hasTriggeredInitialSync = false
    private var lastKnownAuthState = false

    private val authListener: () -> Unit = {
        activity?.runOnUiThread {
            if (isAdded && _binding != null) {
                refreshState(triggerRemoteSync = true)
            }
        }
    }

    init {
        setHasOptionsMenu(true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        subscriptionManager = SubscriptionManager(requireContext())
        YouTubeAuthManager.addAuthListener(authListener)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSubscriptionBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun initViews(rootView: View, savedInstanceState: Bundle?) {
        super.initViews(rootView, savedInstanceState)

        infoListAdapter = InfoListAdapter(activity)
        val viewMode = ThemeHelper.getItemViewMode(requireContext())
        infoListAdapter.setItemViewMode(viewMode)
        binding.itemsList.layoutManager = if (viewMode == ItemViewMode.GRID) {
            GridLayoutManager(requireContext(), ThemeHelper.getGridSpanCountChannels(requireContext()))
        } else {
            LinearLayoutManager(requireContext())
        }
        binding.itemsList.adapter = infoListAdapter

        infoListAdapter.setOnChannelSelectedListener(object : OnClickGesture<ChannelInfoItem> {
            override fun selected(selectedItem: ChannelInfoItem) {
                runCatching {
                    NavigationHelper.openChannelFragment(
                        getFM(),
                        selectedItem.serviceId,
                        selectedItem.url,
                        selectedItem.name
                    )
                }
            }

            override fun held(selectedItem: ChannelInfoItem) {
                confirmUnsubscribe(selectedItem)
            }
        })

        binding.subsSignInButton.setOnClickListener {
            startActivity(YouTubeLoginActivity.createIntent(requireContext()))
        }

        binding.subsSyncNowButton.setOnClickListener {
            syncNow(showToast = true, force = true)
        }

        binding.subsSwipeRefresh.setOnRefreshListener {
            syncNow(showToast = false, force = true)
        }

        observeCachedSubscriptions()
        lastKnownAuthState = YouTubeAuthManager.isLoggedIn(requireContext())
        refreshState(triggerRemoteSync = true)
    }

    private fun observeCachedSubscriptions() {
        disposables.add(
            subscriptionManager.subscriptions()
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ list ->
                    if (_binding == null) return@subscribe
                    renderSubscriptions(list)
                }, { })
        )
    }

    private fun renderSubscriptions(entities: List<SubscriptionEntity>) {
        val ctx = context ?: return
        val loggedIn = YouTubeAuthManager.isLoggedIn(ctx)
        if (!loggedIn) {
            infoListAdapter.clearStreamItemList()
            binding.subsSignedOutView.visibility = View.VISIBLE
            binding.emptyStateView.visibility = View.GONE
            binding.subsSwipeRefresh.visibility = View.GONE
            binding.loadingProgressBar.visibility = View.GONE
            return
        }

        binding.subsSignedOutView.visibility = View.GONE
        binding.subsSwipeRefresh.visibility = View.VISIBLE

        val items = entities.map { it.toChannelInfoItem() }
        infoListAdapter.clearStreamItemList()
        infoListAdapter.addInfoItemList(items)

        binding.emptyStateView.visibility =
            if (items.isEmpty() && !binding.subsSwipeRefresh.isRefreshing &&
                binding.loadingProgressBar.visibility != View.VISIBLE
            ) View.VISIBLE else View.GONE
    }

    private fun refreshState(triggerRemoteSync: Boolean) {
        val ctx = context ?: return
        val loggedIn = YouTubeAuthManager.isLoggedIn(ctx)
        if (!loggedIn) {
            hasTriggeredInitialSync = false
            binding.subsSignedOutView.visibility = View.VISIBLE
            binding.emptyStateView.visibility = View.GONE
            binding.subsSwipeRefresh.visibility = View.GONE
            binding.loadingProgressBar.visibility = View.GONE
            return
        }

        binding.subsSignedOutView.visibility = View.GONE
        binding.subsSwipeRefresh.visibility = View.VISIBLE

        if (triggerRemoteSync && (!hasTriggeredInitialSync || YouTubeAuthManager.isSubscriptionSyncEnabled(ctx))) {
            hasTriggeredInitialSync = true
            syncNow(showToast = false, force = false)
        }
    }

    private fun syncNow(showToast: Boolean, force: Boolean = true) {
        val ctx = context ?: return
        if (!YouTubeAuthManager.isLoggedIn(ctx)) {
            binding.subsSwipeRefresh.isRefreshing = false
            startActivity(YouTubeLoginActivity.createIntent(ctx))
            return
        }
        if (infoListAdapter.itemsList.isEmpty() && !binding.subsSwipeRefresh.isRefreshing) {
            binding.loadingProgressBar.visibility = View.VISIBLE
        }
        binding.emptyStateView.visibility = View.GONE

        disposables.add(
            YouTubeSubscriptionSyncManager.syncFromYouTube(ctx, force = force)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ count ->
                    if (_binding == null) return@subscribe
                    binding.loadingProgressBar.visibility = View.GONE
                    binding.subsSwipeRefresh.isRefreshing = false
                    if (count == 0) {
                        binding.emptyStateView.visibility = View.VISIBLE
                    }
                    if (showToast) {
                        Toast.makeText(
                            ctx,
                            getString(R.string.youtube_sync_complete, count),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }, { err ->
                    if (_binding == null) return@subscribe
                    binding.loadingProgressBar.visibility = View.GONE
                    binding.subsSwipeRefresh.isRefreshing = false
                    if (infoListAdapter.itemsList.isEmpty()) {
                        binding.emptyStateView.visibility = View.VISIBLE
                    }
                    if (showToast) {
                        Toast.makeText(
                            ctx,
                            getString(R.string.youtube_sync_failed, err.message ?: "Error"),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                })
        )
    }

    private fun confirmUnsubscribe(item: ChannelInfoItem) {
        val ctx = context ?: return
        MaterialAlertDialogBuilder(ctx)
            .setTitle(item.name)
            .setMessage(R.string.unsubscribe)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.unsubscribe) { _, _ ->
                disposables.add(
                    YouTubeSubscriptionSyncManager.unsubscribe(ctx, item.url)
                        .observeOn(AndroidSchedulers.mainThread())
                        .subscribe({
                            Toast.makeText(ctx, R.string.youtube_unsubscribed_toast, Toast.LENGTH_SHORT)
                                .show()
                        }, { err ->
                            Toast.makeText(
                                ctx,
                                err.message ?: getString(R.string.general_error),
                                Toast.LENGTH_LONG
                            ).show()
                        })
                )
            }
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateOptionsMenu(menu, inflater)
        activity?.supportActionBar?.setDisplayShowTitleEnabled(true)
        activity?.supportActionBar?.setTitle(R.string.tab_subscriptions)

        menu.add(0, MENU_SYNC, 0, R.string.youtube_sync_now_title)
            .setIcon(R.drawable.ic_refresh)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == MENU_SYNC) {
            syncNow(showToast = true, force = true)
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    override fun onResume() {
        super.onResume()
        val nowLoggedIn = YouTubeAuthManager.isLoggedIn(requireContext())
        if (nowLoggedIn != lastKnownAuthState) {
            lastKnownAuthState = nowLoggedIn
            refreshState(triggerRemoteSync = true)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onDestroy() {
        YouTubeAuthManager.removeAuthListener(authListener)
        disposables.clear()
        super.onDestroy()
    }

    companion object {
        private const val MENU_SYNC = 2001
        const val JSON_MIME_TYPE = "application/json"
    }
}
