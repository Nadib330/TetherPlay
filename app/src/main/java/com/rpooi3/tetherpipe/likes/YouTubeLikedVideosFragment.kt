/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.likes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rpooi3.tetherpipe.auth.YouTubeAuthManager
import com.rpooi3.tetherpipe.innertube.YouTubeInnerTubeClient
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.disposables.Disposable
import io.reactivex.rxjava3.schedulers.Schedulers
import org.schabi.newpipe.R
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.info_list.InfoListAdapter
import org.schabi.newpipe.info_list.ItemViewMode
import org.schabi.newpipe.player.playqueue.SinglePlayQueue
import org.schabi.newpipe.util.NavigationHelper
import org.schabi.newpipe.util.OnClickGesture

class YouTubeLikedVideosFragment : Fragment() {

    private lateinit var countSubtitle: TextView
    private lateinit var playControls: LinearLayout
    private lateinit var playAllBtn: MaterialButton
    private lateinit var backgroundBtn: MaterialButton
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var recyclerView: RecyclerView
    private lateinit var loadingProgress: ProgressBar
    private lateinit var emptyContainer: LinearLayout
    private lateinit var emptyMessage: TextView

    private lateinit var infoListAdapter: InfoListAdapter
    private val disposables = CompositeDisposable()
    private var activeLoad: Disposable? = null

    private val currentItems = mutableListOf<StreamInfoItem>()
    private var nextContinuation: String? = null
    private var isLoading = false

    private val likesListener: () -> Unit = {
        activity?.runOnUiThread {
            if (isAdded) loadLikedVideos()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val view = inflater.inflate(R.layout.fragment_liked_videos, container, false)

        countSubtitle = view.findViewById(R.id.liked_count_subtitle)
        playControls = view.findViewById(R.id.liked_play_controls)
        playAllBtn = view.findViewById(R.id.liked_play_all_btn)
        backgroundBtn = view.findViewById(R.id.liked_background_btn)
        swipeRefresh = view.findViewById(R.id.liked_swipe_refresh)
        recyclerView = view.findViewById(R.id.liked_items_list)
        loadingProgress = view.findViewById(R.id.liked_loading_progress)
        emptyContainer = view.findViewById(R.id.liked_empty_container)
        emptyMessage = view.findViewById(R.id.liked_empty_message)

        setupRecyclerView()

        swipeRefresh.setOnRefreshListener { loadLikedVideos() }

        playAllBtn.setOnClickListener {
            if (currentItems.isNotEmpty()) {
                val queue = SinglePlayQueue(currentItems, 0)
                NavigationHelper.playOnMainPlayer(requireContext(), queue, false)
            }
        }

        backgroundBtn.setOnClickListener {
            if (currentItems.isNotEmpty()) {
                val queue = SinglePlayQueue(currentItems, 0)
                NavigationHelper.playOnBackgroundPlayer(requireContext(), queue, false)
            }
        }

        LikedVideosManager.addListener(likesListener)
        loadLikedVideos()
        return view
    }

    override fun onResume() {
        super.onResume()
        (activity as? AppCompatActivity)?.supportActionBar?.title =
            getString(R.string.liked_videos_title)
    }

    override fun onDestroyView() {
        LikedVideosManager.removeListener(likesListener)
        activeLoad?.dispose()
        disposables.clear()
        super.onDestroyView()
    }

    private fun setupRecyclerView() {
        infoListAdapter = InfoListAdapter(requireActivity())
        infoListAdapter.setItemViewMode(ItemViewMode.CARD)

        infoListAdapter.setOnStreamSelectedListener(object : OnClickGesture<StreamInfoItem> {
            override fun selected(selectedItem: StreamInfoItem) {
                NavigationHelper.openVideoDetailFragment(
                    requireContext(),
                    requireActivity().supportFragmentManager,
                    selectedItem.serviceId,
                    selectedItem.url,
                    selectedItem.name,
                    null,
                    false
                )
            }

            override fun held(selectedItem: StreamInfoItem) {
                showItemOptionsDialog(selectedItem)
            }
        })

        val lm = LinearLayoutManager(requireContext())
        recyclerView.layoutManager = lm
        recyclerView.adapter = infoListAdapter

        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0 || isLoading || nextContinuation.isNullOrBlank()) return
                if (lm.findLastVisibleItemPosition() >= lm.itemCount - 4) {
                    loadMoreLikedVideos()
                }
            }
        })
    }

    private fun showItemOptionsDialog(item: StreamInfoItem) {
        val ctx = context ?: return
        val actions = arrayOf(
            getString(R.string.play),
            getString(R.string.controls_background_title),
            getString(R.string.video_unlike_action)
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(item.name)
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> NavigationHelper.openVideoDetailFragment(
                        ctx,
                        requireActivity().supportFragmentManager,
                        item.serviceId,
                        item.url,
                        item.name,
                        null,
                        false
                    )
                    1 -> NavigationHelper.playOnBackgroundPlayer(
                        ctx,
                        SinglePlayQueue(item),
                        false
                    )
                    2 -> unlikeItem(item)
                }
            }
            .show()
    }

    private fun unlikeItem(item: StreamInfoItem) {
        val ctx = context ?: return
        val videoId = LikedVideosManager.extractVideoId(item.url)
        if (videoId != null) {
            LikedVideosManager.removeLikedVideo(ctx, videoId)
            if (YouTubeAuthManager.isLoggedIn(ctx)) {
                disposables.add(
                    Completable.fromAction {
                        YouTubeInnerTubeClient.rateVideo(
                            ctx.applicationContext,
                            videoId,
                            YouTubeInnerTubeClient.VideoRating.REMOVE
                        )
                    }.subscribeOn(Schedulers.io()).subscribe({}, {})
                )
            }
        }
        currentItems.removeAll { it.url == item.url }
        renderList()
        Toast.makeText(ctx, R.string.video_rating_removed_toast, Toast.LENGTH_SHORT).show()
    }

    private fun loadLikedVideos() {
        val ctx = context ?: return
        activeLoad?.dispose()
        isLoading = true
        nextContinuation = null
        emptyContainer.visibility = View.GONE
        if (!swipeRefresh.isRefreshing) {
            loadingProgress.visibility = View.VISIBLE
        }

        val loggedIn = YouTubeAuthManager.isLoggedIn(ctx)
        activeLoad = Single.fromCallable {
            val localItems = LikedVideosManager.getLikedStreamItems(ctx)
            if (!loggedIn) {
                YouTubeInnerTubeClient.HomeFeedPage(localItems, null)
            } else {
                val remotePage = runCatching {
                    YouTubeInnerTubeClient.fetchLikedVideos(ctx, null)
                }.getOrDefault(YouTubeInnerTubeClient.HomeFeedPage(emptyList(), null))

                val merged = mutableListOf<StreamInfoItem>()
                val seen = HashSet<String>()
                for (item in localItems) {
                    val key = LikedVideosManager.extractVideoId(item.url) ?: item.url
                    if (seen.add(key)) merged.add(item)
                }
                for (item in remotePage.items) {
                    val key = LikedVideosManager.extractVideoId(item.url) ?: item.url
                    // Skip items explicitly disliked or unliked locally
                    if (LikedVideosManager.getRating(ctx, key) == LocalVideoRating.DISLIKE) continue
                    if (seen.add(key)) merged.add(item)
                }
                YouTubeInnerTubeClient.HomeFeedPage(merged, remotePage.continuation)
            }
        }
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ page ->
                if (!isAdded) return@subscribe
                isLoading = false
                loadingProgress.visibility = View.GONE
                swipeRefresh.isRefreshing = false
                nextContinuation = page.continuation
                currentItems.clear()
                currentItems.addAll(page.items)
                renderList()
            }, {
                if (!isAdded) return@subscribe
                isLoading = false
                loadingProgress.visibility = View.GONE
                swipeRefresh.isRefreshing = false
                currentItems.clear()
                currentItems.addAll(LikedVideosManager.getLikedStreamItems(ctx))
                renderList()
            })
    }

    private fun loadMoreLikedVideos() {
        val ctx = context ?: return
        val token = nextContinuation ?: return
        isLoading = true

        val d = Single.fromCallable {
            YouTubeInnerTubeClient.fetchLikedVideos(ctx, token)
        }
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ page ->
                if (!isAdded) return@subscribe
                isLoading = false
                nextContinuation = page.continuation
                val existingKeys = currentItems.mapTo(HashSet()) {
                    LikedVideosManager.extractVideoId(it.url) ?: it.url
                }
                val additions = page.items.filter { item ->
                    val key = LikedVideosManager.extractVideoId(item.url) ?: item.url
                    existingKeys.add(key)
                }
                if (additions.isNotEmpty()) {
                    currentItems.addAll(additions)
                    infoListAdapter.addInfoItemList(additions)
                    updateHeaderCount()
                }
            }, {
                isLoading = false
            })
        disposables.add(d)
    }

    private fun renderList() {
        infoListAdapter.clearStreamItemList()
        if (currentItems.isNotEmpty()) {
            infoListAdapter.addInfoItemList(currentItems)
            emptyContainer.visibility = View.GONE
            playControls.visibility = View.VISIBLE
        } else {
            val loggedIn = context?.let { YouTubeAuthManager.isLoggedIn(it) } ?: false
            emptyMessage.setText(
                if (loggedIn) R.string.liked_videos_empty
                else R.string.liked_videos_empty_signed_out
            )
            emptyContainer.visibility = View.VISIBLE
            playControls.visibility = View.GONE
        }
        updateHeaderCount()
    }

    private fun updateHeaderCount() {
        if (!isAdded) return
        countSubtitle.text = resources.getQuantityString(
            R.plurals.videos,
            currentItems.size,
            currentItems.size
        )
    }
}
