/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * Vertical Shorts architecture inspired by LiTube (https://github.com/HydeYYHH/litube)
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
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import coil3.load
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.source.MergingMediaSource
import com.google.android.exoplayer2.source.ProgressiveMediaSource
import com.google.android.exoplayer2.ui.AspectRatioFrameLayout
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource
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
import org.schabi.newpipe.local.subscription.SubscriptionManager
import org.schabi.newpipe.util.Localization
import org.schabi.newpipe.util.NavigationHelper
import org.schabi.newpipe.util.ThemeHelper
import org.schabi.newpipe.util.external_communication.ShareUtils
import java.util.concurrent.ConcurrentHashMap

class YouTubeShortsFragment : BaseFragment() {

    private data class ShortPageModel(
        val videoId: String,
        var title: String,
        var author: String,
        var channelUrl: String,
        var thumbnailUrl: String,
        var authorAvatarUrl: String,
        var likeCount: Long = -1L,
        var dislikeCount: Long = -1L,
        var hydrated: Boolean = false
    )

    private data class ResolvedShortMedia(
        val streamInfo: StreamInfo,
        val videoUrl: String,
        val audioUrl: String?
    )

    private lateinit var pager: ViewPager2
    private lateinit var loadingView: View
    private lateinit var errorView: View
    private lateinit var retryBtn: MaterialButton

    private val items = mutableListOf<ShortPageModel>()
    private val resolvedCache = ConcurrentHashMap<String, ResolvedShortMedia>()
    private val seenVideoIds = HashSet<String>()
    private var nextContinuation: String? = null
    private var isLoadingFeed = false
    private var currentPosition = 0
    private var isTabActive = false

    private var exoPlayer: ExoPlayer? = null
    private var attachedTextureView: TextureView? = null
    private var currentStreamDisposable: Disposable? = null
    private val disposables = CompositeDisposable()

    private lateinit var adapter: ShortsPagerAdapter

    private val pageChangeCallback = object : ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) {
            currentPosition = position
            if (isTabActive && isResumed) {
                playAtPosition(position)
            }
            if (position >= items.size - 3 && !isLoadingFeed) {
                loadShortsFeed(loadMore = true)
            }
        }

        override fun onPageScrollStateChanged(state: Int) {
            if (state == ViewPager2.SCROLL_STATE_DRAGGING) {
                exoPlayer?.playWhenReady = false
            } else if (state == ViewPager2.SCROLL_STATE_IDLE && isTabActive && isResumed) {
                playAtPosition(currentPosition)
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_youtube_shorts, container, false)

    override fun initViews(rootView: View, savedInstanceState: Bundle?) {
        super.initViews(rootView, savedInstanceState)
        pager = rootView.findViewById(R.id.shorts_pager)
        loadingView = rootView.findViewById(R.id.shorts_loading_state)
        errorView = rootView.findViewById(R.id.shorts_error_state)
        retryBtn = rootView.findViewById(R.id.shorts_retry_btn)

        adapter = ShortsPagerAdapter()
        pager.adapter = adapter
        pager.offscreenPageLimit = 1
        pager.registerOnPageChangeCallback(pageChangeCallback)

        retryBtn.setOnClickListener { loadShortsFeed(loadMore = false) }
        errorView.setOnClickListener { loadShortsFeed(loadMore = false) }

        loadShortsFeed(loadMore = false)
    }

    @Suppress("DEPRECATION")
    override fun setUserVisibleHint(isVisibleToUser: Boolean) {
        super.setUserVisibleHint(isVisibleToUser)
        isTabActive = isVisibleToUser
        if (!isAdded) return
        if (isVisibleToUser && isResumed) {
            if (items.isNotEmpty()) {
                playAtPosition(currentPosition)
            } else if (!isLoadingFeed) {
                loadShortsFeed(loadMore = false)
            }
        } else {
            pausePlayback()
        }
    }

    override fun onResume() {
        super.onResume()
        @Suppress("DEPRECATION")
        isTabActive = userVisibleHint
        if (isTabActive && items.isNotEmpty()) {
            playAtPosition(currentPosition)
        }
    }

    override fun onPause() {
        super.onPause()
        pausePlayback()
    }

    override fun onDestroyView() {
        pager.unregisterOnPageChangeCallback(pageChangeCallback)
        releasePlayer()
        currentStreamDisposable?.dispose()
        disposables.clear()
        super.onDestroyView()
    }

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val player = ExoPlayer.Builder(requireContext()).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    findCurrentViewHolder()?.let { vh ->
                        vh.thumbnail.animate().alpha(0f).setDuration(140).start()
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
                        val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) /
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
                        if (startIndex == 0 && isTabActive && isResumed) {
                            pager.post { playAtPosition(0) }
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
        val player = ensurePlayer()

        // Pause any previous stream immediately while switching
        currentStreamDisposable?.dispose()
        player.stop()

        val vh = findCurrentViewHolder()
        if (vh != null) {
            attachPlayerToHolder(player, vh)
            vh.thumbnail.alpha = 1f
            vh.bufferingSpinner.visibility = View.VISIBLE
            vh.centerFeedback.visibility = View.GONE
        }

        // Hydrate dislike count via Return YouTube Dislike in parallel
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
                            if (position in items.indices) {
                                findCurrentViewHolder()?.takeIf { currentPosition == position }
                                    ?.bindMetadata(model)
                            }
                        }
                    }, {})
            )
        }

        val cached = resolvedCache[model.videoId]
        if (cached != null) {
            startExoPlayback(player, model, cached, position)
            preloadNext(position + 1)
            return
        }

        currentStreamDisposable = resolveShortSingle(model.videoId)
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ resolved ->
                if (!isAdded || currentPosition != position || !isTabActive || !isResumed) return@subscribe
                resolvedCache[model.videoId] = resolved
                hydrateModelFromStreamInfo(model, resolved.streamInfo)
                findCurrentViewHolder()?.bindMetadata(model)
                startExoPlayback(player, model, resolved, position)
                preloadNext(position + 1)
            }, {
                if (!isAdded || currentPosition != position) return@subscribe
                findCurrentViewHolder()?.bufferingSpinner?.visibility = View.GONE
            })
    }

    private fun preloadNext(nextPos: Int) {
        if (nextPos !in items.indices) return
        val nextId = items[nextPos].videoId
        if (resolvedCache.containsKey(nextId)) return
        disposables.add(
            resolveShortSingle(nextId)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ resolved ->
                    resolvedCache[nextId] = resolved
                    if (nextPos in items.indices) {
                        hydrateModelFromStreamInfo(items[nextPos], resolved.streamInfo)
                    }
                }, {})
        )
    }

    private fun resolveShortSingle(videoId: String): Single<ResolvedShortMedia> {
        return Single.fromCallable {
            val url = "https://www.youtube.com/watch?v=$videoId"
            val info = StreamInfo.getInfo(ServiceList.YouTube, url)

            // Prefer progressive mp4 stream for fastest start; fall back to video-only + best audio
            val muxed = info.videoStreams
                .filter { !it.content.isNullOrBlank() }
                .sortedByDescending { it.resolution?.filter(Char::isDigit)?.toIntOrNull() ?: 0 }
                .firstOrNull()

            if (muxed != null) {
                ResolvedShortMedia(info, muxed.content, null)
            } else {
                val videoOnly = info.videoOnlyStreams
                    .filter { !it.content.isNullOrBlank() }
                    .sortedBy {
                        val h = it.resolution?.filter(Char::isDigit)?.toIntOrNull() ?: 720
                        kotlin.math.abs(h - 720)
                    }
                    .firstOrNull()
                    ?: throw IllegalStateException("No playable stream for Short $videoId")

                val audio = info.audioStreams
                    .filter { !it.content.isNullOrBlank() }
                    .maxByOrNull { it.averageBitrate }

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
        model: ShortPageModel,
        resolved: ResolvedShortMedia,
        position: Int
    ) {
        val vh = findCurrentViewHolder() ?: return
        attachPlayerToHolder(player, vh)

        val dsFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")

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
        player.playWhenReady = isTabActive && isResumed && currentPosition == position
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
        val shareAction: View = view.findViewById(R.id.short_action_share)
        val fullPlayerAction: View = view.findViewById(R.id.short_action_full_player)

        fun bind(model: ShortPageModel) {
            thumbnail.alpha = 1f
            thumbnail.load(model.thumbnailUrl)
            bufferingSpinner.visibility = View.GONE
            centerFeedback.visibility = View.GONE
            bindMetadata(model)

            tapOverlay.setOnClickListener {
                val player = exoPlayer ?: return@setOnClickListener
                val nowPlaying = !player.playWhenReady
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

            channelRow.setOnClickListener {
                if (model.channelUrl.isNotBlank() && isAdded) {
                    pausePlayback()
                    NavigationHelper.openChannelFragment(
                        parentFragmentManager,
                        ServiceList.YouTube.serviceId,
                        model.channelUrl,
                        model.author
                    )
                }
            }

            subscribeBtn.setOnClickListener {
                val ctx = context ?: return@setOnClickListener
                if (model.channelUrl.isBlank()) return@setOnClickListener
                val subMgr = SubscriptionManager(ctx)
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

            val openFullDetail: (View) -> Unit = {
                if (isAdded) {
                    pausePlayback()
                    NavigationHelper.openVideoDetailFragment(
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
            commentsAction.setOnClickListener(openFullDetail)
            fullPlayerAction.setOnClickListener(openFullDetail)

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
