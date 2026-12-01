/*
 * SPDX-FileCopyrightText: 2026 TetherPlay contributors
 * Shorts disk cache & head-byte prefetcher inspired by LiTube's ShortsMediaPreloader
 * (https://github.com/HydeYYHH/litube, GPL-3.0)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.shorts

import android.content.Context
import android.net.Uri
import com.google.android.exoplayer2.database.StandaloneDatabaseProvider
import com.google.android.exoplayer2.upstream.DataSource
import com.google.android.exoplayer2.upstream.DataSpec
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource
import com.google.android.exoplayer2.upstream.cache.CacheDataSource
import com.google.android.exoplayer2.upstream.cache.CacheWriter
import com.google.android.exoplayer2.upstream.cache.LeastRecentlyUsedCacheEvictor
import com.google.android.exoplayer2.upstream.cache.SimpleCache
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Shared LRU disk cache + bounded head-byte prefetcher for Shorts playback.
 * Pre-warms the first ~1.5 MB of upcoming Shorts so vertical swipes hit warm local bytes
 * instead of stalling on a cold HTTP handshake.
 */
object ShortsMediaCache {

    private const val CACHE_DIR_NAME = "tetherplay_shorts_cache"
    private const val MAX_CACHE_BYTES = 64L * 1024L * 1024L // 64 MB LRU
    private const val VIDEO_PREFETCH_BYTES = 1_500_000L
    private const val AUDIO_PREFETCH_BYTES = 320_000L

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36"

    @Volatile
    private var cacheInstance: SimpleCache? = null
    private val cacheLock = Any()

    private val prefetchExecutor = Executors.newFixedThreadPool(2)
    private val activeTasks = ConcurrentHashMap<String, Future<*>>()
    private val activeWriters = ConcurrentHashMap<String, CacheWriter>()

    private fun getCache(context: Context): SimpleCache {
        cacheInstance?.let { return it }
        synchronized(cacheLock) {
            cacheInstance?.let { return it }
            val dir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME)
            if (!dir.exists()) dir.mkdirs()
            val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)
            val dbProvider = StandaloneDatabaseProvider(context.applicationContext)
            return SimpleCache(dir, evictor, dbProvider).also { cacheInstance = it }
        }
    }

    private fun createUpstreamFactory(): DefaultHttpDataSource.Factory {
        return DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(12_000)
            .setUserAgent(USER_AGENT)
    }

    fun createCacheDataSourceFactory(context: Context): DataSource.Factory {
        return CacheDataSource.Factory()
            .setCache(getCache(context))
            .setUpstreamDataSourceFactory(createUpstreamFactory())
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /**
     * Pre-warms the head of the given Short's video (and optional audio) streams.
     * Yields immediately when [claimVideo] is called for foreground playback.
     */
    fun prefetchShort(context: Context, videoId: String, videoUrl: String, audioUrl: String?) {
        val key = "$videoId:v"
        if (activeTasks.containsKey(key)) return

        val appCtx = context.applicationContext
        val future = prefetchExecutor.submit {
            try {
                warmUrl(appCtx, key, videoUrl, VIDEO_PREFETCH_BYTES)
                if (!audioUrl.isNullOrBlank() && !Thread.currentThread().isInterrupted) {
                    warmUrl(appCtx, "$videoId:a", audioUrl, AUDIO_PREFETCH_BYTES)
                }
            } catch (_: Throwable) {
                // Best-effort warming only
            } finally {
                activeTasks.remove(key)
                activeWriters.remove(key)
                activeWriters.remove("$videoId:a")
            }
        }
        activeTasks[key] = future
    }

    /**
     * Called when foreground playback claims [videoId] so speculative byte reads yield the pipe.
     */
    fun claimVideo(videoId: String) {
        val vKey = "$videoId:v"
        val aKey = "$videoId:a"
        activeWriters.remove(vKey)?.cancel()
        activeWriters.remove(aKey)?.cancel()
        activeTasks.remove(vKey)?.cancel(true)
    }

    fun cancelAllPrefetches() {
        activeWriters.values.forEach { runCatching { it.cancel() } }
        activeWriters.clear()
        activeTasks.values.forEach { it.cancel(true) }
        activeTasks.clear()
    }

    private fun warmUrl(context: Context, writerKey: String, url: String, lengthBytes: Long) {
        val cache = getCache(context)
        val uri = Uri.parse(url)
        val dataSpec = DataSpec.Builder()
            .setUri(uri)
            .setPosition(0L)
            .setLength(lengthBytes)
            .build()

        // Skip if already warmed in cache
        val cachedBytes = cache.getCachedBytes(uri.toString(), 0L, lengthBytes)
        if (cachedBytes >= lengthBytes / 2) return

        val cacheDataSource = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(createUpstreamFactory())
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .createDataSource()

        val writer = CacheWriter(
            cacheDataSource,
            dataSpec,
            ByteArray(64 * 1024),
            null
        )
        activeWriters[writerKey] = writer
        writer.cache()
    }
}
