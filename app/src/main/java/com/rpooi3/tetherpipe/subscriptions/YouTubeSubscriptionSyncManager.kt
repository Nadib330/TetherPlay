/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * Sync architecture borrowed from Metroloop SyncUtils.kt (https://github.com/Nadib330/Metroloop)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.subscriptions

import android.content.Context
import com.rpooi3.tetherpipe.auth.YouTubeAuthManager
import com.rpooi3.tetherpipe.innertube.YouTubeInnerTubeClient
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.schedulers.Schedulers
import org.schabi.newpipe.NewPipeDatabase
import org.schabi.newpipe.database.subscription.SubscriptionEntity
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

object YouTubeSubscriptionSyncManager {

    class SignInRequiredException : IOException("YouTube sign-in is required for subscriptions")

    private const val MAX_RETRIES = 3
    private const val INITIAL_RETRY_DELAY_MS = 1_000L
    private const val AUTO_SYNC_COOLDOWN_MS = 10 * 60 * 1_000L // 10 minutes

    private val syncExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "TetherPipe-YouTubeSync").apply { isDaemon = true }
    }
    private val syncScheduler = Schedulers.from(syncExecutor)
    private val syncLock = ReentrantLock()

    private fun <T> withRetry(
        maxRetries: Int = MAX_RETRIES,
        initialDelayMs: Long = INITIAL_RETRY_DELAY_MS,
        block: () -> T
    ): T {
        var currentDelay = initialDelayMs
        var lastError: Throwable? = null
        repeat(maxRetries) { attempt ->
            try {
                return block()
            } catch (e: SignInRequiredException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                if (attempt < maxRetries - 1) {
                    runCatching { Thread.sleep(currentDelay) }
                    currentDelay *= 2
                }
            }
        }
        throw lastError ?: IOException("Sync failed after $maxRetries attempts")
    }

    /**
     * Safe diff-based subscription sync (ported from Metroloop SyncUtils):
     * - Serialized via ReentrantLock so concurrent syncs never collide
     * - Retries 3x with exponential backoff on transient failures
     * - NEVER wipes local subscriptions on partial/failed responses; only removes channels
     *   absent from a verified complete remote snapshot
     */
    @JvmStatic
    @JvmOverloads
    fun syncFromYouTubeBlocking(context: Context, force: Boolean = true): Int = syncLock.withLock {
        val appContext = context.applicationContext
        if (!YouTubeAuthManager.isLoggedIn(appContext)) {
            throw SignInRequiredException()
        }

        if (!force) {
            val elapsed = System.currentTimeMillis() - YouTubeAuthManager.getLastFullSyncMs(appContext)
            if (elapsed in 0 until AUTO_SYNC_COOLDOWN_MS) {
                return@withLock NewPipeDatabase.getInstance(appContext).subscriptionDAO()
                    .getAll().blockingFirst().size
            }
        }

        val snapshot = withRetry {
            YouTubeInnerTubeClient.fetchAllSubscriptionsSnapshot(appContext)
        }

        // Re-verify login after network call (Metroloop auth-first logout barrier)
        if (!YouTubeAuthManager.isLoggedIn(appContext)) {
            return@withLock 0
        }

        val dao = NewPipeDatabase.getInstance(appContext).subscriptionDAO()
        val remoteChannels = snapshot.channels
        val remoteUrlSet = remoteChannels.mapNotNull { it.url }.toSet()

        if (remoteChannels.isNotEmpty()) {
            dao.upsertAll(remoteChannels)
        }

        // Only remove channels when we received a complete authenticated snapshot
        if (snapshot.isComplete) {
            val prevRemoteIds = YouTubeAuthManager.getPreviousRemoteSubscriptionIds(appContext)
            val existingLocal = runCatching { dao.getAll().blockingFirst() }.getOrDefault(emptyList())

            existingLocal.forEach { local ->
                val url = local.url ?: return@forEach
                val inRemote = url in remoteUrlSet
                // If we have a previous snapshot, only drop items that were previously synced and removed;
                // on first complete snapshot with remote items, mirror remote cleanly.
                val shouldRemove = if (prevRemoteIds != null) {
                    url in prevRemoteIds && !inRemote
                } else {
                    remoteUrlSet.isNotEmpty() && !inRemote
                }
                if (shouldRemove) {
                    dao.deleteSubscription(local.serviceId, url)
                }
            }
            YouTubeAuthManager.savePreviousRemoteSubscriptionIds(appContext, remoteUrlSet)
            YouTubeAuthManager.setLastFullSyncMs(appContext, System.currentTimeMillis())
        }

        return@withLock remoteChannels.size
    }

    @JvmStatic
    @JvmOverloads
    fun syncFromYouTube(context: Context, force: Boolean = true): Single<Int> =
        Single.fromCallable { syncFromYouTubeBlocking(context.applicationContext, force) }
            .subscribeOn(syncScheduler)

    @JvmStatic
    fun subscribeBlocking(context: Context, info: ChannelInfo) = syncLock.withLock {
        val appContext = context.applicationContext
        if (!YouTubeAuthManager.isLoggedIn(appContext)) {
            throw SignInRequiredException()
        }
        val channelId = YouTubeInnerTubeClient.extractChannelId(info.id)
            ?: YouTubeInnerTubeClient.extractChannelId(info.url)
            ?: throw IOException("Could not determine YouTube channel ID for ${info.url}")

        withRetry { YouTubeInnerTubeClient.subscribe(appContext, channelId) }

        val canonicalUrl = "https://www.youtube.com/channel/$channelId"
        val entity = SubscriptionEntity.from(info).apply {
            serviceId = ServiceList.YouTube.serviceId
            url = canonicalUrl
        }
        NewPipeDatabase.getInstance(appContext).subscriptionDAO().upsertAll(listOf(entity))

        // Update tracked remote snapshot so next diff sync recognizes this addition
        YouTubeAuthManager.getPreviousRemoteSubscriptionIds(appContext)?.let { prev ->
            YouTubeAuthManager.savePreviousRemoteSubscriptionIds(appContext, prev + canonicalUrl)
        }
    }

    @JvmStatic
    fun subscribeByUrlBlocking(
        context: Context,
        channelUrl: String,
        name: String,
        avatarUrl: String?,
        subscriberCount: Long
    ) = syncLock.withLock {
        val appContext = context.applicationContext
        if (!YouTubeAuthManager.isLoggedIn(appContext)) {
            throw SignInRequiredException()
        }
        val channelId = YouTubeInnerTubeClient.extractChannelId(channelUrl)
            ?: throw IOException("Could not determine YouTube channel ID for $channelUrl")

        withRetry { YouTubeInnerTubeClient.subscribe(appContext, channelId) }

        val canonicalUrl = "https://www.youtube.com/channel/$channelId"
        val entity = SubscriptionEntity(
            serviceId = ServiceList.YouTube.serviceId,
            url = canonicalUrl,
            name = name,
            avatarUrl = avatarUrl,
            subscriberCount = subscriberCount,
            description = ""
        )
        NewPipeDatabase.getInstance(appContext).subscriptionDAO().upsertAll(listOf(entity))

        YouTubeAuthManager.getPreviousRemoteSubscriptionIds(appContext)?.let { prev ->
            YouTubeAuthManager.savePreviousRemoteSubscriptionIds(appContext, prev + canonicalUrl)
        }
    }

    @JvmStatic
    fun unsubscribeBlocking(context: Context, urlOrId: String) = syncLock.withLock {
        val appContext = context.applicationContext
        if (!YouTubeAuthManager.isLoggedIn(appContext)) {
            throw SignInRequiredException()
        }
        val channelId = YouTubeInnerTubeClient.extractChannelId(urlOrId)
            ?: throw IOException("Could not determine YouTube channel ID for $urlOrId")

        withRetry { YouTubeInnerTubeClient.unsubscribe(appContext, channelId) }

        val canonicalUrl = "https://www.youtube.com/channel/$channelId"
        val dao = NewPipeDatabase.getInstance(appContext).subscriptionDAO()
        dao.deleteSubscription(ServiceList.YouTube.serviceId, urlOrId)
        dao.deleteSubscription(ServiceList.YouTube.serviceId, canonicalUrl)

        YouTubeAuthManager.getPreviousRemoteSubscriptionIds(appContext)?.let { prev ->
            YouTubeAuthManager.savePreviousRemoteSubscriptionIds(appContext, prev - canonicalUrl)
        }
    }

    @JvmStatic
    fun unsubscribe(context: Context, urlOrId: String): Completable =
        Completable.fromAction { unsubscribeBlocking(context.applicationContext, urlOrId) }
            .subscribeOn(syncScheduler)

    @JvmStatic
    fun clearLocalCacheBlocking(context: Context) = syncLock.withLock {
        NewPipeDatabase.getInstance(context.applicationContext).subscriptionDAO().deleteAll()
    }

    @JvmStatic
    fun clearLocalCache(context: Context): Completable =
        Completable.fromAction { clearLocalCacheBlocking(context.applicationContext) }
            .subscribeOn(syncScheduler)

    /**
     * Metroloop auth-first logout & clear data:
     * forgets account FIRST so running syncs skip, then clears local subscription cache.
     */
    @JvmStatic
    fun logoutAndClearData(context: Context): Completable {
        val appContext = context.applicationContext
        YouTubeAuthManager.signOut(appContext)
        return clearLocalCache(appContext)
    }

    /**
     * Metroloop auth-first logout keeping local cached data.
     */
    @JvmStatic
    fun logoutKeepData(context: Context) {
        YouTubeAuthManager.signOut(context.applicationContext)
    }
}
