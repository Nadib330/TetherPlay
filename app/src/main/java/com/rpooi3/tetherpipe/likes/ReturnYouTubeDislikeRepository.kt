/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.likes

import com.grack.nanojson.JsonParser
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.schedulers.Schedulers
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class VoteCounts(
    val likes: Long = -1L,
    val dislikes: Long = -1L
)

/**
 * Fetches community dislike (and fallback like) counts from the Return YouTube Dislike API
 * (https://returnyoutubedislikeapi.com/votes?videoId=...), modeled after LiTube's MediaVoteRepository.
 */
object ReturnYouTubeDislikeRepository {

    private const val ENDPOINT = "https://returnyoutubedislikeapi.com/votes?videoId="
    private const val CACHE_TTL_MS = 15L * 60L * 1000L

    private data class CacheEntry(val counts: VoteCounts, val fetchedAtMs: Long)

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .build()
    }

    @JvmStatic
    fun getCached(videoId: String?): VoteCounts? {
        if (videoId.isNullOrBlank()) return null
        val entry = cache[videoId] ?: return null
        return if (System.currentTimeMillis() - entry.fetchedAtMs <= CACHE_TTL_MS) {
            entry.counts
        } else {
            null
        }
    }

    @JvmStatic
    fun fetchVotesBlocking(videoId: String?): VoteCounts {
        if (videoId.isNullOrBlank()) return VoteCounts()
        getCached(videoId)?.let { return it }

        val request = Request.Builder()
            .url(ENDPOINT + videoId)
            .header("Accept", "application/json")
            .header("User-Agent", "TetherPlay/2.3.1")
            .get()
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return VoteCounts()
                val body = response.body?.string() ?: return VoteCounts()
                val obj = JsonParser.`object`().from(body)
                val likes = if (obj.containsKey("likes")) obj.getLong("likes", -1L) else -1L
                val dislikes = if (obj.containsKey("dislikes")) obj.getLong("dislikes", -1L) else -1L
                val counts = VoteCounts(
                    likes = if (likes >= 0L) likes else -1L,
                    dislikes = if (dislikes >= 0L) dislikes else -1L
                )
                if (counts.dislikes >= 0L || counts.likes >= 0L) {
                    cache[videoId] = CacheEntry(counts, System.currentTimeMillis())
                }
                counts
            }
        } catch (_: Throwable) {
            VoteCounts()
        }
    }

    @JvmStatic
    fun fetchVotesRx(videoId: String?): Single<VoteCounts> {
        if (videoId.isNullOrBlank()) return Single.just(VoteCounts())
        getCached(videoId)?.let { return Single.just(it) }
        return Single.fromCallable { fetchVotesBlocking(videoId) }
            .subscribeOn(Schedulers.io())
            .onErrorReturnItem(VoteCounts())
    }
}
