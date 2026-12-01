/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.home

import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.ChipGroup
import com.rpooi3.tetherpipe.auth.YouTubeAuthManager
import com.rpooi3.tetherpipe.auth.YouTubeLoginActivity
import com.rpooi3.tetherpipe.innertube.YouTubeInnerTubeClient
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.disposables.Disposable
import io.reactivex.rxjava3.schedulers.Schedulers
import org.schabi.newpipe.R
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.fragments.BackPressable
import org.schabi.newpipe.info_list.InfoListAdapter
import org.schabi.newpipe.info_list.ItemViewMode
import org.schabi.newpipe.info_list.dialog.InfoItemDialog
import org.schabi.newpipe.local.history.HistoryRecordManager
import org.schabi.newpipe.util.ExtractorHelper
import org.schabi.newpipe.util.NavigationHelper
import org.schabi.newpipe.util.OnClickGesture
import java.util.concurrent.TimeUnit

class YouTubeHomeFragment : Fragment(), BackPressable {

    private lateinit var topBar: LinearLayout
    private lateinit var searchIconButton: MaterialCardView
    private lateinit var searchBarCard: MaterialCardView
    private lateinit var searchBackButton: ImageButton
    private lateinit var searchInput: EditText
    private lateinit var searchClearButton: ImageButton
    private lateinit var searchFiltersScroll: HorizontalScrollView
    private lateinit var searchFilterChips: ChipGroup
    private lateinit var previousSearchesCard: MaterialCardView
    private lateinit var previousSearchesHeader: TextView
    private lateinit var clearSearchesButton: MaterialButton
    private lateinit var previousSearchesList: RecyclerView
    private lateinit var previousSearchesEmpty: TextView

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var recyclerView: RecyclerView
    private lateinit var loadingProgress: ProgressBar
    private lateinit var emptyContainer: LinearLayout
    private lateinit var emptyMessage: TextView
    private lateinit var retryButton: MaterialButton
    private lateinit var signInBanner: MaterialCardView
    private lateinit var signInButton: MaterialButton

    private lateinit var infoListAdapter: InfoListAdapter
    private lateinit var historyRecordManager: HistoryRecordManager
    private lateinit var searchHistoryAdapter: SearchSuggestionAdapter

    private val disposables = CompositeDisposable()
    private var activeLoadDisposable: Disposable? = null
    private var suggestionDisposable: Disposable? = null

    private enum class HomeMode {
        RECOMMENDED,
        SEARCH_INPUT,
        SEARCH_RESULTS
    }

    private var mode: HomeMode = HomeMode.RECOMMENDED

    // Home feed pagination state
    private var cachedHomeItems: List<InfoItem> = emptyList()
    private var nextContinuation: String? = null
    private var isLoading = false

    // Inline search pagination state
    private var activeSearchQuery: String = ""
    private var activeSearchFilter: String = "all"
    private var nextSearchPage: Page? = null

    private var lastAuthState: Boolean = false

    private val authListener: () -> Unit = {
        activity?.runOnUiThread {
            if (isAdded) {
                updateSignInBanner()
                if (mode == HomeMode.RECOMMENDED) {
                    loadInitialFeed()
                }
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val view = inflater.inflate(R.layout.fragment_youtube_home, container, false)

        topBar = view.findViewById(R.id.home_top_bar)
        searchIconButton = view.findViewById(R.id.home_search_icon_button)
        searchBarCard = view.findViewById(R.id.home_search_bar_card)
        searchBackButton = view.findViewById(R.id.home_search_back_button)
        searchInput = view.findViewById(R.id.home_search_input)
        searchClearButton = view.findViewById(R.id.home_search_clear_button)
        searchFiltersScroll = view.findViewById(R.id.home_search_filters_scroll)
        searchFilterChips = view.findViewById(R.id.home_search_filter_chips)
        previousSearchesCard = view.findViewById(R.id.home_previous_searches_card)
        previousSearchesHeader = view.findViewById(R.id.home_previous_searches_header)
        clearSearchesButton = view.findViewById(R.id.home_clear_searches_button)
        previousSearchesList = view.findViewById(R.id.home_previous_searches_list)
        previousSearchesEmpty = view.findViewById(R.id.home_previous_searches_empty)

        swipeRefresh = view.findViewById(R.id.home_swipe_refresh)
        recyclerView = view.findViewById(R.id.home_items_list)
        loadingProgress = view.findViewById(R.id.home_loading_progress)
        emptyContainer = view.findViewById(R.id.home_empty_container)
        emptyMessage = view.findViewById(R.id.home_empty_message)
        retryButton = view.findViewById(R.id.home_retry_button)
        signInBanner = view.findViewById(R.id.home_signin_banner)
        signInButton = view.findViewById(R.id.home_signin_button)

        historyRecordManager = HistoryRecordManager(requireContext())
        setupRecyclerView()
        setupInlineSearch()

        swipeRefresh.setOnRefreshListener {
            if (mode == HomeMode.SEARCH_RESULTS && activeSearchQuery.isNotBlank()) {
                executeInlineSearch(activeSearchQuery)
            } else {
                loadInitialFeed()
            }
        }
        retryButton.setOnClickListener {
            if (mode == HomeMode.SEARCH_RESULTS && activeSearchQuery.isNotBlank()) {
                executeInlineSearch(activeSearchQuery)
            } else {
                loadInitialFeed()
            }
        }
        signInButton.setOnClickListener {
            startActivity(YouTubeLoginActivity.createIntent(requireContext()))
        }

        lastAuthState = YouTubeAuthManager.useLoginForBrowse(requireContext())
        YouTubeAuthManager.addAuthListener(authListener)
        updateSignInBanner()
        loadInitialFeed()

        return view
    }

    override fun onResume() {
        super.onResume()
        val nowAuth = YouTubeAuthManager.useLoginForBrowse(requireContext())
        updateSignInBanner()
        if (nowAuth != lastAuthState) {
            lastAuthState = nowAuth
            if (mode == HomeMode.RECOMMENDED) {
                loadInitialFeed()
            }
        }
    }

    override fun onDestroyView() {
        YouTubeAuthManager.removeAuthListener(authListener)
        activeLoadDisposable?.dispose()
        suggestionDisposable?.dispose()
        disposables.clear()
        super.onDestroyView()
    }

    override fun onBackPressed(): Boolean {
        if (mode != HomeMode.RECOMMENDED) {
            exitInlineSearch()
            return true
        }
        return false
    }

    private fun setupRecyclerView() {
        infoListAdapter = InfoListAdapter(requireActivity())
        infoListAdapter.setItemViewMode(ItemViewMode.CARD)

        infoListAdapter.setOnStreamSelectedListener(object : OnClickGesture<StreamInfoItem> {
            override fun selected(selectedItem: StreamInfoItem) {
                if (selectedItem.isShortFormContent || NavigationHelper.isShortUrl(selectedItem.url)) {
                    val videoId = NavigationHelper.extractYouTubeVideoId(selectedItem.url)
                    if (videoId != null) {
                        NavigationHelper.openShortsScreen(
                            requireContext(),
                            requireActivity().supportFragmentManager,
                            videoId,
                            selectedItem.name,
                            selectedItem.uploaderName,
                            selectedItem.uploaderUrl,
                            selectedItem.thumbnails.firstOrNull()?.url
                        )
                        return
                    }
                }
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
                if (!isAdded) return
                val builder = InfoItemDialog.Builder(
                    requireActivity(),
                    requireContext(),
                    this@YouTubeHomeFragment,
                    selectedItem
                )
                if (mode == HomeMode.RECOMMENDED) {
                    builder.addCustomEntry(
                        org.schabi.newpipe.info_list.dialog.StreamDialogEntry(
                            R.string.home_dont_recommend_channel
                        ) { _, item ->
                            confirmDontRecommendChannel(item)
                        }
                    )
                    builder.addCustomEntry(
                        org.schabi.newpipe.info_list.dialog.StreamDialogEntry(
                            R.string.home_remove_video
                        ) { _, item ->
                            removeRecommendedVideo(item)
                        }
                    )
                }
                builder.create().show()
            }
        })

        infoListAdapter.setOnChannelSelectedListener(object : OnClickGesture<ChannelInfoItem> {
            override fun selected(selectedItem: ChannelInfoItem) {
                NavigationHelper.openChannelFragment(
                    requireActivity().supportFragmentManager,
                    selectedItem.serviceId,
                    selectedItem.url,
                    selectedItem.name
                )
            }
        })

        infoListAdapter.setOnPlaylistSelectedListener(object : OnClickGesture<PlaylistInfoItem> {
            override fun selected(selectedItem: PlaylistInfoItem) {
                NavigationHelper.openPlaylistFragment(
                    requireActivity().supportFragmentManager,
                    selectedItem.serviceId,
                    selectedItem.url,
                    selectedItem.name
                )
            }
        })

        val layoutManager = LinearLayoutManager(requireContext())
        recyclerView.layoutManager = layoutManager
        recyclerView.adapter = infoListAdapter

        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0 || isLoading) return
                val total = layoutManager.itemCount
                val lastVisible = layoutManager.findLastVisibleItemPosition()
                if (lastVisible >= total - 4) {
                    if (mode == HomeMode.RECOMMENDED && !nextContinuation.isNullOrBlank()) {
                        loadMoreFeed()
                    } else if (mode == HomeMode.SEARCH_RESULTS && Page.isValid(nextSearchPage)) {
                        loadMoreSearchResults()
                    }
                }
            }
        })
    }

    private fun setupInlineSearch() {
        searchHistoryAdapter = SearchSuggestionAdapter(
            onItemClick = { query ->
                searchInput.setText(query)
                searchInput.setSelection(query.length)
                executeInlineSearch(query)
            },
            onInsertClick = { query ->
                searchInput.setText(query)
                searchInput.setSelection(query.length)
                searchInput.requestFocus()
            }
        )
        previousSearchesList.layoutManager = LinearLayoutManager(requireContext())
        previousSearchesList.adapter = searchHistoryAdapter

        searchIconButton.setOnClickListener {
            enterInlineSearch()
        }

        searchBackButton.setOnClickListener {
            exitInlineSearch()
        }

        searchClearButton.setOnClickListener {
            searchInput.setText("")
            searchInput.requestFocus()
            showPreviousSearchesCard()
        }

        clearSearchesButton.setOnClickListener {
            val d = historyRecordManager.deleteCompleteSearchHistory()
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({
                    loadPreviousSearches("")
                }, {})
            disposables.add(d)
        }

        searchInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && mode == HomeMode.SEARCH_RESULTS) {
                mode = HomeMode.SEARCH_INPUT
                showPreviousSearchesCard()
            }
        }

        searchInput.setOnClickListener {
            if (mode == HomeMode.SEARCH_RESULTS) {
                mode = HomeMode.SEARCH_INPUT
                showPreviousSearchesCard()
            }
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString().orEmpty()
                searchClearButton.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE
                if (mode == HomeMode.SEARCH_INPUT) {
                    loadPreviousSearches(query)
                }
            }
        })

        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val query = searchInput.text?.toString()?.trim().orEmpty()
                if (query.isNotEmpty()) {
                    executeInlineSearch(query)
                }
                true
            } else {
                false
            }
        }

        searchFilterChips.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            activeSearchFilter = when (checkedId) {
                R.id.home_chip_videos -> "videos"
                R.id.home_chip_channels -> "channels"
                R.id.home_chip_playlists -> "playlists"
                else -> "all"
            }
            if (mode == HomeMode.SEARCH_RESULTS && activeSearchQuery.isNotBlank()) {
                executeInlineSearch(activeSearchQuery)
            }
        }
    }

    private fun enterInlineSearch() {
        mode = HomeMode.SEARCH_INPUT
        topBar.visibility = View.GONE
        searchBarCard.visibility = View.VISIBLE
        signInBanner.visibility = View.GONE
        searchFiltersScroll.visibility = View.GONE
        showPreviousSearchesCard()

        searchInput.requestFocus()
        searchInput.post {
            val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun exitInlineSearch() {
        hideKeyboard()
        mode = HomeMode.RECOMMENDED
        activeSearchQuery = ""
        nextSearchPage = null
        searchInput.setText("")
        searchBarCard.visibility = View.GONE
        previousSearchesCard.visibility = View.GONE
        searchFiltersScroll.visibility = View.GONE
        topBar.visibility = View.VISIBLE
        updateSignInBanner()

        if (cachedHomeItems.isNotEmpty()) {
            emptyContainer.visibility = View.GONE
            loadingProgress.visibility = View.GONE
            infoListAdapter.clearStreamItemList()
            infoListAdapter.addInfoItemList(cachedHomeItems)
            recyclerView.scrollToPosition(0)
        } else {
            loadInitialFeed()
        }
    }

    private fun showPreviousSearchesCard() {
        previousSearchesCard.visibility = View.VISIBLE
        searchFiltersScroll.visibility = View.GONE
        loadPreviousSearches(searchInput.text?.toString().orEmpty())
    }

    private fun loadPreviousSearches(rawQuery: String) {
        suggestionDisposable?.dispose()
        val query = rawQuery.trim()
        val isEmptyQuery = query.isEmpty()

        previousSearchesHeader.setText(
            if (isEmptyQuery) R.string.home_previous_searches_title
            else R.string.home_search_suggestions_title
        )

        val localFlowable = historyRecordManager.getRelatedSearches(query, 10, 12)
            .first(mutableListOf())
            .map { entries -> entries.map { SearchRow(it, isHistory = true) } }

        val sourceSingle: Single<List<SearchRow>> = if (isEmptyQuery) {
            localFlowable
        } else {
            val remoteSingle = Single.timer(160, TimeUnit.MILLISECONDS)
                .flatMap { ExtractorHelper.suggestionsFor(ServiceList.YouTube.serviceId, query) }
                .onErrorReturnItem(emptyList())
                .map { list -> list.map { SearchRow(it, isHistory = false) } }

            Single.zip(localFlowable, remoteSingle) { local, remote ->
                val seen = LinkedHashSet<String>()
                val merged = mutableListOf<SearchRow>()
                local.forEach { if (seen.add(it.text.lowercase())) merged.add(it) }
                remote.forEach { if (seen.add(it.text.lowercase())) merged.add(it) }
                merged.take(12)
            }
        }

        suggestionDisposable = sourceSingle
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ rows ->
                if (!isAdded || mode != HomeMode.SEARCH_INPUT) return@subscribe
                searchHistoryAdapter.submitList(rows)
                val showClear = isEmptyQuery && rows.isNotEmpty()
                clearSearchesButton.visibility = if (showClear) View.VISIBLE else View.GONE
                previousSearchesEmpty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
                previousSearchesList.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
            }, {
                if (!isAdded) return@subscribe
                searchHistoryAdapter.submitList(emptyList())
                clearSearchesButton.visibility = View.GONE
                previousSearchesEmpty.visibility = View.VISIBLE
                previousSearchesList.visibility = View.GONE
            })
    }

    private fun executeInlineSearch(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return

        hideKeyboard()
        mode = HomeMode.SEARCH_RESULTS
        activeSearchQuery = clean
        nextSearchPage = null
        previousSearchesCard.visibility = View.GONE
        searchFiltersScroll.visibility = View.VISIBLE
        signInBanner.visibility = View.GONE
        emptyContainer.visibility = View.GONE
        loadingProgress.visibility = View.VISIBLE
        swipeRefresh.isRefreshing = false
        isLoading = true

        // Save search to Previous Searches history
        disposables.add(
            historyRecordManager.onSearched(ServiceList.YouTube.serviceId, clean)
                .subscribeOn(Schedulers.io())
                .subscribe({}, {})
        )

        val contentFilters = if (activeSearchFilter == "all") {
            emptyList()
        } else {
            listOf(activeSearchFilter)
        }

        activeLoadDisposable?.dispose()
        activeLoadDisposable = ExtractorHelper.searchFor(
            ServiceList.YouTube.serviceId,
            clean,
            contentFilters,
            ""
        )
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ searchInfo ->
                isLoading = false
                loadingProgress.visibility = View.GONE
                swipeRefresh.isRefreshing = false
                nextSearchPage = searchInfo.nextPage
                infoListAdapter.clearStreamItemList()
                val items = searchInfo.relatedItems ?: emptyList()
                if (items.isNotEmpty()) {
                    emptyContainer.visibility = View.GONE
                    infoListAdapter.addInfoItemList(items)
                    recyclerView.scrollToPosition(0)
                } else {
                    emptyMessage.setText(R.string.search_no_results)
                    emptyContainer.visibility = View.VISIBLE
                }
            }, { err ->
                isLoading = false
                loadingProgress.visibility = View.GONE
                swipeRefresh.isRefreshing = false
                emptyMessage.text = err.message ?: getString(R.string.home_loading_error)
                emptyContainer.visibility = View.VISIBLE
            })
    }

    private fun loadMoreSearchResults() {
        val page = nextSearchPage ?: return
        if (!Page.isValid(page) || activeSearchQuery.isBlank()) return
        isLoading = true

        val contentFilters = if (activeSearchFilter == "all") {
            emptyList()
        } else {
            listOf(activeSearchFilter)
        }

        val d = ExtractorHelper.getMoreSearchItems(
            ServiceList.YouTube.serviceId,
            activeSearchQuery,
            contentFilters,
            "",
            page
        )
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ more ->
                isLoading = false
                nextSearchPage = more.nextPage
                if (!more.items.isNullOrEmpty()) {
                    infoListAdapter.addInfoItemList(more.items)
                }
            }, {
                isLoading = false
            })
        disposables.add(d)
    }

    private fun hideKeyboard() {
        val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)
        searchInput.clearFocus()
    }

    private fun updateSignInBanner() {
        val ctx = context ?: return
        val loggedIn = YouTubeAuthManager.isLoggedIn(ctx)
        signInBanner.visibility =
            if (!loggedIn && mode == HomeMode.RECOMMENDED) View.VISIBLE else View.GONE
    }

    private fun extractSeedVideoIdFromHistory(): String? {
        return runCatching {
            val latest = historyRecordManager.getStreamHistorySortedById()
                .blockingFirst(mutableListOf())
                .firstOrNull { it.streamEntity.serviceId == ServiceList.YouTube.serviceId }
            val url = latest?.streamEntity?.url ?: return null
            Regex("""[?&]v=([A-Za-z0-9_-]{11})""").find(url)?.groupValues?.getOrNull(1)
        }.getOrNull()
    }

    private fun confirmDontRecommendChannel(item: StreamInfoItem) {
        val ctx = context ?: return
        val channelName = item.uploaderName?.takeIf { it.isNotBlank() } ?: "this channel"
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.home_dont_recommend_confirm_title)
            .setMessage(getString(R.string.home_dont_recommend_confirm_message, channelName))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.home_dont_recommend_confirm_action) { _, _ ->
                RecommendationFilterStore.hideChannel(ctx, item)
                cachedHomeItems = RecommendationFilterStore.filter(ctx, cachedHomeItems)
                if (mode == HomeMode.RECOMMENDED) {
                    infoListAdapter.clearStreamItemList()
                    infoListAdapter.addInfoItemList(cachedHomeItems)
                }
                android.widget.Toast.makeText(
                    ctx,
                    getString(R.string.home_channel_hidden_toast, channelName),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
            .show()
    }

    private fun removeRecommendedVideo(item: StreamInfoItem) {
        val ctx = context ?: return
        RecommendationFilterStore.hideVideo(ctx, item)
        cachedHomeItems = RecommendationFilterStore.filter(ctx, cachedHomeItems)
        if (mode == HomeMode.RECOMMENDED) {
            infoListAdapter.clearStreamItemList()
            infoListAdapter.addInfoItemList(cachedHomeItems)
        }
        val title = item.name?.takeIf { it.isNotBlank() } ?: "video"
        android.widget.Toast.makeText(
            ctx,
            getString(R.string.home_removed_video_toast, title),
            android.widget.Toast.LENGTH_SHORT
        ).show()
    }

    private fun loadInitialFeed() {
        val ctx = context ?: return
        activeLoadDisposable?.dispose()
        isLoading = true
        nextContinuation = null
        emptyContainer.visibility = View.GONE
        if (!swipeRefresh.isRefreshing) {
            loadingProgress.visibility = View.VISIBLE
        }

        activeLoadDisposable = Single.fromCallable {
            val seedId = extractSeedVideoIdFromHistory()
            YouTubeInnerTubeClient.fetchHomeFeed(ctx, null, seedId)
        }
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ page ->
                isLoading = false
                loadingProgress.visibility = View.GONE
                swipeRefresh.isRefreshing = false
                nextContinuation = page.continuation
                val filtered = RecommendationFilterStore.filter(ctx, page.items)
                cachedHomeItems = filtered

                if (mode == HomeMode.RECOMMENDED) {
                    infoListAdapter.clearStreamItemList()
                    if (filtered.isNotEmpty()) {
                        emptyContainer.visibility = View.GONE
                        infoListAdapter.addInfoItemList(filtered)
                    } else {
                        emptyMessage.setText(R.string.home_loading_error)
                        emptyContainer.visibility = View.VISIBLE
                    }
                }
            }, {
                isLoading = false
                loadingProgress.visibility = View.GONE
                swipeRefresh.isRefreshing = false
                if (mode == HomeMode.RECOMMENDED) {
                    emptyMessage.setText(R.string.home_loading_error)
                    emptyContainer.visibility = View.VISIBLE
                }
            })
    }

    private fun loadMoreFeed() {
        val ctx = context ?: return
        val token = nextContinuation ?: return
        isLoading = true

        val d = Single.fromCallable {
            YouTubeInnerTubeClient.fetchHomeFeed(ctx, token, null)
        }
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ page ->
                isLoading = false
                nextContinuation = page.continuation
                val filtered = RecommendationFilterStore.filter(ctx, page.items)
                if (filtered.isNotEmpty()) {
                    cachedHomeItems = cachedHomeItems + filtered
                    if (mode == HomeMode.RECOMMENDED) {
                        infoListAdapter.addInfoItemList(filtered)
                    }
                }
            }, {
                isLoading = false
            })
        disposables.add(d)
    }

    private data class SearchRow(val text: String, val isHistory: Boolean)

    private class SearchSuggestionAdapter(
        private val onItemClick: (String) -> Unit,
        private val onInsertClick: (String) -> Unit
    ) : RecyclerView.Adapter<SearchSuggestionAdapter.VH>() {

        private var items: List<SearchRow> = emptyList()

        fun submitList(newItems: List<SearchRow>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_home_search_history, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.icon.setImageResource(
                if (item.isHistory) R.drawable.ic_history else R.drawable.ic_search
            )
            holder.text.text = item.text
            holder.itemView.setOnClickListener { onItemClick(item.text) }
            holder.insertBtn.setOnClickListener { onInsertClick(item.text) }
        }

        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.search_history_icon)
            val text: TextView = view.findViewById(R.id.search_history_text)
            val insertBtn: ImageButton = view.findViewById(R.id.search_history_insert)
        }
    }
}
