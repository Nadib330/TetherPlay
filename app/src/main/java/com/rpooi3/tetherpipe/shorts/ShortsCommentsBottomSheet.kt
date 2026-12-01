/*
 * SPDX-FileCopyrightText: 2026 TetherPlay contributors
 * Shorts comments bottom sheet inspired by LiTube (https://github.com/HydeYYHH/litube, GPL-3.0)
 * Styled with TetherPlay Material 3 Expressive UI
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.shorts

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.text.HtmlCompat
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.schedulers.Schedulers
import org.schabi.newpipe.R
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.util.ExtractorHelper
import org.schabi.newpipe.util.Localization
import org.schabi.newpipe.util.NavigationHelper
import org.schabi.newpipe.util.ThemeHelper

/**
 * In-place draggable Material 3 Comments Bottom Sheet for the Shorts screen.
 * Loads YouTube comments & expandable replies via NewPipe's ExtractorHelper with infinite paging,
 * M3 tonal sort chips (Top / Newest), pinned/creator-heart badges, and safe channel navigation.
 */
object ShortsCommentsBottomSheet {

    private enum class SortMode { TOP, NEWEST }

    @JvmStatic
    @JvmOverloads
    fun show(
        activity: FragmentActivity,
        videoId: String,
        onCountLoaded: ((Int) -> Unit)? = null,
        onBeforeNavigateAway: (() -> Unit)? = null
    ) {
        showForStream(
            activity = activity,
            serviceId = ServiceList.YouTube.serviceId,
            streamUrl = "https://www.youtube.com/watch?v=$videoId",
            onCountLoaded = onCountLoaded,
            onBeforeNavigateAway = onBeforeNavigateAway
        )
    }

    @JvmStatic
    @JvmOverloads
    fun showForStream(
        activity: FragmentActivity,
        serviceId: Int,
        streamUrl: String,
        onCountLoaded: ((Int) -> Unit)? = null,
        onBeforeNavigateAway: (() -> Unit)? = null
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (streamUrl.isBlank()) return

        val dialog = BottomSheetDialog(activity, R.style.ThemeOverlay_TetherPipe_BottomSheetDialog)
        val disposables = CompositeDisposable()
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val surfaceColor = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorSurfaceContainerLow
        )
        val surfaceHigh = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorSurfaceContainerHigh
        )
        val onSurface = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorOnSurface
        )
        val onSurfaceVariant = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        val primary = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorPrimary
        )
        val secondaryContainer = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorSecondaryContainer
        )
        val onSecondaryContainer = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorOnSecondaryContainer
        )
        val outlineVariant = ThemeHelper.resolveColorFromAttr(
            activity, com.google.android.material.R.attr.colorOutlineVariant
        )

        val sheetHeight = (activity.resources.displayMetrics.heightPixels * 0.70f).toInt()
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                sheetHeight
            )
            setPadding(0, dp(10), 0, 0)
        }

        // Drag handle pill
        val handle = View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(8)
            }
            setBackgroundResource(R.drawable.bg_m3_about_badge)
            backgroundTintList = ColorStateList.valueOf(onSurfaceVariant).withAlpha(90)
        }
        root.addView(handle)

        // Header row: Comments title + count + close button
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(2), dp(10), dp(6))
        }
        val titleTv = TextView(activity).apply {
            text = activity.getString(R.string.shorts_comments)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            setTextColor(onSurface)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val countTv = TextView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(8), 0, 0, 0)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(onSurfaceVariant)
        }
        val closeBtn = ImageButton(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            setBackgroundResource(R.drawable.bg_m3_context_row_ripple)
            setImageResource(R.drawable.ic_litube_close)
            imageTintList = ColorStateList.valueOf(onSurface)
            contentDescription = activity.getString(R.string.close)
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(titleTv)
        header.addView(countTv)
        header.addView(closeBtn)
        root.addView(header)

        // M3 Sort chips row (Top / Newest)
        val chipGroup = ChipGroup(activity).apply {
            isSingleSelection = true
            isSelectionRequired = true
            setPadding(dp(18), 0, dp(18), dp(8))
        }
        fun makeSortChip(label: String, checked: Boolean): Chip = Chip(activity).apply {
            text = label
            isCheckable = true
            isChecked = checked
            isCheckedIconVisible = false
            chipCornerRadius = dp(18).toFloat()
            chipStrokeWidth = 0f
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            chipBackgroundColor = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(secondaryContainer, surfaceHigh)
            )
            setTextColor(
                ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(onSecondaryContainer, onSurface)
                )
            )
        }
        val topChip = makeSortChip(activity.getString(R.string.shorts_comments_sort_top), true)
        val newestChip = makeSortChip(activity.getString(R.string.shorts_comments_sort_newest), false)
        chipGroup.addView(topChip)
        chipGroup.addView(newestChip)
        root.addView(chipGroup)

        // Subtle divider
        root.addView(
            View(activity).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (0.75f * density).toInt().coerceAtLeast(1)
                )
                setBackgroundColor(outlineVariant)
                alpha = 0.45f
            }
        )

        // Body stack: RecyclerView + Loading + Empty/Error
        val bodyContainer = FrameLayout(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val allComments = mutableListOf<CommentsInfoItem>()
        val displayedComments = mutableListOf<CommentsInfoItem>()
        val loadedReplies = HashMap<String, List<CommentsInfoItem>>()
        val expandedReplyIds = HashSet<String>()
        val loadingReplyIds = HashSet<String>()
        var currentCommentsInfo: CommentsInfo? = null
        var nextPage: Page? = null
        var isLoadingMore = false
        var sortMode = SortMode.TOP

        val recycler = RecyclerView(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            layoutManager = LinearLayoutManager(activity)
            clipToPadding = false
            setPadding(0, dp(6), 0, dp(20))
        }

        val loadingSpinner = ProgressBar(activity).apply {
            layoutParams = FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER)
        }

        val stateContainer = LinearLayout(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            visibility = View.GONE
        }
        val stateMessage = TextView(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setTextColor(onSurfaceVariant)
            gravity = Gravity.CENTER
        }
        val retryBtn = MaterialButton(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(40)
            ).apply { topMargin = dp(12) }
            backgroundTintList = ColorStateList.valueOf(secondaryContainer)
            setTextColor(onSecondaryContainer)
            cornerRadius = dp(20)
            setText(R.string.retry)
            visibility = View.GONE
        }
        stateContainer.addView(stateMessage)
        stateContainer.addView(retryBtn)

        bodyContainer.addView(recycler)
        bodyContainer.addView(loadingSpinner)
        bodyContainer.addView(stateContainer)
        root.addView(bodyContainer)

        fun decodeCommentText(item: CommentsInfoItem): CharSequence {
            val raw = item.commentText?.content.orEmpty()
            return if (raw.contains("<")) {
                HtmlCompat.fromHtml(raw, HtmlCompat.FROM_HTML_MODE_COMPACT).trim()
            } else {
                raw.trim()
            }
        }

        fun rebuildDisplayedList() {
            displayedComments.clear()
            if (sortMode == SortMode.NEWEST) {
                displayedComments.addAll(
                    allComments.sortedByDescending {
                        it.uploadDate?.offsetDateTime()?.toEpochSecond() ?: 0L
                    }
                )
            } else {
                displayedComments.addAll(allComments)
            }
            recycler.adapter?.notifyDataSetChanged()
        }

        fun buildCommentItemView(
            item: CommentsInfoItem,
            isReply: Boolean,
            onToggleReplies: (() -> Unit)?
        ): View {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setPadding(
                    dp(if (isReply) 52 else 16),
                    dp(if (isReply) 8 else 11),
                    dp(16),
                    dp(if (isReply) 6 else 11)
                )
            }

            val avatarSize = dp(if (isReply) 26 else 36)
            val avatar = ImageView(activity).apply {
                layoutParams = LinearLayout.LayoutParams(avatarSize, avatarSize).apply {
                    marginEnd = dp(12)
                    topMargin = dp(2)
                }
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(surfaceHigh)
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, outline: Outline) {
                        outline.setOval(0, 0, v.width, v.height)
                    }
                }
                clipToOutline = true
                val url = item.uploaderAvatars.firstOrNull()?.url
                if (!url.isNullOrBlank()) load(url) else setImageResource(R.drawable.ic_person)
            }

            val openAuthorChannel = View.OnClickListener {
                val url = item.uploaderUrl
                if (!url.isNullOrBlank()) {
                    onBeforeNavigateAway?.invoke()
                    dialog.dismiss()
                    NavigationHelper.openChannelFragment(
                        activity.supportFragmentManager,
                        serviceId,
                        url,
                        item.uploaderName.orEmpty()
                    )
                }
            }
            avatar.setOnClickListener(openAuthorChannel)

            val contentCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            // Meta line: author + date + pinned badge
            val metaRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val authorTv = TextView(activity).apply {
                text = Localization.localizeUserName(item.uploaderName.orEmpty())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(onSurfaceVariant)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setOnClickListener(openAuthorChannel)
            }
            metaRow.addView(authorTv)

            val dateStr = item.textualUploadDate.orEmpty()
            if (dateStr.isNotBlank()) {
                metaRow.addView(
                    TextView(activity).apply {
                        text = " · $dateStr"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                        setTextColor(onSurfaceVariant)
                        maxLines = 1
                    }
                )
            }

            if (item.isPinned) {
                metaRow.addView(
                    TextView(activity).apply {
                        text = "  •  Pinned"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                        setTextColor(primary)
                        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    }
                )
            }
            contentCol.addView(metaRow)

            // Comment body
            val bodyTv = TextView(activity).apply {
                text = decodeCommentText(item)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(onSurface)
                setLineSpacing(dp(2).toFloat(), 1f)
                setPadding(0, dp(4), 0, dp(6))
            }
            contentCol.addView(bodyTv)

            // Action row: likes + creator heart + replies pill
            val statsRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val likeIcon = ImageView(activity).apply {
                layoutParams = LinearLayout.LayoutParams(dp(15), dp(15)).apply {
                    marginEnd = dp(5)
                }
                setImageResource(R.drawable.ic_thumb_up)
                imageTintList = ColorStateList.valueOf(onSurfaceVariant)
            }
            statsRow.addView(likeIcon)

            val likesStr = if (item.likeCount > 0) {
                Localization.shortCount(activity, item.likeCount.toLong())
            } else {
                ""
            }
            if (likesStr.isNotBlank()) {
                statsRow.addView(
                    TextView(activity).apply {
                        text = likesStr
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                        setTextColor(onSurfaceVariant)
                        setPadding(0, 0, dp(12), 0)
                    }
                )
            }

            if (item.isHeartedByUploader) {
                statsRow.addView(
                    TextView(activity).apply {
                        text = "♥"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        setTextColor(Color.parseColor("#FFFF2D55"))
                        setPadding(0, 0, dp(12), 0)
                    }
                )
            }

            if (!isReply && item.replies != null && onToggleReplies != null) {
                val replyId = item.commentId ?: item.hashCode().toString()
                val expanded = expandedReplyIds.contains(replyId)
                val loading = loadingReplyIds.contains(replyId)
                val replyLabel = when {
                    loading -> activity.getString(R.string.shorts_comments_loading_replies)
                    expanded -> activity.getString(R.string.shorts_comments_hide_replies)
                    item.replyCount > 0 -> Localization.replyCount(activity, item.replyCount)
                    else -> activity.getString(R.string.shorts_comments_view_replies)
                }
                val replyBtn = TextView(activity).apply {
                    text = replyLabel
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    setTextColor(primary)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    setBackgroundResource(R.drawable.bg_m3_about_badge)
                    backgroundTintList = ColorStateList.valueOf(secondaryContainer)
                    setOnClickListener { onToggleReplies() }
                }
                statsRow.addView(replyBtn)
            }
            contentCol.addView(statsRow)

            row.addView(avatar)
            row.addView(contentCol)
            return row
        }

        val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount(): Int = displayedComments.size

            override fun onCreateViewHolder(
                parent: ViewGroup,
                viewType: Int
            ): RecyclerView.ViewHolder {
                val container = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                return object : RecyclerView.ViewHolder(container) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val container = holder.itemView as LinearLayout
                container.removeAllViews()
                val item = displayedComments[position]
                val replyId = item.commentId ?: item.hashCode().toString()

                container.addView(
                    buildCommentItemView(item, isReply = false) {
                        if (expandedReplyIds.contains(replyId)) {
                            expandedReplyIds.remove(replyId)
                            notifyItemChanged(holder.bindingAdapterPosition)
                            return@buildCommentItemView
                        }
                        val cached = loadedReplies[replyId]
                        if (cached != null) {
                            expandedReplyIds.add(replyId)
                            notifyItemChanged(holder.bindingAdapterPosition)
                            return@buildCommentItemView
                        }
                        val repliesPage = item.replies ?: return@buildCommentItemView
                        val info = currentCommentsInfo ?: return@buildCommentItemView
                        if (loadingReplyIds.contains(replyId)) return@buildCommentItemView

                        loadingReplyIds.add(replyId)
                        notifyItemChanged(holder.bindingAdapterPosition)
                        disposables.add(
                            ExtractorHelper.getMoreCommentItems(
                                serviceId,
                                info,
                                repliesPage
                            )
                                .subscribeOn(Schedulers.io())
                                .observeOn(AndroidSchedulers.mainThread())
                                .subscribe({ page ->
                                    loadingReplyIds.remove(replyId)
                                    loadedReplies[replyId] = page.items.orEmpty()
                                    expandedReplyIds.add(replyId)
                                    val pos = holder.bindingAdapterPosition
                                    if (pos != RecyclerView.NO_POSITION) {
                                        notifyItemChanged(pos)
                                    }
                                }, {
                                    loadingReplyIds.remove(replyId)
                                    val pos = holder.bindingAdapterPosition
                                    if (pos != RecyclerView.NO_POSITION) {
                                        notifyItemChanged(pos)
                                    }
                                })
                        )
                    }
                )

                if (expandedReplyIds.contains(replyId)) {
                    loadedReplies[replyId]?.forEach { reply ->
                        container.addView(buildCommentItemView(reply, isReply = true, onToggleReplies = null))
                    }
                }
            }
        }
        recycler.adapter = adapter

        fun loadMore() {
            val info = currentCommentsInfo ?: return
            val page = nextPage ?: return
            if (isLoadingMore) return
            isLoadingMore = true
            disposables.add(
                ExtractorHelper.getMoreCommentItems(serviceId, info, page)
                    .subscribeOn(Schedulers.io())
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe({ more ->
                        if (activity.isFinishing || activity.isDestroyed) return@subscribe
                        isLoadingMore = false
                        nextPage = more.nextPage
                        val newItems = more.items.orEmpty()
                        if (newItems.isNotEmpty()) {
                            allComments.addAll(newItems)
                            rebuildDisplayedList()
                        }
                    }, {
                        isLoadingMore = false
                    })
            )
        }

        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0) return
                val lm = rv.layoutManager as? LinearLayoutManager ?: return
                val lastVisible = lm.findLastVisibleItemPosition()
                if (lastVisible >= displayedComments.size - 5 && nextPage != null && !isLoadingMore) {
                    loadMore()
                }
            }
        })

        fun fetchInitial() {
            loadingSpinner.visibility = View.VISIBLE
            stateContainer.visibility = View.GONE
            retryBtn.visibility = View.GONE
            disposables.add(
                ExtractorHelper.getCommentsInfo(serviceId, streamUrl, false)
                    .subscribeOn(Schedulers.io())
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe({ info ->
                        if (activity.isFinishing || activity.isDestroyed) return@subscribe
                        loadingSpinner.visibility = View.GONE
                        currentCommentsInfo = info
                        nextPage = info.nextPage
                        val total = info.commentsCount
                        if (total >= 0) {
                            countTv.text = Localization.shortCount(activity, total.toLong())
                            onCountLoaded?.invoke(total)
                        }
                        if (info.isCommentsDisabled) {
                            stateMessage.setText(R.string.comments_are_disabled)
                            stateContainer.visibility = View.VISIBLE
                            return@subscribe
                        }
                        allComments.clear()
                        allComments.addAll(info.relatedItems.orEmpty())
                        if (allComments.isEmpty()) {
                            stateMessage.setText(R.string.no_comments)
                            stateContainer.visibility = View.VISIBLE
                        } else {
                            rebuildDisplayedList()
                        }
                    }, {
                        if (activity.isFinishing || activity.isDestroyed) return@subscribe
                        loadingSpinner.visibility = View.GONE
                        stateMessage.setText(R.string.shorts_comments_error)
                        retryBtn.visibility = View.VISIBLE
                        stateContainer.visibility = View.VISIBLE
                    })
            )
        }

        topChip.setOnClickListener {
            if (sortMode != SortMode.TOP) {
                sortMode = SortMode.TOP
                rebuildDisplayedList()
                recycler.scrollToPosition(0)
            }
        }
        newestChip.setOnClickListener {
            if (sortMode != SortMode.NEWEST) {
                sortMode = SortMode.NEWEST
                rebuildDisplayedList()
                recycler.scrollToPosition(0)
            }
        }
        retryBtn.setOnClickListener { fetchInitial() }

        dialog.setContentView(root)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                ?.let { sheet ->
                    sheet.backgroundTintList = ColorStateList.valueOf(surfaceColor)
                    BottomSheetBehavior.from(sheet).apply {
                        peekHeight = sheetHeight
                        state = BottomSheetBehavior.STATE_EXPANDED
                        skipCollapsed = true
                    }
                }
        }
        dialog.setOnDismissListener { disposables.clear() }
        dialog.window?.decorView?.setBackgroundColor(Color.TRANSPARENT)
        dialog.show()
        fetchInitial()
    }
}
