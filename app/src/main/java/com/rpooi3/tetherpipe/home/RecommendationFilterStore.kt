/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.home

import android.content.Context
import android.content.SharedPreferences
import com.rpooi3.tetherpipe.innertube.YouTubeInnerTubeClient
import com.rpooi3.tetherpipe.likes.LikedVideosManager
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * Persistently remembers channels ("Don't recommend channel") and individual videos
 * ("Remove video") hidden from the Home recommendation feed.
 */
object RecommendationFilterStore {

    private const val PREFS_NAME = "tetherpipe_home_recommendation_filters"
    private const val KEY_HIDDEN_VIDEOS = "hidden_video_keys"
    private const val KEY_HIDDEN_CHANNELS = "hidden_channel_keys"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun videoKey(item: StreamInfoItem): String {
        val vid = LikedVideosManager.extractVideoId(item.url)
        return vid?.takeIf { it.isNotBlank() } ?: item.url.orEmpty().trim()
    }

    private fun channelKeys(item: StreamInfoItem): Set<String> {
        val out = LinkedHashSet<String>()
        val url = item.uploaderUrl?.trim().orEmpty()
        if (url.isNotEmpty()) {
            out.add("url:${url.lowercase()}")
            YouTubeInnerTubeClient.extractChannelId(url)?.let { id ->
                out.add("id:${id.lowercase()}")
            }
        }
        val name = item.uploaderName?.trim().orEmpty()
        if (name.isNotEmpty()) {
            out.add("name:${name.lowercase()}")
        }
        return out
    }

    fun hideVideo(context: Context, item: StreamInfoItem) {
        val key = videoKey(item)
        if (key.isBlank()) return
        val sp = prefs(context)
        val set = HashSet(sp.getStringSet(KEY_HIDDEN_VIDEOS, emptySet()) ?: emptySet())
        set.add(key)
        sp.edit().putStringSet(KEY_HIDDEN_VIDEOS, set).apply()
    }

    fun hideChannel(context: Context, item: StreamInfoItem) {
        val keys = channelKeys(item)
        if (keys.isEmpty()) return
        val sp = prefs(context)
        val set = HashSet(sp.getStringSet(KEY_HIDDEN_CHANNELS, emptySet()) ?: emptySet())
        set.addAll(keys)
        sp.edit().putStringSet(KEY_HIDDEN_CHANNELS, set).apply()
    }

    fun isHidden(context: Context, item: StreamInfoItem): Boolean {
        val sp = prefs(context)
        val hiddenVideos = sp.getStringSet(KEY_HIDDEN_VIDEOS, emptySet()) ?: emptySet()
        if (videoKey(item) in hiddenVideos) return true
        val hiddenChannels = sp.getStringSet(KEY_HIDDEN_CHANNELS, emptySet()) ?: emptySet()
        if (hiddenChannels.isEmpty()) return false
        return channelKeys(item).any { it in hiddenChannels }
    }

    fun <T : org.schabi.newpipe.extractor.InfoItem> filter(context: Context, items: List<T>): List<T> {
        if (items.isEmpty()) return items
        return items.filterNot { item ->
            item is StreamInfoItem && isHidden(context, item)
        }
    }
}
