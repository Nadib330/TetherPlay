/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * Borrowed & adapted from Metroloop InnerTube/YouTube (https://github.com/Nadib330/Metroloop)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.innertube

import android.content.Context
import com.rpooi3.tetherpipe.auth.YouTubeAccountCandidate
import com.rpooi3.tetherpipe.auth.YouTubeAccountInfo
import com.rpooi3.tetherpipe.auth.YouTubeAuthManager
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.DownloaderImpl
import org.schabi.newpipe.database.subscription.SubscriptionEntity
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.util.Localization
import org.schabi.newpipe.util.image.ImageStrategy
import java.io.IOException

object YouTubeInnerTubeClient {
    private const val WEB_ORIGIN = "https://www.youtube.com"
    private const val WEB_BASE_URL = "https://www.youtube.com/youtubei/v1"
    private const val WEB_CLIENT_NAME = "WEB"
    private const val WEB_CLIENT_VERSION = "2.20261101.01.00"
    private const val WEB_CLIENT_HEADER = "1"

    private const val MUSIC_ORIGIN = "https://music.youtube.com"
    private const val MUSIC_BASE_URL = "https://music.youtube.com/youtubei/v1"
    private const val MUSIC_CLIENT_NAME = "WEB_REMIX"
    private const val MUSIC_CLIENT_VERSION = "1.20261101.01.00"
    private const val MUSIC_CLIENT_HEADER = "67"

    private const val CHROME_DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

    private const val DEFAULT_SUBSCRIBE_PARAMS = "EgIIAhgA"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val json = Json { ignoreUnknownKeys = true }

    data class HomeFeedPage(
        val items: List<StreamInfoItem>,
        val continuation: String?
    )

    data class SubscriptionsPage(
        val channels: List<SubscriptionEntity>,
        val continuation: String?,
        val authenticated: Boolean
    )

    data class SubscriptionsSnapshot(
        val channels: List<SubscriptionEntity>,
        val isComplete: Boolean
    )

    enum class VideoRating(val endpoint: String) {
        LIKE("like/like"),
        DISLIKE("like/dislike"),
        REMOVE("like/removelike")
    }

    private fun buildContextJson(
        context: Context,
        visitorData: String?,
        dataSyncId: String?,
        includeOnBehalfOfUser: Boolean = true,
        clientName: String = WEB_CLIENT_NAME,
        clientVersion: String = WEB_CLIENT_VERSION,
        platform: String = "DESKTOP"
    ): JsonObject {
        val loc = Localization.getPreferredLocalization(context)
        val country = Localization.getPreferredContentCountry(context)
        val hl = loc.languageCode.ifBlank { "en" }
        val gl = country.countryCode.ifBlank { "US" }

        return buildJsonObject {
            put("client", buildJsonObject {
                put("clientName", clientName)
                put("clientVersion", clientVersion)
                put("hl", hl)
                put("gl", gl)
                put("platform", platform)
                if (!visitorData.isNullOrBlank()) {
                    put("visitorData", visitorData)
                }
            })
            if (includeOnBehalfOfUser) {
                val pageId = dataSyncId?.let { YouTubeAuthManager.extractOnBehalfOfUser(it) }
                if (!pageId.isNullOrBlank()) {
                    put("user", buildJsonObject {
                        put("onBehalfOfUser", pageId)
                    })
                }
            }
        }
    }

    /**
     * Fetches a fresh YouTube visitorData token when none is saved yet.
     */
    @JvmStatic
    fun fetchFreshVisitorData(context: Context): String? {
        return runCatching {
            val body = buildJsonObject {
                put("context", buildContextJson(context, null, null, includeOnBehalfOfUser = false))
            }
            val root = executePostRaw(
                endpoint = "visitor_id",
                bodyJson = body,
                cookie = "",
                visitorData = "",
                authUser = "0",
                includeAuth = false
            )
            root["responseContext"]?.jsonObject?.get("visitorData")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?.also { YouTubeAuthManager.saveVisitorData(context, it) }
        }.getOrNull()
    }

    private fun resolveVisitorData(context: Context): String {
        val saved = YouTubeAuthManager.getVisitorData(context)
        if (saved.isNotBlank()) return saved
        return fetchFreshVisitorData(context) ?: YouTubeAuthManager.DEFAULT_VISITOR_DATA
    }

    /**
     * Executes an InnerTube POST request WITHOUT the poisoned X-Goog-PageId header.
     * Uses clean single SAPISIDHASH matching Origin (Metroloop / InnerTubeX standard).
     */
    private fun executePostRaw(
        endpoint: String,
        bodyJson: JsonObject,
        cookie: String,
        visitorData: String,
        authUser: String,
        includeAuth: Boolean,
        origin: String = WEB_ORIGIN,
        baseUrl: String = WEB_BASE_URL,
        clientNameHeader: String = WEB_CLIENT_HEADER,
        clientVersion: String = WEB_CLIENT_VERSION
    ): JsonObject {
        val client = DownloaderImpl.getInstance().client
        val requestBuilder = Request.Builder()
            .url("$baseUrl/$endpoint?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", CHROME_DESKTOP_UA)
            .header("Origin", origin)
            .header("X-Origin", origin)
            .header("Referer", "$origin/")
            .header("X-YouTube-Client-Name", clientNameHeader)
            .header("X-YouTube-Client-Version", clientVersion)
            .header("Accept", "application/json")
            .header("Accept-Language", "en-US,en;q=0.9")

        if (visitorData.isNotBlank()) {
            requestBuilder.header("X-Goog-Visitor-Id", visitorData)
        }

        if (includeAuth && cookie.isNotBlank()) {
            requestBuilder.header("Cookie", cookie)
            requestBuilder.header("X-Goog-AuthUser", YouTubeAuthManager.sanitizeAuthUser(authUser))
            requestBuilder.header("X-YouTube-Bootstrap-Logged-In", "true")
            YouTubeAuthManager.buildAuthorizationHeader(cookie, origin)?.let { auth ->
                requestBuilder.header("Authorization", auth)
            }
        }

        client.newCall(requestBuilder.build()).execute().use { response ->
            val raw = response.body.string()
            if (!response.isSuccessful) {
                throw IOException("InnerTube $endpoint HTTP ${response.code}: ${raw.take(180)}")
            }
            if (raw.isBlank()) {
                throw IOException("Empty response from InnerTube $endpoint")
            }
            return json.parseToJsonElement(raw).jsonObject
        }
    }

    /**
     * Executes an authenticated POST with automatic fallback: if dataSyncId / onBehalfOfUser
     * triggers HTTP 400 or 403 (common on personal accounts), retries without onBehalfOfUser!
     */
    private fun executeAuthenticatedPost(
        context: Context,
        endpoint: String,
        cookie: String,
        visitorData: String,
        dataSyncId: String,
        authUser: String,
        origin: String = WEB_ORIGIN,
        baseUrl: String = WEB_BASE_URL,
        clientName: String = WEB_CLIENT_NAME,
        clientVersion: String = WEB_CLIENT_VERSION,
        clientNameHeader: String = WEB_CLIENT_HEADER,
        extraFields: MutableMap<String, JsonElement> = mutableMapOf()
    ): JsonObject {
        fun buildPayload(withOnBehalf: Boolean): JsonObject = buildJsonObject {
            put(
                "context",
                buildContextJson(
                    context = context,
                    visitorData = visitorData,
                    dataSyncId = dataSyncId,
                    includeOnBehalfOfUser = withOnBehalf,
                    clientName = clientName,
                    clientVersion = clientVersion
                )
            )
            extraFields.forEach { (k, v) -> put(k, v) }
        }

        val hasSyncId = !YouTubeAuthManager.extractOnBehalfOfUser(dataSyncId).isNullOrBlank()
        return try {
            executePostRaw(
                endpoint = endpoint,
                bodyJson = buildPayload(withOnBehalf = hasSyncId),
                cookie = cookie,
                visitorData = visitorData,
                authUser = authUser,
                includeAuth = true,
                origin = origin,
                baseUrl = baseUrl,
                clientNameHeader = clientNameHeader,
                clientVersion = clientVersion
            )
        } catch (e: IOException) {
            if (hasSyncId && (e.message?.contains("HTTP 400") == true || e.message?.contains("HTTP 403") == true)) {
                executePostRaw(
                    endpoint = endpoint,
                    bodyJson = buildPayload(withOnBehalf = false),
                    cookie = cookie,
                    visitorData = visitorData,
                    authUser = authUser,
                    includeAuth = true,
                    origin = origin,
                    baseUrl = baseUrl,
                    clientNameHeader = clientNameHeader,
                    clientVersion = clientVersion
                )
            } else {
                throw e
            }
        }
    }

    /**
     * Fetches account info via music.youtube.com (WEB_REMIX — Metroloop primary)
     * with www.youtube.com (WEB) fallback.
     */
    @JvmStatic
    fun fetchAccountInfo(
        context: Context,
        cookie: String,
        visitorData: String,
        dataSyncId: String,
        authUser: String
    ): YouTubeAccountInfo? {
        val extras = mutableMapOf<String, JsonElement>(
            "deviceTheme" to JsonPrimitive("DEVICE_THEME_SUPPORTED"),
            "userInterfaceTheme" to JsonPrimitive("USER_INTERFACE_THEME_DARK")
        )

        // Primary: Metroloop WEB_REMIX on music.youtube.com
        val musicRoot = runCatching {
            executeAuthenticatedPost(
                context = context,
                endpoint = "account/account_menu",
                cookie = cookie,
                visitorData = visitorData,
                dataSyncId = dataSyncId,
                authUser = authUser,
                origin = MUSIC_ORIGIN,
                baseUrl = MUSIC_BASE_URL,
                clientName = MUSIC_CLIENT_NAME,
                clientVersion = MUSIC_CLIENT_VERSION,
                clientNameHeader = MUSIC_CLIENT_HEADER,
                extraFields = extras
            )
        }.getOrNull()

        parseAccountInfoFromMenu(musicRoot)?.let { return it }

        // Fallback: WEB on www.youtube.com
        val webRoot = runCatching {
            executeAuthenticatedPost(
                context = context,
                endpoint = "account/account_menu",
                cookie = cookie,
                visitorData = visitorData,
                dataSyncId = dataSyncId,
                authUser = authUser,
                origin = WEB_ORIGIN,
                baseUrl = WEB_BASE_URL,
                clientName = WEB_CLIENT_NAME,
                clientVersion = WEB_CLIENT_VERSION,
                clientNameHeader = WEB_CLIENT_HEADER,
                extraFields = extras
            )
        }.getOrNull()

        return parseAccountInfoFromMenu(webRoot)
    }

    private fun parseAccountInfoFromMenu(root: JsonObject?): YouTubeAccountInfo? {
        val header = root?.findFirstObject("activeAccountHeaderRenderer") ?: return null
        val name = header.textFromRuns("accountName")?.takeIf { it.isNotBlank() } ?: return null
        return YouTubeAccountInfo(
            name = name,
            email = header.textFromRuns("email"),
            channelHandle = header.textFromRuns("channelHandle"),
            thumbnailUrl = header.extractThumbnailUrl("accountPhoto")
        )
    }

    /**
     * Fetches available channels / brand accounts via account/accounts_list
     * (WEB_REMIX primary with WEB fallback).
     */
    @JvmStatic
    fun fetchAccountsList(
        context: Context,
        cookie: String,
        visitorData: String,
        dataSyncId: String,
        authUser: String
    ): List<YouTubeAccountCandidate> {
        val root = runCatching {
            executeAuthenticatedPost(
                context = context,
                endpoint = "account/accounts_list",
                cookie = cookie,
                visitorData = visitorData,
                dataSyncId = dataSyncId,
                authUser = authUser,
                origin = MUSIC_ORIGIN,
                baseUrl = MUSIC_BASE_URL,
                clientName = MUSIC_CLIENT_NAME,
                clientVersion = MUSIC_CLIENT_VERSION,
                clientNameHeader = MUSIC_CLIENT_HEADER
            )
        }.getOrNull() ?: runCatching {
            executeAuthenticatedPost(
                context = context,
                endpoint = "account/accounts_list",
                cookie = cookie,
                visitorData = visitorData,
                dataSyncId = dataSyncId,
                authUser = authUser,
                origin = WEB_ORIGIN,
                baseUrl = WEB_BASE_URL,
                clientName = WEB_CLIENT_NAME,
                clientVersion = WEB_CLIENT_VERSION,
                clientNameHeader = WEB_CLIENT_HEADER
            )
        }.getOrNull() ?: return emptyList()

        val accounts = mutableListOf<YouTubeAccountCandidate>()
        collectAccounts(root, accounts)
        return accounts.distinctBy { acc ->
            acc.pageId?.takeIf { it.isNotBlank() }
                ?: acc.dataSyncId?.takeIf { it.isNotBlank() }
                ?: acc.signinUrl?.takeIf { it.isNotBlank() }
                ?: acc.channelHandle?.takeIf { it.isNotBlank() }
                ?: acc.name
        }
    }

    /**
     * Fetches YouTube Home Recommendations:
     * - When signed in: authenticated FEwhat_to_watch + GET youtube.com ytInitialData fallback.
     * - When signed out (or YouTube returns feedNudgeRenderer): curated non-live recommended videos
     *   (watch-history related videos + popular non-live YouTube categories). NEVER the generic Live tab.
     */
    @JvmStatic
    fun fetchHomeFeed(
        context: Context,
        continuation: String? = null,
        seedVideoId: String? = null
    ): HomeFeedPage {
        val useAuth = YouTubeAuthManager.useLoginForBrowse(context)
        val cookie = if (useAuth) YouTubeAuthManager.getCookie(context) else ""
        val visitorData = resolveVisitorData(context)
        val dataSyncId = if (useAuth) YouTubeAuthManager.getDataSyncId(context) else ""
        val authUser = if (useAuth) YouTubeAuthManager.getAuthUser(context) else "0"

        // 1. Continuation load (when paginating)
        if (!continuation.isNullOrBlank()) {
            val extras = mutableMapOf<String, JsonElement>("continuation" to JsonPrimitive(continuation))
            val root = if (useAuth) {
                executeAuthenticatedPost(context, "browse", cookie, visitorData, dataSyncId, authUser, extraFields = extras)
            } else {
                executePostRaw(
                    endpoint = "browse",
                    bodyJson = buildJsonObject {
                        put("context", buildContextJson(context, visitorData, null, includeOnBehalfOfUser = false))
                        put("continuation", continuation)
                    },
                    cookie = "",
                    visitorData = visitorData,
                    authUser = "0",
                    includeAuth = false
                )
            }
            val items = mutableListOf<StreamInfoItem>()
            collectHomeVideos(root, items, HashSet())
            return HomeFeedPage(items = items, continuation = findContinuationToken(root))
        }

        // 2. Signed-in personalized YouTube Home (FEwhat_to_watch)
        if (useAuth && cookie.isNotBlank()) {
            val authBrowse = runCatching {
                val root = executeAuthenticatedPost(
                    context = context,
                    endpoint = "browse",
                    cookie = cookie,
                    visitorData = visitorData,
                    dataSyncId = dataSyncId,
                    authUser = authUser,
                    extraFields = mutableMapOf("browseId" to JsonPrimitive("FEwhat_to_watch"))
                )
                val items = mutableListOf<StreamInfoItem>()
                collectHomeVideos(root, items, HashSet())
                HomeFeedPage(items = items, continuation = findContinuationToken(root))
            }.getOrNull()

            if (authBrowse != null && authBrowse.items.isNotEmpty()) {
                return authBrowse
            }

            // Fallback: direct authenticated GET https://www.youtube.com/ ytInitialData
            val htmlHome = runCatching {
                fetchYtInitialDataJson("$WEB_ORIGIN/", cookie, authUser)?.let { root ->
                    val items = mutableListOf<StreamInfoItem>()
                    collectHomeVideos(root, items, HashSet())
                    HomeFeedPage(items = items, continuation = findContinuationToken(root))
                }
            }.getOrNull()

            if (htmlHome != null && htmlHome.items.isNotEmpty()) {
                return htmlHome
            }
        }

        // 3. Recommended feed when signed out (or watch history paused):
        //    First try related recommendations based on user's most recently watched video
        val collected = mutableListOf<StreamInfoItem>()
        val seenUrls = HashSet<String>()

        if (!seedVideoId.isNullOrBlank()) {
            runCatching {
                val nextRoot = executePostRaw(
                    endpoint = "next",
                    bodyJson = buildJsonObject {
                        put("context", buildContextJson(context, visitorData, null, includeOnBehalfOfUser = false))
                        put("videoId", seedVideoId)
                    },
                    cookie = "",
                    visitorData = visitorData,
                    authUser = "0",
                    includeAuth = false
                )
                collectHomeVideos(nextRoot, collected, seenUrls)
            }
        }

        // 4. Populate rich curated non-live recommended videos across popular YouTube hubs
        //    (News, Sports, Music & Entertainment — strictly filtering out LIVE streams!)
        val curatedHubs = listOf(
            "UCYfdidRxbB8Qhf0Nx7ioOYw", // YouTube News (returns ~190 rich videoRenderer items)
            "UCEgdi0XIXXZ-qJOFPf4JSKw", // YouTube Sports (returns ~30+ videoRenderer items)
            "UC-9-kyTW8ZkZNDHQJ6FgpwQ"  // YouTube Music
        )
        for (hubId in curatedHubs) {
            if (collected.size >= 40) break
            runCatching {
                val hubRoot = executePostRaw(
                    endpoint = "browse",
                    bodyJson = buildJsonObject {
                        put("context", buildContextJson(context, visitorData, null, includeOnBehalfOfUser = false))
                        put("browseId", hubId)
                    },
                    cookie = "",
                    visitorData = visitorData,
                    authUser = "0",
                    includeAuth = false
                )
                val hubItems = mutableListOf<StreamInfoItem>()
                collectHomeVideos(hubRoot, hubItems, HashSet())
                hubItems
                    .filter { it.streamType != StreamType.LIVE_STREAM && it.duration > 0 }
                    .take(18)
                    .forEach { item ->
                        if (seenUrls.add(item.url)) {
                            collected.add(item)
                        }
                    }
            }
        }

        return HomeFeedPage(items = collected, continuation = null)
    }

    /**
     * Fetches a page of subscribed channels via FEchannels (WEB).
     */
    @JvmStatic
    fun fetchSubscriptionsPage(
        context: Context,
        continuation: String? = null
    ): SubscriptionsPage {
        if (!YouTubeAuthManager.isLoggedIn(context)) {
            throw IOException("Not signed in to YouTube")
        }
        val cookie = YouTubeAuthManager.getCookie(context)
        val visitorData = resolveVisitorData(context)
        val dataSyncId = YouTubeAuthManager.getDataSyncId(context)
        val authUser = YouTubeAuthManager.getAuthUser(context)

        val extras = mutableMapOf<String, JsonElement>()
        if (continuation.isNullOrBlank()) {
            extras["browseId"] = JsonPrimitive("FEchannels")
        } else {
            extras["continuation"] = JsonPrimitive(continuation)
        }

        val root = executeAuthenticatedPost(
            context = context,
            endpoint = "browse",
            cookie = cookie,
            visitorData = visitorData,
            dataSyncId = dataSyncId,
            authUser = authUser,
            extraFields = extras
        )

        val authenticated = isResponseLoggedIn(root)
        val channels = mutableListOf<SubscriptionEntity>()
        val seenUrls = HashSet<String>()
        collectSubscribedChannels(root, channels, seenUrls)

        val nextToken = findContinuationToken(root)
        return SubscriptionsPage(
            channels = channels,
            continuation = nextToken,
            authenticated = authenticated
        )
    }

    /**
     * Tier 2 fallback: authenticated /youtubei/v1/guide (sidebar subscriptions).
     */
    private fun fetchSubscriptionsFromGuide(context: Context): List<SubscriptionEntity> {
        val cookie = YouTubeAuthManager.getCookie(context)
        val visitorData = resolveVisitorData(context)
        val dataSyncId = YouTubeAuthManager.getDataSyncId(context)
        val authUser = YouTubeAuthManager.getAuthUser(context)

        val root = executeAuthenticatedPost(
            context = context,
            endpoint = "guide",
            cookie = cookie,
            visitorData = visitorData,
            dataSyncId = dataSyncId,
            authUser = authUser,
            extraFields = mutableMapOf("fetchLiveState" to JsonPrimitive(false))
        )
        val channels = mutableListOf<SubscriptionEntity>()
        val seenUrls = HashSet<String>()
        val subsSection = root.findFirstObject("guideSubscriptionsSectionRenderer") ?: root
        collectGuideSubscriptions(subsSection, channels, seenUrls)
        return channels
    }

    /**
     * Tier 3 fallback: authenticated GET https://www.youtube.com/feed/channels parsing ytInitialData.
     */
    private fun fetchSubscriptionsFromWebPage(context: Context): List<SubscriptionEntity> {
        val cookie = YouTubeAuthManager.getCookie(context)
        val authUser = YouTubeAuthManager.getAuthUser(context)
        val root = fetchYtInitialDataJson("$WEB_ORIGIN/feed/channels", cookie, authUser) ?: return emptyList()
        val channels = mutableListOf<SubscriptionEntity>()
        val seenUrls = HashSet<String>()
        collectSubscribedChannels(root, channels, seenUrls)
        return channels
    }

    /**
     * Fetches an authenticated YouTube webpage and extracts the embedded ytInitialData JSON object.
     */
    private fun fetchYtInitialDataJson(url: String, cookie: String, authUser: String): JsonObject? {
        val client = DownloaderImpl.getInstance().client
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", CHROME_DESKTOP_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Cookie", cookie)
            .header("X-Goog-AuthUser", YouTubeAuthManager.sanitizeAuthUser(authUser))
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val html = resp.body.string()
            val marker = "var ytInitialData = "
            val start = html.indexOf(marker).takeIf { it >= 0 }
                ?: html.indexOf("window[\"ytInitialData\"] = ").takeIf { it >= 0 }
                ?: return null
            val jsonStart = html.indexOf('{', start)
            if (jsonStart < 0) return null

            var depth = 0
            var inString = false
            var escaped = false
            var endIdx = -1
            for (i in jsonStart until html.length) {
                val c = html[i]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == '"') {
                        inString = false
                    }
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) {
                                endIdx = i + 1
                                break
                            }
                        }
                    }
                }
            }
            if (endIdx <= jsonStart) return null
            return runCatching {
                json.parseToJsonElement(html.substring(jsonStart, endIdx)).jsonObject
            }.getOrNull()
        }
    }

    /**
     * 3-Tier Reliable Subscription Sync Snapshot:
     * 1. InnerTube WEB FEchannels (+ continuations)
     * 2. InnerTube WEB /guide fallback
     * 3. Authenticated GET /feed/channels ytInitialData fallback
     */
    @JvmStatic
    fun fetchAllSubscriptionsSnapshot(context: Context): SubscriptionsSnapshot {
        val allChannels = mutableListOf<SubscriptionEntity>()
        val seenUrls = HashSet<String>()
        var token: String? = null
        var pageCount = 0
        var anyAuthenticated = false
        var hitContinuationError = false
        var firstError: Exception? = null

        try {
            do {
                val page = try {
                    fetchSubscriptionsPage(context, token)
                } catch (e: Exception) {
                    if (pageCount == 0) throw e
                    hitContinuationError = true
                    break
                }
                if (page.authenticated) anyAuthenticated = true
                for (ch in page.channels) {
                    val url = ch.url ?: continue
                    if (seenUrls.add(url)) allChannels.add(ch)
                }
                token = page.continuation
                pageCount++
            } while (!token.isNullOrBlank() && pageCount < 30)
        } catch (e: Exception) {
            firstError = e
        }

        // Tier 2: /youtubei/v1/guide
        if (allChannels.isEmpty()) {
            val guideChannels = runCatching { fetchSubscriptionsFromGuide(context) }.getOrDefault(emptyList())
            for (ch in guideChannels) {
                val url = ch.url ?: continue
                if (seenUrls.add(url)) allChannels.add(ch)
            }
        }

        // Tier 3: Direct authenticated GET /feed/channels HTML ytInitialData
        if (allChannels.isEmpty()) {
            val htmlChannels = runCatching { fetchSubscriptionsFromWebPage(context) }.getOrDefault(emptyList())
            for (ch in htmlChannels) {
                val url = ch.url ?: continue
                if (seenUrls.add(url)) allChannels.add(ch)
            }
        }

        if (allChannels.isEmpty() && firstError != null && !anyAuthenticated) {
            throw firstError
        }

        val isComplete = !hitContinuationError && token.isNullOrBlank() && (anyAuthenticated || allChannels.isNotEmpty())
        return SubscriptionsSnapshot(channels = allChannels, isComplete = isComplete)
    }

    @JvmStatic
    fun fetchAllSubscriptions(context: Context): List<SubscriptionEntity> =
        fetchAllSubscriptionsSnapshot(context).channels

    @JvmStatic
    fun subscribe(context: Context, channelId: String) {
        mutateSubscription(context, "subscription/subscribe", channelId)
    }

    @JvmStatic
    fun unsubscribe(context: Context, channelId: String) {
        mutateSubscription(context, "subscription/unsubscribe", channelId)
    }

    /**
     * Likes, dislikes, or removes rating for a YouTube video using InnerTube
     * (WEB primary with WEB_REMIX fallback).
     */
    @JvmStatic
    fun rateVideo(context: Context, videoId: String, rating: VideoRating) {
        if (!YouTubeAuthManager.isLoggedIn(context)) {
            throw IOException("Sign in to YouTube first")
        }
        val cleanId = videoId.trim()
        if (cleanId.isEmpty()) throw IllegalArgumentException("Empty videoId")

        val cookie = YouTubeAuthManager.getCookie(context)
        val visitorData = resolveVisitorData(context)
        val dataSyncId = YouTubeAuthManager.getDataSyncId(context)
        val authUser = YouTubeAuthManager.getAuthUser(context)

        val extras = mutableMapOf<String, JsonElement>(
            "target" to buildJsonObject {
                put("videoId", cleanId)
            }
        )

        try {
            executeAuthenticatedPost(
                context = context,
                endpoint = rating.endpoint,
                cookie = cookie,
                visitorData = visitorData,
                dataSyncId = dataSyncId,
                authUser = authUser,
                origin = WEB_ORIGIN,
                baseUrl = WEB_BASE_URL,
                clientName = WEB_CLIENT_NAME,
                clientVersion = WEB_CLIENT_VERSION,
                clientNameHeader = WEB_CLIENT_HEADER,
                extraFields = extras
            )
        } catch (webErr: Exception) {
            executeAuthenticatedPost(
                context = context,
                endpoint = rating.endpoint,
                cookie = cookie,
                visitorData = visitorData,
                dataSyncId = dataSyncId,
                authUser = authUser,
                origin = MUSIC_ORIGIN,
                baseUrl = MUSIC_BASE_URL,
                clientName = MUSIC_CLIENT_NAME,
                clientVersion = MUSIC_CLIENT_VERSION,
                clientNameHeader = MUSIC_CLIENT_HEADER,
                extraFields = extras
            )
        }
    }

    /**
     * Fetches the signed-in user's YouTube Liked Videos playlist (browseId = "VLLL")
     * with continuation support and HTML ytInitialData fallback.
     */
    @JvmStatic
    fun fetchLikedVideos(
        context: Context,
        continuation: String? = null
    ): HomeFeedPage {
        if (!YouTubeAuthManager.isLoggedIn(context)) {
            return HomeFeedPage(emptyList(), null)
        }
        val cookie = YouTubeAuthManager.getCookie(context)
        val visitorData = resolveVisitorData(context)
        val dataSyncId = YouTubeAuthManager.getDataSyncId(context)
        val authUser = YouTubeAuthManager.getAuthUser(context)

        val extras = mutableMapOf<String, JsonElement>()
        if (continuation.isNullOrBlank()) {
            extras["browseId"] = JsonPrimitive("VLLL")
        } else {
            extras["continuation"] = JsonPrimitive(continuation)
        }

        val apiPage = runCatching {
            val root = executeAuthenticatedPost(
                context = context,
                endpoint = "browse",
                cookie = cookie,
                visitorData = visitorData,
                dataSyncId = dataSyncId,
                authUser = authUser,
                extraFields = extras
            )
            val items = mutableListOf<StreamInfoItem>()
            collectHomeVideos(root, items, HashSet())
            HomeFeedPage(items = items, continuation = findContinuationToken(root))
        }.getOrNull()

        if (apiPage != null && (apiPage.items.isNotEmpty() || !continuation.isNullOrBlank())) {
            return apiPage
        }

        // Fallback: authenticated GET https://www.youtube.com/playlist?list=LL
        if (continuation.isNullOrBlank()) {
            val htmlPage = runCatching {
                fetchYtInitialDataJson("$WEB_ORIGIN/playlist?list=LL", cookie, authUser)?.let { root ->
                    val items = mutableListOf<StreamInfoItem>()
                    collectHomeVideos(root, items, HashSet())
                    HomeFeedPage(items = items, continuation = findContinuationToken(root))
                }
            }.getOrNull()
            if (htmlPage != null && htmlPage.items.isNotEmpty()) {
                return htmlPage
            }
        }

        return HomeFeedPage(emptyList(), null)
    }

    private fun mutateSubscription(context: Context, endpoint: String, channelId: String) {
        if (!YouTubeAuthManager.isLoggedIn(context)) {
            throw IOException("Sign in to YouTube first")
        }
        val cleanId = extractChannelId(channelId)
            ?: throw IllegalArgumentException("Invalid YouTube channel ID: $channelId")

        val cookie = YouTubeAuthManager.getCookie(context)
        val visitorData = resolveVisitorData(context)
        val dataSyncId = YouTubeAuthManager.getDataSyncId(context)
        val authUser = YouTubeAuthManager.getAuthUser(context)

        val extras = mutableMapOf<String, JsonElement>(
            "channelIds" to buildJsonArray { add(JsonPrimitive(cleanId)) },
            "params" to JsonPrimitive(DEFAULT_SUBSCRIBE_PARAMS)
        )

        try {
            executeAuthenticatedPost(
                context = context,
                endpoint = endpoint,
                cookie = cookie,
                visitorData = visitorData,
                dataSyncId = dataSyncId,
                authUser = authUser,
                origin = WEB_ORIGIN,
                baseUrl = WEB_BASE_URL,
                clientName = WEB_CLIENT_NAME,
                clientVersion = WEB_CLIENT_VERSION,
                clientNameHeader = WEB_CLIENT_HEADER,
                extraFields = extras
            )
        } catch (webErr: Exception) {
            // Fallback to Metroloop's WEB_REMIX endpoint on music.youtube.com
            executeAuthenticatedPost(
                context = context,
                endpoint = endpoint,
                cookie = cookie,
                visitorData = visitorData,
                dataSyncId = dataSyncId,
                authUser = authUser,
                origin = MUSIC_ORIGIN,
                baseUrl = MUSIC_BASE_URL,
                clientName = MUSIC_CLIENT_NAME,
                clientVersion = MUSIC_CLIENT_VERSION,
                clientNameHeader = MUSIC_CLIENT_HEADER,
                extraFields = extras
            )
        }
    }

    @JvmStatic
    fun extractChannelId(idOrUrl: String?): String? {
        if (idOrUrl.isNullOrBlank()) return null
        val trimmed = idOrUrl.trim()
        if (trimmed.startsWith("UC") && !trimmed.contains("/")) {
            return trimmed
        }
        val match = Regex("""/channel/(UC[A-Za-z0-9_-]+)""").find(trimmed)
        if (match != null) return match.groupValues[1]
        val bare = Regex("""\b(UC[A-Za-z0-9_-]{20,})\b""").find(trimmed)
        return bare?.groupValues?.getOrNull(1)
    }

    private fun isResponseLoggedIn(root: JsonObject): Boolean {
        val params = root["responseContext"]?.jsonObject
            ?.get("serviceTrackingParams") as? JsonArray ?: return false
        for (svc in params) {
            val entries = (svc as? JsonObject)?.get("params") as? JsonArray ?: continue
            for (entry in entries) {
                val obj = entry as? JsonObject ?: continue
                if (obj["key"]?.jsonPrimitive?.contentOrNull == "logged_in" &&
                    obj["value"]?.jsonPrimitive?.contentOrNull == "1"
                ) {
                    return true
                }
            }
        }
        return false
    }

    // /////////////////////////////////////////////////////////////////////////
    // Recursive JSON Parsing Helpers (including 2026 lockupViewModel)
    // /////////////////////////////////////////////////////////////////////////

    private fun collectHomeVideos(
        element: JsonElement,
        out: MutableList<StreamInfoItem>,
        seenUrls: MutableSet<String>
    ) {
        when (element) {
            is JsonObject -> {
                (element["videoRenderer"] as? JsonObject)?.let { vr ->
                    parseVideoRenderer(vr)?.let { item ->
                        if (seenUrls.add(item.url)) out.add(item)
                    }
                    return
                }
                (element["lockupViewModel"] as? JsonObject)?.let { lvm ->
                    parseLockupViewModel(lvm)?.let { item ->
                        if (seenUrls.add(item.url)) out.add(item)
                    }
                    return
                }
                (element["gridVideoRenderer"] as? JsonObject)?.let { gvr ->
                    parseVideoRenderer(gvr)?.let { item ->
                        if (seenUrls.add(item.url)) out.add(item)
                    }
                    return
                }
                (element["videoWithContextRenderer"] as? JsonObject)?.let { vwc ->
                    parseVideoRenderer(vwc)?.let { item ->
                        if (seenUrls.add(item.url)) out.add(item)
                    }
                    return
                }
                (element["compactVideoRenderer"] as? JsonObject)?.let { cvr ->
                    parseVideoRenderer(cvr)?.let { item ->
                        if (seenUrls.add(item.url)) out.add(item)
                    }
                    return
                }
                (element["playlistVideoRenderer"] as? JsonObject)?.let { pvr ->
                    parseVideoRenderer(pvr)?.let { item ->
                        if (seenUrls.add(item.url)) out.add(item)
                    }
                    return
                }
                element.values.forEach { collectHomeVideos(it, out, seenUrls) }
            }
            is JsonArray -> element.forEach { collectHomeVideos(it, out, seenUrls) }
            else -> {}
        }
    }

    private fun parseVideoRenderer(vr: JsonObject): StreamInfoItem? {
        val videoId = vr["videoId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return null
        val title = (vr.textFromRuns("title") ?: vr.textFromRuns("headline"))
            ?.takeIf { it.isNotBlank() } ?: return null
        val url = "https://www.youtube.com/watch?v=$videoId"

        val lengthText = vr.textFromRuns("lengthText")
        val durationSec = parseDurationToSeconds(lengthText)
        val isLive = durationSec < 0 && hasLiveBadge(vr)
        val streamType = if (isLive) StreamType.LIVE_STREAM else StreamType.VIDEO_STREAM

        val item = StreamInfoItem(ServiceList.YouTube.serviceId, url, title, streamType)
        item.duration = if (isLive) -1L else durationSec

        val ownerText = vr.textFromRuns("ownerText") ?: vr.textFromRuns("longBylineText")
            ?: vr.textFromRuns("shortBylineText")
        item.uploaderName = ownerText

        val channelBrowseId = vr.findChannelBrowseId()
        if (!channelBrowseId.isNullOrBlank()) {
            item.uploaderUrl = "https://www.youtube.com/channel/$channelBrowseId"
        }

        val thumbUrl = vr.extractThumbnailUrl("thumbnail")
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        item.thumbnails = ImageStrategy.dbUrlToImageList(thumbUrl)

        (vr.findFirstObject("channelThumbnailSupportedRenderers")
            ?.extractThumbnailUrl("thumbnail")
            ?: vr.findFirstObject("channelThumbnail")
                ?.extractThumbnailUrl("thumbnail")
            ?: vr.extractThumbnailUrl("channelThumbnail"))
            ?.let { avatar ->
                item.uploaderAvatars = ImageStrategy.dbUrlToImageList(avatar)
            }

        val viewCountText = vr.textFromRuns("viewCountText") ?: vr.textFromRuns("shortViewCountText")
        item.viewCount = parseCompactNumber(viewCountText)
        item.textualUploadDate = vr.textFromRuns("publishedTimeText")
        return item
    }

    private fun parseLockupViewModel(lvm: JsonObject): StreamInfoItem? {
        val contentType = lvm["contentType"]?.jsonPrimitive?.contentOrNull
        if (contentType != null && !contentType.contains("VIDEO", ignoreCase = true)) {
            return null
        }
        val videoId = lvm["contentId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.length == 11 }
            ?: lvm.findFirstObject("watchEndpoint")?.get("videoId")?.jsonPrimitive?.contentOrNull?.takeIf { it.length == 11 }
            ?: lvm.findFirstString("videoId")?.takeIf { it.length == 11 }
            ?: return null

        val metadata = lvm.findFirstObject("lockupMetadataViewModel")
        val title = metadata?.get("title")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() } ?: return null

        val url = "https://www.youtube.com/watch?v=$videoId"

        val badgeText = lvm.findFirstObject("thumbnailOverlayBadgeViewModel")
            ?.findFirstString("text")
        val durationSec = parseDurationToSeconds(badgeText)
        val isLive = badgeText?.equals("LIVE", ignoreCase = true) == true
        val streamType = if (isLive) StreamType.LIVE_STREAM else StreamType.VIDEO_STREAM

        val item = StreamInfoItem(ServiceList.YouTube.serviceId, url, title, streamType)
        item.duration = if (isLive) -1L else durationSec

        val rows = metadata.findFirstObject("contentMetadataViewModel")
            ?.get("metadataRows") as? JsonArray
        val rowTexts = mutableListOf<String>()
        rows?.forEach { row ->
            val parts = (row as? JsonObject)?.get("metadataParts") as? JsonArray ?: return@forEach
            parts.forEach { part ->
                val text = (part as? JsonObject)?.get("text")?.jsonObject
                    ?.get("content")?.jsonPrimitive?.contentOrNull
                if (!text.isNullOrBlank()) rowTexts.add(text)
            }
        }
        if (rowTexts.isNotEmpty()) {
            item.uploaderName = rowTexts[0]
        }
        rowTexts.drop(1).forEach { txt ->
            if (txt.contains("view", ignoreCase = true) || txt.contains("watching", ignoreCase = true)) {
                item.viewCount = parseCompactNumber(txt)
            } else if (item.textualUploadDate.isNullOrBlank()) {
                item.textualUploadDate = txt
            }
        }

        val browseId = lvm.findChannelBrowseId()
        if (!browseId.isNullOrBlank()) {
            item.uploaderUrl = "https://www.youtube.com/channel/$browseId"
        }

        val thumbUrl = lvm.findFirstObject("thumbnailViewModel")
            ?.extractSourcesUrl()
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        item.thumbnails = ImageStrategy.dbUrlToImageList(thumbUrl)

        metadata.findFirstObject("avatarViewModel")
            ?.extractSourcesUrl()
            ?.let { avatar ->
                item.uploaderAvatars = ImageStrategy.dbUrlToImageList(avatar)
            }

        return item
    }

    private fun collectSubscribedChannels(
        element: JsonElement,
        out: MutableList<SubscriptionEntity>,
        seenUrls: MutableSet<String>
    ) {
        when (element) {
            is JsonObject -> {
                val renderer = (element["channelRenderer"] as? JsonObject)
                    ?: (element["gridChannelRenderer"] as? JsonObject)
                    ?: (element["channelListItemRenderer"] as? JsonObject)
                if (renderer != null) {
                    val channelId = renderer["channelId"]?.jsonPrimitive?.contentOrNull
                        ?: renderer.findChannelBrowseId()
                    val name = renderer.textFromRuns("title")
                    if (!channelId.isNullOrBlank() && channelId.startsWith("UC") && !name.isNullOrBlank()) {
                        val url = "https://www.youtube.com/channel/$channelId"
                        if (seenUrls.add(url)) {
                            val avatar = renderer.extractThumbnailUrl("thumbnail")
                            val subText = renderer.textFromRuns("subscriberCountText")
                                ?: renderer.textFromRuns("videoCountText")
                            val desc = renderer.textFromRuns("descriptionSnippet")
                            out.add(
                                SubscriptionEntity(
                                    serviceId = ServiceList.YouTube.serviceId,
                                    url = url,
                                    name = name,
                                    avatarUrl = avatar,
                                    subscriberCount = parseCompactNumber(subText),
                                    description = desc
                                )
                            )
                        }
                    }
                    return
                }

                val viewModel = (element["listItemViewModel"] as? JsonObject)
                    ?: (element["lockupViewModel"] as? JsonObject)
                if (viewModel != null) {
                    val channelId = viewModel.findChannelBrowseId()
                    val title = viewModel.findFirstObject("title")?.get("content")?.jsonPrimitive?.contentOrNull
                    if (!channelId.isNullOrBlank() && channelId.startsWith("UC") && !title.isNullOrBlank()) {
                        val url = "https://www.youtube.com/channel/$channelId"
                        if (seenUrls.add(url)) {
                            val avatar = viewModel.findFirstObject("avatarViewModel")?.extractSourcesUrl()
                                ?: viewModel.findFirstObject("decoratedAvatarViewModel")?.extractSourcesUrl()
                            val subtitle = viewModel.findFirstObject("subtitle")?.get("content")?.jsonPrimitive?.contentOrNull
                            out.add(
                                SubscriptionEntity(
                                    serviceId = ServiceList.YouTube.serviceId,
                                    url = url,
                                    name = title,
                                    avatarUrl = avatar,
                                    subscriberCount = parseCompactNumber(subtitle),
                                    description = subtitle
                                )
                            )
                        }
                        return
                    }
                }

                element.values.forEach { collectSubscribedChannels(it, out, seenUrls) }
            }
            is JsonArray -> element.forEach { collectSubscribedChannels(it, out, seenUrls) }
            else -> {}
        }
    }

    private fun collectGuideSubscriptions(
        element: JsonElement,
        out: MutableList<SubscriptionEntity>,
        seenUrls: MutableSet<String>
    ) {
        when (element) {
            is JsonObject -> {
                val entry = element["guideEntryRenderer"] as? JsonObject
                if (entry != null) {
                    val channelId = entry.findChannelBrowseId()
                    val title = entry.textFromRuns("formattedTitle")
                    if (!channelId.isNullOrBlank() && channelId.startsWith("UC") && !title.isNullOrBlank()) {
                        val url = "https://www.youtube.com/channel/$channelId"
                        if (seenUrls.add(url)) {
                            val avatar = entry.extractThumbnailUrl("thumbnail")
                            out.add(
                                SubscriptionEntity(
                                    serviceId = ServiceList.YouTube.serviceId,
                                    url = url,
                                    name = title,
                                    avatarUrl = avatar,
                                    subscriberCount = -1L,
                                    description = null
                                )
                            )
                        }
                    }
                    return
                }
                element.values.forEach { collectGuideSubscriptions(it, out, seenUrls) }
            }
            is JsonArray -> element.forEach { collectGuideSubscriptions(it, out, seenUrls) }
            else -> {}
        }
    }

    private fun collectAccounts(
        element: JsonElement,
        out: MutableList<YouTubeAccountCandidate>
    ) {
        when (element) {
            is JsonObject -> {
                val renderer = (element["accountItem"] as? JsonObject)
                    ?: (element["accountItemRenderer"] as? JsonObject)
                if (renderer != null) {
                    val name = renderer.textFromRuns("accountName")
                        ?: renderer.textFromRuns("channelHandle")
                        ?: renderer.textFromRuns("accountByline")
                    if (!name.isNullOrBlank()) {
                        val endpoint = renderer.findFirstObject("selectActiveIdentityEndpoint")
                        val tokens = endpoint?.get("supportedTokens") as? JsonArray
                        var signinUrl: String? = null
                        var dataSyncId: String? = null
                        var pageId: String? = null
                        tokens?.forEach { t ->
                            val obj = t as? JsonObject ?: return@forEach
                            (obj["accountSigninToken"] as? JsonObject)?.get("signinUrl")
                                ?.jsonPrimitive?.contentOrNull?.let { signinUrl = it }
                            (obj["datasyncIdToken"] as? JsonObject)?.get("datasyncIdToken")
                                ?.jsonPrimitive?.contentOrNull?.let { dataSyncId = it }
                            (obj["offlineCacheKeyToken"] as? JsonObject)?.get("clientCacheKey")
                                ?.jsonPrimitive?.contentOrNull?.let { pageId = it }
                        }
                        out.add(
                            YouTubeAccountCandidate(
                                name = name,
                                byline = renderer.textFromRuns("accountByline"),
                                channelHandle = renderer.textFromRuns("channelHandle"),
                                thumbnailUrl = renderer.extractThumbnailUrl("accountPhoto"),
                                isSelected = renderer["isSelected"]?.jsonPrimitive?.contentOrNull?.toBoolean() ?: false,
                                signinUrl = signinUrl,
                                dataSyncId = dataSyncId?.let(YouTubeAuthManager::sanitizeDataSyncId),
                                pageId = pageId
                            )
                        )
                    }
                }
                element.values.forEach { collectAccounts(it, out) }
            }
            is JsonArray -> element.forEach { collectAccounts(it, out) }
            else -> {}
        }
    }

    private fun findContinuationToken(element: JsonElement): String? {
        return when (element) {
            is JsonObject -> {
                (element["continuationCommand"] as? JsonObject)?.get("token")
                    ?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: element.values.firstNotNullOfOrNull { findContinuationToken(it) }
            }
            is JsonArray -> element.firstNotNullOfOrNull { findContinuationToken(it) }
            else -> null
        }
    }

    private fun JsonElement.findFirstObject(key: String): JsonObject? {
        return when (this) {
            is JsonObject -> {
                (this[key] as? JsonObject) ?: values.firstNotNullOfOrNull { it.findFirstObject(key) }
            }
            is JsonArray -> firstNotNullOfOrNull { it.findFirstObject(key) }
            else -> null
        }
    }

    private fun JsonElement.findFirstString(key: String): String? {
        return when (this) {
            is JsonObject -> {
                (this[key] as? JsonPrimitive)?.contentOrNull
                    ?: values.firstNotNullOfOrNull { it.findFirstString(key) }
            }
            is JsonArray -> firstNotNullOfOrNull { it.findFirstString(key) }
            else -> null
        }
    }

    private fun JsonElement.findChannelBrowseId(): String? {
        return when (this) {
            is JsonObject -> {
                val browse = this["browseEndpoint"] as? JsonObject
                val id = browse?.get("browseId")?.jsonPrimitive?.contentOrNull
                if (id != null && id.startsWith("UC")) return id
                values.firstNotNullOfOrNull { it.findChannelBrowseId() }
            }
            is JsonArray -> firstNotNullOfOrNull { it.findChannelBrowseId() }
            else -> null
        }
    }

    private fun JsonObject.textFromRuns(key: String): String? {
        val obj = this[key] as? JsonObject ?: return null
        obj["simpleText"]?.jsonPrimitive?.contentOrNull?.let { if (it.isNotBlank()) return it }
        val runs = obj["runs"] as? JsonArray ?: return null
        val joined = runs.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
            .joinToString("")
        return joined.takeIf { it.isNotBlank() }
    }

    private fun JsonObject.extractThumbnailUrl(key: String): String? {
        val thumbs = (this[key] as? JsonObject)?.get("thumbnails") as? JsonArray ?: return null
        val best = thumbs.lastOrNull() as? JsonObject ?: return null
        val url = best["url"]?.jsonPrimitive?.contentOrNull ?: return null
        return if (url.startsWith("//")) "https:$url" else url
    }

    private fun JsonObject.extractSourcesUrl(): String? {
        val sources = this.findFirstObject("image")?.get("sources") as? JsonArray ?: return null
        val best = sources.lastOrNull() as? JsonObject ?: return null
        val url = best["url"]?.jsonPrimitive?.contentOrNull ?: return null
        return if (url.startsWith("//")) "https:$url" else url
    }

    private fun hasLiveBadge(vr: JsonObject): Boolean {
        val badges = vr["badges"] as? JsonArray ?: return false
        return badges.toString().contains("LIVE", ignoreCase = true)
    }

    private fun parseDurationToSeconds(text: String?): Long {
        if (text.isNullOrBlank()) return -1L
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> -1L
        }
    }

    private fun parseCompactNumber(text: String?): Long {
        if (text.isNullOrBlank()) return -1L
        val clean = text.replace(",", "").trim()
        val match = Regex("""([0-9]+(?:\.[0-9]+)?)\s*([KMB])?""", RegexOption.IGNORE_CASE).find(clean)
            ?: return -1L
        val num = match.groupValues[1].toDoubleOrNull() ?: return -1L
        val mult = when (match.groupValues[2].uppercase()) {
            "K" -> 1_000.0
            "M" -> 1_000_000.0
            "B" -> 1_000_000_000.0
            else -> 1.0
        }
        return (num * mult).toLong()
    }

    // ------------------------------------------------------------------------
    // YouTube Shorts Feed (modeled on LiTube's MediaShortsRepository)
    // ------------------------------------------------------------------------

    data class ShortFeedItem(
        val videoId: String,
        val title: String,
        val author: String = "",
        val channelUrl: String = "",
        val thumbnailUrl: String = "",
        val authorAvatarUrl: String = "",
        val viewCountText: String = "",
        val likeCount: Long = -1L
    )

    data class ShortsFeedPage(
        val items: List<ShortFeedItem>,
        val continuation: String? = null
    )

    fun fetchShortsFeed(
        context: Context,
        continuation: String? = null
    ): ShortsFeedPage {
        val useAuth = YouTubeAuthManager.useLoginForBrowse(context)
        val cookie = if (useAuth) YouTubeAuthManager.getCookie(context) else ""
        val visitorData = resolveVisitorData(context)
        val dataSyncId = if (useAuth) YouTubeAuthManager.getDataSyncId(context) else ""
        val authUser = if (useAuth) YouTubeAuthManager.getAuthUser(context) else "0"

        // 1. Continuation load via reel/reel_watch_sequence or browse
        if (!continuation.isNullOrBlank()) {
            val contResult = runCatching {
                val root = if (useAuth && cookie.isNotBlank()) {
                    executeAuthenticatedPost(
                        context = context,
                        endpoint = "reel/reel_watch_sequence",
                        cookie = cookie,
                        visitorData = visitorData,
                        dataSyncId = dataSyncId,
                        authUser = authUser,
                        extraFields = mutableMapOf("sequenceParams" to JsonPrimitive(continuation))
                    )
                } else {
                    executePostRaw(
                        endpoint = "reel/reel_watch_sequence",
                        bodyJson = buildJsonObject {
                            put("context", buildContextJson(context, visitorData, null, false))
                            put("sequenceParams", continuation)
                        },
                        cookie = "",
                        visitorData = visitorData,
                        authUser = "0",
                        includeAuth = false
                    )
                }
                val collected = mutableListOf<ShortFeedItem>()
                collectShortItems(root, collected, HashSet())
                val next = root.findFirstString("continuation")
                    ?: findContinuationToken(root)
                ShortsFeedPage(collected, next)
            }.getOrNull()
            if (contResult != null && contResult.items.isNotEmpty()) {
                return contResult
            }
        }

        // 2. Primary: reel/reel_watch_sequence (seedless YouTube Shorts feed)
        val reelResult = runCatching {
            val root = if (useAuth && cookie.isNotBlank()) {
                executeAuthenticatedPost(
                    context = context,
                    endpoint = "reel/reel_watch_sequence",
                    cookie = cookie,
                    visitorData = visitorData,
                    dataSyncId = dataSyncId,
                    authUser = authUser,
                    extraFields = mutableMapOf(
                        "inputType" to JsonPrimitive("REEL_WATCH_INPUT_TYPE_SEEDLESS")
                    )
                )
            } else {
                executePostRaw(
                    endpoint = "reel/reel_watch_sequence",
                    bodyJson = buildJsonObject {
                        put("context", buildContextJson(context, visitorData, null, false))
                        put("inputType", "REEL_WATCH_INPUT_TYPE_SEEDLESS")
                    },
                    cookie = "",
                    visitorData = visitorData,
                    authUser = "0",
                    includeAuth = false
                )
            }
            val collected = mutableListOf<ShortFeedItem>()
            collectShortItems(root, collected, HashSet())
            val next = root.findFirstString("continuation") ?: findContinuationToken(root)
            ShortsFeedPage(collected, next)
        }.getOrNull()

        if (reelResult != null && reelResult.items.isNotEmpty()) {
            return reelResult
        }

        // 3. Secondary: browse FEshorts / Home reelShelfRenderer
        val browseResult = runCatching {
            val root = if (useAuth && cookie.isNotBlank()) {
                executeAuthenticatedPost(
                    context = context,
                    endpoint = "browse",
                    cookie = cookie,
                    visitorData = visitorData,
                    dataSyncId = dataSyncId,
                    authUser = authUser,
                    extraFields = mutableMapOf("browseId" to JsonPrimitive("FEwhat_to_watch"))
                )
            } else {
                executePostRaw(
                    endpoint = "browse",
                    bodyJson = buildJsonObject {
                        put("context", buildContextJson(context, visitorData, null, false))
                        put("browseId", "FEwhat_to_watch")
                    },
                    cookie = "",
                    visitorData = visitorData,
                    authUser = "0",
                    includeAuth = false
                )
            }
            val collected = mutableListOf<ShortFeedItem>()
            collectShortItems(root, collected, HashSet())
            ShortsFeedPage(collected, findContinuationToken(root))
        }.getOrNull()

        if (browseResult != null && browseResult.items.isNotEmpty()) {
            return browseResult
        }

        // 4. Resilient fallback: YouTube search for popular Shorts via NewPipeExtractor
        val fallbackItems = mutableListOf<ShortFeedItem>()
        runCatching {
            val queries = listOf("#shorts", "trending shorts", "funny shorts")
            val query = queries[(System.currentTimeMillis() / 60000L % queries.size).toInt()]
            val ytService = org.schabi.newpipe.extractor.ServiceList.YouTube
            val extractor = ytService.getSearchExtractor(query)
            extractor.fetchPage()
            val seen = HashSet<String>()
            for (item in extractor.initialPage.items) {
                if (item is StreamInfoItem && item.duration in 1..65) {
                    val vid = com.rpooi3.tetherpipe.likes.LikedVideosManager.extractVideoId(item.url)
                        ?: continue
                    if (seen.add(vid)) {
                        fallbackItems.add(
                            ShortFeedItem(
                                videoId = vid,
                                title = item.name.orEmpty(),
                                author = item.uploaderName.orEmpty(),
                                channelUrl = item.uploaderUrl.orEmpty(),
                                thumbnailUrl = item.thumbnails.firstOrNull()?.url
                                    ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                                authorAvatarUrl = item.uploaderAvatars.firstOrNull()?.url.orEmpty()
                            )
                        )
                    }
                }
            }
        }
        return ShortsFeedPage(fallbackItems, null)
    }

    private fun collectShortItems(
        element: JsonElement?,
        out: MutableList<ShortFeedItem>,
        seen: MutableSet<String>
    ) {
        when (element) {
            is JsonObject -> {
                val reelEndpoint = element["reelWatchEndpoint"] as? JsonObject
                if (reelEndpoint != null) {
                    val vid = reelEndpoint["videoId"]?.jsonPrimitive?.contentOrNull
                    if (!vid.isNullOrBlank() && vid.length == 11 && seen.add(vid)) {
                        val thumb = reelEndpoint.extractThumbnailUrl("thumbnail")
                            ?: element.extractThumbnailUrl("thumbnail")
                            ?: "https://i.ytimg.com/vi/$vid/hq720.jpg"
                        val title = element.textFromRuns("headline")
                            ?: element.textFromRuns("title")
                            ?: (element["overlayMetadata"] as? JsonObject)
                                ?.let { (it["primaryText"] as? JsonObject)?.get("content")?.jsonPrimitive?.contentOrNull }
                            ?: ""
                        val author = element.textFromRuns("shortBylineText")
                            ?: element.textFromRuns("longBylineText")
                            ?: ""
                        out.add(
                            ShortFeedItem(
                                videoId = vid,
                                title = title,
                                author = author,
                                thumbnailUrl = thumb
                            )
                        )
                    }
                }
                val shortsLockup = element["shortsLockupViewModel"] as? JsonObject
                if (shortsLockup != null) {
                    val vid = shortsLockup.findFirstObject("reelWatchEndpoint")
                        ?.get("videoId")?.jsonPrimitive?.contentOrNull
                    if (!vid.isNullOrBlank() && vid.length == 11 && seen.add(vid)) {
                        val overlay = shortsLockup["overlayMetadata"] as? JsonObject
                        val title = (overlay?.get("primaryText") as? JsonObject)
                            ?.get("content")?.jsonPrimitive?.contentOrNull
                            ?: shortsLockup["accessibilityText"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val views = (overlay?.get("secondaryText") as? JsonObject)
                            ?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
                        val thumb = shortsLockup.extractSourcesUrl()
                            ?: "https://i.ytimg.com/vi/$vid/hq720.jpg"
                        out.add(
                            ShortFeedItem(
                                videoId = vid,
                                title = title,
                                thumbnailUrl = thumb,
                                viewCountText = views
                            )
                        )
                    }
                }
                for (value in element.values) {
                    collectShortItems(value, out, seen)
                }
            }
            is JsonArray -> {
                for (child in element) {
                    collectShortItems(child, out, seen)
                }
            }
            else -> Unit
        }
    }
}
