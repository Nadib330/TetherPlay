/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.likes

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.util.image.ImageStrategy
import java.util.concurrent.CopyOnWriteArraySet

enum class LocalVideoRating {
    NONE,
    LIKE,
    DISLIKE
}

@Serializable
data class LikedVideoRecord(
    val videoId: String,
    val url: String,
    val title: String,
    val uploaderName: String = "",
    val uploaderUrl: String = "",
    val thumbnailUrl: String = "",
    val duration: Long = -1L,
    val likedAtMs: Long = System.currentTimeMillis()
) {
    fun toStreamInfoItem(): StreamInfoItem {
        val item = StreamInfoItem(
            ServiceList.YouTube.serviceId,
            url,
            title,
            StreamType.VIDEO_STREAM
        )
        item.uploaderName = uploaderName
        if (uploaderUrl.isNotBlank()) {
            item.uploaderUrl = uploaderUrl
        }
        item.duration = duration
        val thumb = thumbnailUrl.ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }
        item.thumbnails = ImageStrategy.dbUrlToImageList(thumb)
        return item
    }
}

object LikedVideosManager {
    private const val PREFS_NAME = "tetherpipe_liked_videos"
    private const val KEY_LIKED_LIST = "liked_videos_json"
    private const val KEY_RATING_PREFIX = "rating_"

    private val json = Json { ignoreUnknownKeys = true }
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @JvmStatic
    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    @JvmStatic
    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        listeners.forEach { runCatching { it() } }
    }

    @JvmStatic
    fun extractVideoId(urlOrId: String?): String? {
        if (urlOrId.isNullOrBlank()) return null
        val trimmed = urlOrId.trim()
        if (trimmed.matches(Regex("^[A-Za-z0-9_-]{11}$"))) return trimmed
        val patterns = listOf(
            Regex("""[?&]v=([A-Za-z0-9_-]{11})"""),
            Regex("""youtu\.be/([A-Za-z0-9_-]{11})"""),
            Regex("""/shorts/([A-Za-z0-9_-]{11})"""),
            Regex("""/embed/([A-Za-z0-9_-]{11})"""),
            Regex("""/live/([A-Za-z0-9_-]{11})""")
        )
        for (p in patterns) {
            p.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return null
    }

    @JvmStatic
    fun getRating(context: Context, videoId: String?): LocalVideoRating {
        if (videoId.isNullOrBlank()) return LocalVideoRating.NONE
        val raw = prefs(context).getString(KEY_RATING_PREFIX + videoId, null) ?: return LocalVideoRating.NONE
        return runCatching { LocalVideoRating.valueOf(raw) }.getOrDefault(LocalVideoRating.NONE)
    }

    @JvmStatic
    fun setRating(context: Context, info: StreamInfo, rating: LocalVideoRating) {
        val videoId = extractVideoId(info.id) ?: extractVideoId(info.originalUrl)
            ?: extractVideoId(info.url) ?: return
        val thumbUrl = info.thumbnails.lastOrNull()?.url
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        val record = LikedVideoRecord(
            videoId = videoId,
            url = "https://www.youtube.com/watch?v=$videoId",
            title = info.name.orEmpty(),
            uploaderName = info.uploaderName.orEmpty(),
            uploaderUrl = info.uploaderUrl.orEmpty(),
            thumbnailUrl = thumbUrl,
            duration = info.duration,
            likedAtMs = System.currentTimeMillis()
        )
        setRatingForRecord(context, record, rating)
    }

    @JvmStatic
    fun setRatingForRecord(context: Context, record: LikedVideoRecord, rating: LocalVideoRating) {
        val p = prefs(context)
        val current = getLikedVideos(context).toMutableList()
        current.removeAll { it.videoId == record.videoId }
        if (rating == LocalVideoRating.LIKE) {
            current.add(0, record.copy(likedAtMs = System.currentTimeMillis()))
        }
        val editor = p.edit()
        if (rating == LocalVideoRating.NONE) {
            editor.remove(KEY_RATING_PREFIX + record.videoId)
        } else {
            editor.putString(KEY_RATING_PREFIX + record.videoId, rating.name)
        }
        editor.putString(KEY_LIKED_LIST, json.encodeToString(current))
        editor.apply()
        notifyListeners()
    }

    @JvmStatic
    fun removeLikedVideo(context: Context, videoId: String) {
        val p = prefs(context)
        val current = getLikedVideos(context).filterNot { it.videoId == videoId }
        p.edit()
            .remove(KEY_RATING_PREFIX + videoId)
            .putString(KEY_LIKED_LIST, json.encodeToString(current))
            .apply()
        notifyListeners()
    }

    @JvmStatic
    fun getLikedVideos(context: Context): List<LikedVideoRecord> {
        val raw = prefs(context).getString(KEY_LIKED_LIST, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<LikedVideoRecord>>(raw)
        }.getOrDefault(emptyList())
    }

    @JvmStatic
    fun getLikedStreamItems(context: Context): List<StreamInfoItem> =
        getLikedVideos(context).map { it.toStreamInfoItem() }
}
