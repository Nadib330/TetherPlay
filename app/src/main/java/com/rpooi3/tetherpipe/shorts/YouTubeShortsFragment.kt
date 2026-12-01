/*
 * SPDX-FileCopyrightText: 2026 TetherPlay contributors
 * Vertical Shorts architecture & preloading inspired by LiTube (https://github.com/HydeYYHH/litube)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.shorts

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import coil3.load
import com.google.android.exoplayer2.DefaultLoadControl
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.source.MergingMediaSource
import com.google.android.exoplayer2.source.ProgressiveMediaSource
import com.google.android.exoplayer2.ui.AspectRatioFrameLayout
import com.google.android.exoplayer2.upstream.DataSource
import com.google.android.exoplayer2.video.VideoSize
import com.google.android.material.button.MaterialButton
import com.rpooi3.tetherpipe.auth.YouTubeAuthManager
import com.rpooi3.tetherpipe.innertube.YouTubeInnerTubeClient
import com.rpooi3.tetherpipe.likes.LikedVideoRecord
import com.rpooi3.tetherpipe.likes.LikedVideosManager
import com.rpooi3.tetherpipe.likes.LocalVideoRating
import com.rpooi3.tetherpipe.likes.ReturnYouTubeDislikeRepository
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.disposables.Disposable
import io.reactivex.rxjava3.schedulers.Schedulers
import org.schabi.newpipe.BaseFragment
import org.schabi.newpipe.R
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.util.Localization
import org.schabi.newpipe.util.NavigationHelper
import org.schabi.newpipe.util.ThemeHelper
import org.schabi.newpipe.util.external_communication.ShareUtils
import java.util.concurrent.ConcurrentHashMap

class YouTubeShortsFragment : BaseFragment() {

    companion object {
        private const val ARG_INITIAL_VIDEO_ID = "initial_video_id"
        private const val ARG_INITIAL_TITLE = "initial_title"
        private const val ARG_INITIAL_AUTHOR = "initial_author"
        private const val ARG_INITIAL_CHANNEL_URL = "initial_channel_url"
        private const val ARG_INITIAL_THUMBNAIL_URL = "initial_thumbnail_url"

        @JvmStatic
        fun newInstance(
            videoId: String,
            title: String? = null,
            author: String? = null,
            channelUrl: String? = null,
            thumbnailUrl: String? = null
        ): YouTubeShortsFragment {
            return YouTubeShortsFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_INITIAL_VIDEO_ID, videoId)
                    putString(ARG_INITIAL_TITLE, title.orEmpty())
                    putString(ARG_INITIAL_AUTHOR, author.orEmpty())
                    putString(ARG_INITIAL_CHANNEL_URL, channelUrl.orEmpty())
                    putString(ARG_INITIAL_THUMBNAIL_URL, thumbnailUrl.orEmpty())
                }
            }
        }
    }

    private data class ShortPageModel(
        val videoId: String,
        var title: String,
        var author: String,
        var channelUrl: String,
        var thumbnailUrl: String,
        var authorAvatarUrl: String,
        var likeCount: Long = -1L,
        var dislikeCount: Long = -1L,
        var commentCount: Int = -1,
        var hydrated: Boolean = false
    )

    private data class ResolvedShortMedia(
        val streamInfo: StreamInfo,
        val videoUrl: String,
        val audioUrl: String?
    )

    private lateinit var pager: ViewPager2
    private lateinit var backBtn: View
    private lateinit var loadingView: View
    private lateinit var errorView: View
    private lateinit var retryBtn: MaterialButton

    private val items = mutableListOf<ShortPageModel>()
    private val resolvedCache = ConcurrentHashMap<String, ResolvedShortMedia>()
    private val inflightResolves = ConcurrentHashMap.newKeySet<String>()
    private val seenVideoIds = HashSet<String>()
    private var nextContinuation: String? = null
    private var isLoadingFeed = false
    private var currentPosition = 0
    private var isStandaloneMode = false
    private var isTabActive = false

    private var exoPlayer: ExoPlayer? = null
    private var cacheDataSourceFactory: DataSource.Factory? = null
    private var attachedTextureView: TextureView? = null
    private var activeVideoId: String? = null
    private var userPausedCurrent = false
    private var currentStreamDisposable: Disposable? = null
    private val disposables = CompositeDisposable()

    private lateinit var adapter: ShortsPagerAdapter

    private val pageChangeCallback = object : ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) {
            if (position == currentPosition && activeVideoId == items.getOrNull(position)?.videoId) {
                return
            }
            currentPosition = position
            userPausedCurrent = false
            if (isScreenActive()) {
                playAtPosition(position)
            }
            if (position >= items.size - 4 && !isLoadingFeed) {
                loadShortsFeed(loadMore = true)
            }
        }

        override fun onPageScrollStateChanged(state: Int) {
            when (state) {
                ViewPager2.SCROLL_STATE_DRAGGING -> {
                    exoPlayer?.playWhenReady = false
                }
                ViewPager2.SCROLL_STATE_IDLE -> {
                    if (!isScreenActive() || currentPosition !in items.indices) return
                    val currentId = items[currentPosition].videoId
                    // Only resume without tearing down if already loaded on this exact Short
                    if (activeVideoId == currentId && exoPlayer != null) {
                        if (!userPausedCurrent) {
                            exoPlayer?.playWhenReady = true
                        }
                    } else {
                        playAtPosition(currentPosition)
                    }
                }
            }
        }
    }

    private fun isScreenActive(): Boolean = isAdded && isResumed && (isStandaloneMode || isTabActive)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_youtube_shorts, container, false)

    override fun initViews(rootView: View, savedInstanceState: Bundle?) {
        super.initViews(rootView, savedInstanceState)
        pager = rootView.findViewById(R.id.shorts_pager)
        backBtn = rootView.findViewById(R.id.shorts_back_btn)
        loadingView = rootView.findViewById(R.id.shorts_loading_state)
        errorView = rootView.findViewById(R.id.shorts_error_state)
        retryBtn = rootView.findViewById(R.id.shorts_retry_btn)

        cacheDataSourceFactory = ShortsMediaCache.createCacheDataSourceFactory(requireContext())

        val initialVideoId = arguments?.getString(ARG_INITIAL_VIDEO_ID)?.takeIf { it.isNotBlank() }
        isStandaloneMode = initialVideoId != null
        if (isStandaloneMode) {
            isTabActive = true
            backBtn.visibility = View.VISIBLE
            ViewCompat.setOnApplyWindowInsetsListener(backBtn) { v, insets ->
                val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
                val lp = v.layoutParams as? ViewGroup.MarginLayoutParams
                if (lp != null) {
                    lp.topMargin = top + (12 * resources.displayMetrics.density).toInt()
                    v.layoutParams = lp
                }
                insets
            }
            backBtn.setOnClickListener {
                pausePlayback()
                requireActivity().onBackPressedDispatcher.onBackPressed()
            }
        } else {
            backBtn.visibility = View.GONE
        }

        adapter = ShortsPagerAdapter()
        pager.adapter = adapter
        pager.offscreenPageLimit = 1
        // Reduce RecyclerView prefetch churn on full-screen pages
        (pager.getChildAt(0) as? RecyclerView)?.apply {
            setItemViewCacheSize(2)
            itemAnimator = null
        }
        pager.registerOnPageChangeCallback(pageChangeCallback)

        retryBtn.setOnClickListener { loadShortsFeed(loadMore = false) }
        errorView.setOnClickListener { loadShortsFeed(loadMore = false) }

        if (initialVideoId != null && seenVideoIds.add(initialVideoId)) {
            val seedThumb = arguments?.getString(ARG_INITIAL_THUMBNAIL_URL)
                ?.takeIf { it.isNotBlank() }
                ?: "https://i.ytimg.com/vi/$initialVideoId/hq720.jpg"
            items.add(
                ShortPageModel(
                    videoId = initialVideoId,
                    title = arguments?.getString(ARG_INITIAL_TITLE).orEmpty(),
                    author = arguments?.getString(ARG_INITIAL_AUTHOR).orEmpty(),
                    channelUrl = arguments?.getString(ARG_INITIAL_CHANNEL_URL).orEmpty(),
                    thumbnailUrl = seedThumb,
                    authorAvatarUrl = ""
                )
            )
            adapter.notifyItemInserted(0)
            loadingView.visibility = View.GONE
            errorView.visibility = View.GONE
            pager.post {
                if (isScreenActive()) {
                    playAtPosition(0)
                }
            }
        }

        loadShortsFeed(loadMore = false)
    }

    @Suppress("DEPRECATION")
    override fun setUserVisibleHint(isVisibleToUser: Boolean) {
        super.setUserVisibleHint(isVisibleToUser)
        if (!isStandaloneMode) {
            isTabActive = isVisibleToUser
        }
        if (!isAdded) return
        if (isScreenActive()) {
            if (items.isNotEmpty()) {
                resumeOrPlayCurrent()
            } else if (!isLoadingFeed) {
                loadShortsFeed(loadMore = false)
            }
        } else {
            pausePlayback()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isStandaloneMode) {
            @Suppress("DEPRECATION")
            isTabActive = userVisibleHint
        }
        if (isScreenActive() && items.isNotEmpty()) {
            resumeOrPlayCurrent()
        }
    }

    override fun onPause() {
        super.onPause()
        pausePlayback()
    }

    override fun onDestroyView() {
        pager.unregisterOnPageChangeCallback(pageChangeCallback)
        ShortsMediaCache.cancelAllPrefetches()
        releasePlayer()
        currentStreamDisposable?.dispose()
        disposables.clear()
        super.onDestroyView()
    }

    private fun resumeOrPlayCurrent() {
        if (currentPosition !in items.indices) return
        val currentId = items[currentPosition].videoId
        val player = exoPlayer
        if (player != null && activeVideoId == currentId) {
            findCurrentViewHolder()?.let { attachPlayerToHolder(player, it) }
            if (!userPausedCurrent) {
                player.playWhenReady = true
            }
        } else {
            playAtPosition(currentPosition)
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 2_500,
                /* maxBufferMs = */ 12_000,
                /* bufferForPlaybackMs = */ 450,
                /* bufferForPlaybackAfterRebufferMs = */ 900
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val player = ExoPlayer.Builder(requireContext())
            .setLoadControl(loadControl)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
                addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() {
                        findCurrentViewHolder()?.let { vh ->
                            vh.thumbnail.animate().alpha(0f).setDuration(110).start()
                            vh.bufferingSpinner.visibility = View.GONE
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        val vh = findCurrentViewHolder() ?: return
                        vh.bufferingSpinner.visibility =
                            if (playbackState == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
                    }

                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        val vh = findCurrentViewHolder() ?: return
                        if (videoSize.width > 0 && videoSize.height > 0) {
                            val ratio =
                                (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) /
                                    videoSize.height.toFloat()
                            vh.aspectFrame.setAspectRatio(ratio)
                        }
                    }
                })
            }
        exoPlayer = player
        return player
    }

    private fun pausePlayback() {
        exoPlayer?.playWhenReady = false
    }

    private fun releasePlayer() {
        attachedTextureView?.let { exoPlayer?.clearVideoTextureView(it) }
        attachedTextureView = null
        activeVideoId = null
        exoPlayer?.release()
        exoPlayer = null
    }

    private fun loadShortsFeed(loadMore: Boolean) {
        if (isLoadingFeed || !isAdded) return
        isLoadingFeed = true
        if (!loadMore && items.isEmpty()) {
            loadingView.visibility = View.VISIBLE
            errorView.visibility = View.GONE
        }
        val appCtx = requireContext().applicationContext
        val cont = if (loadMore) nextContinuation else null

        disposables.add(
            Single.fromCallable { YouTubeInnerTubeClient.fetchShortsFeed(appCtx, cont) }
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ page ->
                    isLoadingFeed = false
                    if (!isAdded) return@subscribe
                    nextContinuation = page.continuation
                    val startIndex = items.size
                    val added = mutableListOf<ShortPageModel>()
                    for (raw in page.items) {
                        if (seenVideoIds.add(raw.videoId)) {
                            added.add(
                                ShortPageModel(
                                    videoId = raw.videoId,
                                    title = raw.title,
                                    author = raw.author,
                                    channelUrl = raw.channelUrl,
                                    thumbnailUrl = raw.thumbnailUrl,
                                    authorAvatarUrl = raw.authorAvatarUrl,
                                    likeCount = raw.likeCount
                                )
                            )
                        }
                    }
                    if (added.isNotEmpty()) {
                        items.addAll(added)
                        adapter.notifyItemRangeInserted(startIndex, added.size)
                        loadingView.visibility = View.GONE
                        errorView.visibility = View.GONE
                        if (startIndex == 0 && isScreenActive()) {
                            pager.post { playAtPosition(0) }
                        } else if (startIndex == 1 && isScreenActive()) {
                            // Standalone mode just got its next Short — warm it immediately
                            preloadUpcoming(1)
                        }
                    } else if (items.isEmpty()) {
                        loadingView.visibility = View.GONE
                        errorView.visibility = View.VISIBLE
                    }
                }, {
                    isLoadingFeed = false
                    if (!isAdded) return@subscribe
                    if (items.isEmpty()) {
                        loadingView.visibility = View.GONE
                        errorView.visibility = View.VISIBLE
                    }
                })
        )
    }

    private fun findCurrentViewHolder(): ShortViewHolder? {
        val rv = pager.getChildAt(0) as? RecyclerView ?: return null
        return rv.findViewHolderForAdapterPosition(currentPosition) as? ShortViewHolder
    }

    private fun playAtPosition(position: Int) {
        if (!isAdded || position !in items.indices) return
        val model = items[position]

        // Claim the pipe so speculative prefetch on this video yields immediately
        ShortsMediaCache.claimVideo(model.videoId)

        val player = ensurePlayer()
        val vh = findCurrentViewHolder()

        if (activeVideoId == model.videoId) {
            if (vh != null) attachPlayerToHolder(player, vh)
            if (!userPausedCurrent) player.playWhenReady = isScreenActive()
            return
        }

        currentStreamDisposable?.dispose()
        activeVideoId = model.videoId
        player.playWhenReady = false
        player.stop()

        if (vh != null) {
            attachPlayerToHolder(player, vh)
            vh.thumbnail.animate().cancel()
            vh.thumbnail.alpha = 1f
            vh.bufferingSpinner.visibility = View.VISIBLE
            vh.centerFeedback.visibility = View.GONE
        }

        // Hydrate dislike count via Return YouTube Dislike in background
        if (model.dislikeCount < 0L) {
            disposables.add(
                ReturnYouTubeDislikeRepository.fetchVotesRx(model.videoId)
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe({ votes ->
                        if (votes.dislikes >= 0L) {
                            model.dislikeCount = votes.dislikes
                            if (model.likeCount < 0L && votes.likes >= 0L) {
                                model.likeCount = votes.likes
                            }
                            if (currentPosition == position) {
                                findCurrentViewHolder()?.bindMetadata(model)
                            }
                        }
                    }, {})
            )
        }

        val cached = resolvedCache[model.videoId]
        if (cached != null) {
            hydrateModelFromStreamInfo(model, cached.streamInfo)
            findCurrentViewHolder()?.bindMetadata(model)
            startExoPlayback(player, cached, position)
            preloadUpcoming(position + 1)
            return
        }

        currentStreamDisposable = resolveShortSingle(model.videoId)
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ resolved ->
                resolvedCache[model.videoId] = resolved
                hydrateModelFromStreamInfo(model, resolved.streamInfo)
                if (!isAdded || currentPosition != position || !isScreenActive()) return@subscribe
                findCurrentViewHolder()?.bindMetadata(model)
                startExoPlayback(player, resolved, position)
                preloadUpcoming(position + 1)
            }, {
                if (!isAdded || currentPosition != position) return@subscribe
                activeVideoId = null
                findCurrentViewHolder()?.bufferingSpinner?.visibility = View.GONE
            })
    }

    private fun preloadUpcoming(nextPos: Int) {
        val ctx = context?.applicationContext ?: return
        // Pre-warm metadata + head bytes for nextPos, and metadata for nextPos + 1
        for (offset in 0..1) {
            val idx = nextPos + offset
            if (idx !in items.indices) continue
            val item = items[idx]
            val existing = resolvedCache[item.videoId]
            if (existing != null) {
                if (offset == 0) {
                    ShortsMediaCache.prefetchShort(ctx, item.videoId, existing.videoUrl, existing.audioUrl)
                }
                continue
            }
            if (!inflightResolves.add(item.videoId)) continue
            disposables.add(
                resolveShortSingle(item.videoId)
                    .doFinally { inflightResolves.remove(item.videoId) }
                    .subscribe({ resolved ->
                        resolvedCache[item.videoId] = resolved
                        hydrateModelFromStreamInfo(item, resolved.streamInfo)
                        if (offset == 0 && activeVideoId != item.videoId) {
                            ShortsMediaCache.prefetchShort(
                                ctx, item.videoId, resolved.videoUrl, resolved.audioUrl
                            )
                        }
                    }, {})
            )
        }
    }

    private fun resolveShortSingle(videoId: String): Single<ResolvedShortMedia> {
        return Single.fromCallable {
            val url = "https://www.youtube.com/watch?v=$videoId"
            val info = StreamInfo.getInfo(ServiceList.YouTube, url)

            // Prefer hardware-friendly progressive MP4 (single HTTP stream, fastest first frame)
            val muxed = info.videoStreams
                .filter { !it.content.isNullOrBlank() }
                .sortedWith(
                    compareByDescending<org.schabi.newpipe.extractor.stream.VideoStream> {
                        it.format?.suffix.equals("mp4", ignoreCase = true)
                    }.thenBy {
                        val h = it.resolution?.filter(Char::isDigit)?.toIntOrNull() ?: 720
                        kotlin.math.abs(h - 720)
                    }
                )
                .firstOrNull()

            if (muxed != null) {
                ResolvedShortMedia(info, muxed.content, null)
            } else {
                // Prefer H.264/MP4 capped near 720p (smooth hardware decode, no 4K/AV1 stall)
                val videoOnly = info.videoOnlyStreams
                    .filter { !it.content.isNullOrBlank() }
                    .sortedWith(
                        compareByDescending<org.schabi.newpipe.extractor.stream.VideoStream> {
                            it.format?.suffix.equals("mp4", ignoreCase = true)
                        }.thenBy {
                            val h = it.resolution?.filter(Char::isDigit)?.toIntOrNull() ?: 720
                            val penalty = if (h > 1080) 2000 else 0
                            penalty + kotlin.math.abs(h - 720)
                        }
                    )
                    .firstOrNull()
                    ?: throw IllegalStateException("No playable stream for Short $videoId")

                val audio = info.audioStreams
                    .filter { !it.content.isNullOrBlank() }
                    .sortedWith(
                        compareByDescending<org.schabi.newpipe.extractor.stream.AudioStream> {
                            it.format?.suffix.equals("m4a", ignoreCase = true)
                        }.thenByDescending { it.averageBitrate }
                    )
                    .firstOrNull()

                ResolvedShortMedia(info, videoOnly.content, audio?.content)
            }
        }.subscribeOn(Schedulers.io())
    }

    private fun hydrateModelFromStreamInfo(model: ShortPageModel, info: StreamInfo) {
        if (!info.name.isNullOrBlank()) model.title = info.name
        if (!info.uploaderName.isNullOrBlank()) model.author = info.uploaderName
        if (!info.uploaderUrl.isNullOrBlank()) model.channelUrl = info.uploaderUrl
        info.uploaderAvatars.firstOrNull()?.url?.takeIf { it.isNotBlank() }?.let {
            model.authorAvatarUrl = it
        }
        info.thumbnails.firstOrNull()?.url?.takeIf { it.isNotBlank() }?.let {
            if (model.thumbnailUrl.isBlank()) model.thumbnailUrl = it
        }
        if (info.likeCount >= 0L) model.likeCount = info.likeCount
        if (info.dislikeCount >= 0L) model.dislikeCount = info.dislikeCount
        model.hydrated = true
    }

    private fun attachPlayerToHolder(player: ExoPlayer, vh: ShortViewHolder) {
        if (attachedTextureView !== vh.textureView) {
            attachedTextureView?.let { player.clearVideoTextureView(it) }
            attachedTextureView = vh.textureView
            player.setVideoTextureView(vh.textureView)
        }
    }

    private fun startExoPlayback(
        player: ExoPlayer,
        resolved: ResolvedShortMedia,
        position: Int
    ) {
        val vh = findCurrentViewHolder() ?: return
        attachPlayerToHolder(player, vh)

        val dsFactory = cacheDataSourceFactory
            ?: ShortsMediaCache.createCacheDataSourceFactory(requireContext()).also {
                cacheDataSourceFactory = it
            }

        val videoSource = ProgressiveMediaSource.Factory(dsFactory)
            .createMediaSource(MediaItem.fromUri(resolved.videoUrl))

        val mediaSource = if (!resolved.audioUrl.isNullOrBlank()) {
            val audioSource = ProgressiveMediaSource.Factory(dsFactory)
                .createMediaSource(MediaItem.fromUri(resolved.audioUrl))
            MergingMediaSource(videoSource, audioSource)
        } else {
            videoSource
        }

        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = isScreenActive() && currentPosition == position && !userPausedCurrent
    }

    private inner class ShortsPagerAdapter : RecyclerView.Adapter<ShortViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ShortViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_youtube_short_page, parent, false)
            return ShortViewHolder(view)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: ShortViewHolder, position: Int) {
            holder.bind(items[position])
        }
    }

    private inner class ShortViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val aspectFrame: AspectRatioFrameLayout = view.findViewById(R.id.short_aspect_frame)
        val textureView: TextureView = view.findViewById(R.id.short_texture_view)
        val thumbnail: ImageView = view.findViewById(R.id.short_thumbnail)
        val tapOverlay: View = view.findViewById(R.id.short_tap_overlay)
        val centerFeedback: View = view.findViewById(R.id.short_center_feedback)
        val centerIcon: ImageView = view.findViewById(R.id.short_center_icon)
        val bufferingSpinner: ProgressBar = view.findViewById(R.id.short_buffering_spinner)

        val channelRow: View = view.findViewById(R.id.short_channel_row)
        val channelAvatar: ImageView = view.findViewById(R.id.short_channel_avatar)
        val channelName: TextView = view.findViewById(R.id.short_channel_name)
        val subscribeBtn: MaterialButton = view.findViewById(R.id.short_subscribe_btn)
        val titleView: TextView = view.findViewById(R.id.short_title)

        val likeAction: View = view.findViewById(R.id.short_action_like)
        val likeIcon: ImageView = view.findViewById(R.id.short_like_icon)
        val likeCountView: TextView = view.findViewById(R.id.short_like_count)

        val dislikeAction: View = view.findViewById(R.id.short_action_dislike)
        val dislikeIcon: ImageView = view.findViewById(R.id.short_dislike_icon)
        val dislikeCountView: TextView = view.findViewById(R.id.short_dislike_count)

        val commentsAction: View = view.findViewById(R.id.short_action_comments)
        val commentsCountView: TextView = view.findViewById(R.id.short_comments_count)
        val shareAction: View = view.findViewById(R.id.short_action_share)
        val fullPlayerAction: View = view.findViewById(R.id.short_action_full_player)

        fun bind(model: ShortPageModel) {
            thumbnail.animate().cancel()
            thumbnail.alpha = 1f
            thumbnail.load(model.thumbnailUrl)
            bufferingSpinner.visibility = View.GONE
            centerFeedback.visibility = View.GONE
            bindMetadata(model)

            tapOverlay.setOnClickListener {
                val player = exoPlayer ?: return@setOnClickListener
                val nowPlaying = !player.playWhenReady
                userPausedCurrent = !nowPlaying
                player.playWhenReady = nowPlaying
                centerIcon.setImageResource(
                    if (nowPlaying) R.drawable.ic_play_arrow else R.drawable.ic_pause
                )
                centerFeedback.visibility = View.VISIBLE
                centerFeedback.alpha = 1f
                centerFeedback.animate()
                    .alpha(0f)
                    .setStartDelay(350)
                    .setDuration(250)
                    .withEndAction { centerFeedback.visibility = View.GONE }
                    .start()
            }

            // Fixed: always use requireActivity().supportFragmentManager (hosts R.id.fragment_holder)
            channelRow.setOnClickListener {
                if (model.channelUrl.isNotBlank() && isAdded) {
                    pausePlayback()
                    NavigationHelper.openChannelFragment(
                        requireActivity().supportFragmentManager,
                        ServiceList.YouTube.serviceId,
                        model.channelUrl,
                        model.author
                    )
                }
            }

            subscribeBtn.setOnClickListener {
                val ctx = context ?: return@setOnClickListener
                if (model.channelUrl.isBlank()) return@setOnClickListener
                disposables.add(
                    Completable.fromAction {
                        val channelId = YouTubeInnerTubeClient.extractChannelId(model.channelUrl)
                        if (YouTubeAuthManager.isLoggedIn(ctx) && channelId != null) {
                            runCatching { YouTubeInnerTubeClient.subscribe(ctx, channelId) }
                        }
                    }
                        .subscribeOn(Schedulers.io())
                        .observeOn(AndroidSchedulers.mainThread())
                        .subscribe({
                            subscribeBtn.setText(R.string.subscribed_button_title)
                            Toast.makeText(ctx, R.string.subscribed_button_title, Toast.LENGTH_SHORT).show()
                        }, {})
                )
            }

            likeAction.setOnClickListener { toggleRating(model, LocalVideoRating.LIKE) }
            dislikeAction.setOnClickListener { toggleRating(model, LocalVideoRating.DISLIKE) }

            // LiTube-style in-place M3 Comments bottom sheet on the Shorts screen
            commentsAction.setOnClickListener {
                if (!isAdded) return@setOnClickListener
                ShortsCommentsBottomSheet.show(
                    activity = requireActivity(),
                    videoId = model.videoId,
                    onCountLoaded = { count ->
                        model.commentCount = count
                        if (bindingAdapterPosition != RecyclerView.NO_POSITION) {
                            commentsCountView.text = Localization.shortCount(
                                itemView.context, count.toLong()
                            )
                        }
                    },
                    onBeforeNavigateAway = { pausePlayback() }
                )
            }

            // Explicit bypass so "Open in full player" still opens the full video detail screen
            fullPlayerAction.setOnClickListener {
                if (isAdded) {
                    pausePlayback()
                    NavigationHelper.openVideoDetailFragmentForced(
                        requireContext(),
                        requireActivity().supportFragmentManager,
                        ServiceList.YouTube.serviceId,
                        "https://www.youtube.com/watch?v=${model.videoId}",
                        model.title,
                        null,
                        false
                    )
                }
            }

            shareAction.setOnClickListener {
                val ctx = context ?: return@setOnClickListener
                ShareUtils.shareText(
                    ctx,
                    model.title,
                    "https://youtube.com/shorts/${model.videoId}",
                    model.thumbnailUrl
                )
            }
        }

        fun bindMetadata(model: ShortPageModel) {
            val ctx = itemView.context
            titleView.text = model.title
            channelName.text = model.author.ifBlank { "@youtube" }
            if (model.authorAvatarUrl.isNotBlank()) {
                channelAvatar.load(model.authorAvatarUrl)
            } else {
                channelAvatar.setImageResource(R.drawable.ic_person)
            }

            val rating = LikedVideosManager.getRating(ctx, model.videoId)
            val activeTint = ThemeHelper.resolveColorFromAttr(
                ctx, com.google.android.material.R.attr.colorPrimary
            )
            val whiteTint = android.graphics.Color.WHITE
            val isLiked = rating == LocalVideoRating.LIKE
            val isDisliked = rating == LocalVideoRating.DISLIKE

            ImageViewCompat.setImageTintList(
                likeIcon, ColorStateList.valueOf(if (isLiked) activeTint else whiteTint)
            )
            ImageViewCompat.setImageTintList(
                dislikeIcon, ColorStateList.valueOf(if (isDisliked) activeTint else whiteTint)
            )

            likeCountView.text = if (model.likeCount >= 0L) {
                Localization.shortCount(ctx, model.likeCount + if (isLiked) 1L else 0L)
            } else {
                ""
            }
            dislikeCountView.text = if (model.dislikeCount >= 0L) {
                Localization.shortCount(ctx, model.dislikeCount + if (isDisliked) 1L else 0L)
            } else {
                ""
            }
            commentsCountView.text = if (model.commentCount >= 0) {
                Localization.shortCount(ctx, model.commentCount.toLong())
            } else {
                ctx.getString(R.string.shorts_comments)
            }
        }

        private fun toggleRating(model: ShortPageModel, target: LocalVideoRating) {
            val ctx = context ?: return
            val current = LikedVideosManager.getRating(ctx, model.videoId)
            val next = if (current == target) LocalVideoRating.NONE else target
            val record = LikedVideoRecord(
                videoId = model.videoId,
                url = "https://www.youtube.com/watch?v=${model.videoId}",
                title = model.title.ifBlank { "Short" },
                uploaderName = model.author,
                uploaderUrl = model.channelUrl,
                thumbnailUrl = model.thumbnailUrl,
                duration = 30L,
                likedAtMs = System.currentTimeMillis()
            )
            LikedVideosManager.setRatingForRecord(ctx, record, next)
            bindMetadata(model)

            val toastRes = when (next) {
                LocalVideoRating.LIKE -> R.string.video_liked_toast
                LocalVideoRating.DISLIKE -> R.string.video_disliked_toast
                LocalVideoRating.NONE -> R.string.video_rating_removed_toast
            }
            Toast.makeText(ctx, toastRes, Toast.LENGTH_SHORT).show()

            if (YouTubeAuthManager.isLoggedIn(ctx)) {
                val ytRating = when (next) {
                    LocalVideoRating.LIKE -> YouTubeInnerTubeClient.VideoRating.LIKE
                    LocalVideoRating.DISLIKE -> YouTubeInnerTubeClient.VideoRating.DISLIKE
                    LocalVideoRating.NONE -> YouTubeInnerTubeClient.VideoRating.REMOVE
                }
                disposables.add(
                    Completable.fromAction {
                        runCatching { YouTubeInnerTubeClient.rateVideo(ctx, model.videoId, ytRating) }
                    }.subscribeOn(Schedulers.io()).subscribe({}, {})
                )
            }
        }
    }
}
