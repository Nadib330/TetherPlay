/*
 * SPDX-FileCopyrightText: 2026 TetherPipe contributors
 * Borrowed from Metroloop (https://github.com/Nadib330/Metroloop) & Metrolist (GPL-3.0)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.rpooi3.tetherpipe.auth

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import androidx.preference.PreferenceManager
import org.schabi.newpipe.DownloaderImpl
import org.schabi.newpipe.R
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArraySet

data class YouTubeAccountInfo(
    val name: String,
    val email: String? = null,
    val channelHandle: String? = null,
    val thumbnailUrl: String? = null
)

data class YouTubeAccountCandidate(
    val name: String,
    val byline: String? = null,
    val channelHandle: String? = null,
    val thumbnailUrl: String? = null,
    val isSelected: Boolean = false,
    val signinUrl: String? = null,
    val dataSyncId: String? = null,
    val pageId: String? = null
)

data class ParsedMetroloopToken(
    val cookie: String,
    val visitorData: String?,
    val dataSyncId: String?,
    val authUser: String?,
    val accountName: String? = null,
    val accountEmail: String? = null,
    val accountChannelHandle: String? = null
)

object YouTubeAuthManager {
    private const val PREFS_NAME = "tetherpipe_youtube_auth"
    private const val KEY_COOKIE = "innertube_cookie"
    private const val KEY_VISITOR_DATA = "visitor_data"
    private const val KEY_DATASYNC_ID = "datasync_id"
    private const val KEY_AUTH_USER = "auth_user"
    private const val KEY_ACCOUNT_NAME = "account_name"
    private const val KEY_ACCOUNT_EMAIL = "account_email"
    private const val KEY_ACCOUNT_HANDLE = "account_handle"
    private const val KEY_ACCOUNT_AVATAR = "account_avatar"
    private const val KEY_LAST_SYNC_MS = "last_full_sync_ms"
    private const val KEY_PREV_REMOTE_SUB_IDS = "prev_remote_sub_ids"

    const val YOUTUBE_AUTH_COOKIE_KEY = "tetherpipe_youtube_auth_cookie"

    const val DEFAULT_VISITOR_DATA =
        "Cgt2b2FvZ29GQTVucyivqavYBjIKCgJVUxIEGgAgCg%3D%3D"

    const val DEFAULT_TOKEN_TEMPLATE =
        "***INNERTUBE COOKIE*** =\n" +
            "***VISITOR DATA*** =\n" +
            "***DATASYNC ID*** =\n" +
            "***ACCOUNT NAME*** =\n" +
            "***ACCOUNT EMAIL*** =\n" +
            "***ACCOUNT CHANNEL HANDLE*** ="

    private val SUPPORTED_AUTH_COOKIES = listOf(
        "SAPISID",
        "__Secure-3PAPISID",
        "__Secure-1PAPISID"
    )

    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @JvmStatic
    fun addAuthListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    @JvmStatic
    fun removeAuthListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        listeners.forEach { runCatching { it() } }
    }

    @JvmStatic
    fun parseCookieString(cookie: String): Map<String, String> {
        if (cookie.isBlank()) return emptyMap()
        return cookie.split(";")
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
            }
            .toMap()
    }

    @JvmStatic
    fun sanitizeCookieString(cookie: String): String =
        cookie.replace("\r", "").replace("\n", "").trim()

    @JvmStatic
    fun sanitizeDataSyncId(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null" || raw == "undefined") return ""
        val trimmed = raw.trim()
        return trimmed.substringBefore("||").trim()
    }

    @JvmStatic
    fun sanitizeAuthUser(raw: String?): String =
        raw.orEmpty().filter { it.isDigit() }.ifBlank { "0" }

    @JvmStatic
    fun hasSupportedYouTubeAuthCookie(cookie: String): Boolean {
        val parsed = parseCookieString(cookie)
        return SUPPORTED_AUTH_COOKIES.any { !parsed[it].isNullOrEmpty() }
    }

    @JvmStatic
    fun isLoggedIn(context: Context): Boolean =
        hasSupportedYouTubeAuthCookie(getCookie(context))

    @JvmStatic
    fun getCookie(context: Context): String = prefs(context).getString(KEY_COOKIE, "").orEmpty()

    @JvmStatic
    fun getVisitorData(context: Context): String = prefs(context).getString(KEY_VISITOR_DATA, "").orEmpty()

    @JvmStatic
    fun getDataSyncId(context: Context): String = prefs(context).getString(KEY_DATASYNC_ID, "").orEmpty()

    @JvmStatic
    fun getAuthUser(context: Context): String =
        prefs(context).getString(KEY_AUTH_USER, "0").orEmpty().ifBlank { "0" }

    @JvmStatic
    fun getAccountName(context: Context): String = prefs(context).getString(KEY_ACCOUNT_NAME, "").orEmpty()

    @JvmStatic
    fun getAccountEmail(context: Context): String = prefs(context).getString(KEY_ACCOUNT_EMAIL, "").orEmpty()

    @JvmStatic
    fun getAccountHandle(context: Context): String = prefs(context).getString(KEY_ACCOUNT_HANDLE, "").orEmpty()

    @JvmStatic
    fun getAccountAvatar(context: Context): String = prefs(context).getString(KEY_ACCOUNT_AVATAR, "").orEmpty()

    @JvmStatic
    fun getLastFullSyncMs(context: Context): Long = prefs(context).getLong(KEY_LAST_SYNC_MS, 0L)

    @JvmStatic
    fun setLastFullSyncMs(context: Context, timestampMs: Long) {
        prefs(context).edit().putLong(KEY_LAST_SYNC_MS, timestampMs).apply()
    }

    @JvmStatic
    fun getPreviousRemoteSubscriptionIds(context: Context): Set<String>? {
        val stored = prefs(context).getStringSet(KEY_PREV_REMOTE_SUB_IDS, null) ?: return null
        return HashSet(stored)
    }

    @JvmStatic
    fun savePreviousRemoteSubscriptionIds(context: Context, ids: Set<String>) {
        prefs(context).edit().putStringSet(KEY_PREV_REMOTE_SUB_IDS, HashSet(ids)).apply()
    }

    @JvmStatic
    fun formatExportedToken(context: Context): String {
        val cookie = getCookie(context)
        val visitorData = getVisitorData(context)
        val dataSyncId = getDataSyncId(context)
        val accountName = getAccountName(context)
        val accountEmail = getAccountEmail(context)
        val accountHandle = getAccountHandle(context)
        return "***INNERTUBE COOKIE*** =$cookie\n" +
            "***VISITOR DATA*** =$visitorData\n" +
            "***DATASYNC ID*** =$dataSyncId\n" +
            "***ACCOUNT NAME*** =$accountName\n" +
            "***ACCOUNT EMAIL*** =$accountEmail\n" +
            "***ACCOUNT CHANNEL HANDLE*** =$accountHandle"
    }

    @JvmStatic
    fun useLoginForBrowse(context: Context): Boolean {
        if (!isLoggedIn(context)) return false
        val defaultPrefs = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        return defaultPrefs.getBoolean(
            context.getString(R.string.youtube_use_login_browse_key),
            true
        )
    }

    @JvmStatic
    fun setUseLoginForBrowse(context: Context, enabled: Boolean) {
        val defaultPrefs = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        defaultPrefs.edit()
            .putBoolean(context.getString(R.string.youtube_use_login_browse_key), enabled)
            .apply()
        syncToDownloader(context)
        notifyListeners()
    }

    @JvmStatic
    fun isSubscriptionSyncEnabled(context: Context): Boolean {
        if (!isLoggedIn(context)) return false
        val defaultPrefs = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        return defaultPrefs.getBoolean(
            context.getString(R.string.youtube_sync_subscriptions_key),
            true
        )
    }

    @JvmStatic
    fun setSubscriptionSyncEnabled(context: Context, enabled: Boolean) {
        val defaultPrefs = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        defaultPrefs.edit()
            .putBoolean(context.getString(R.string.youtube_sync_subscriptions_key), enabled)
            .apply()
    }

    @JvmStatic
    fun saveCredentials(
        context: Context,
        cookie: String,
        visitorData: String,
        dataSyncId: String,
        authUser: String,
        accountInfo: YouTubeAccountInfo
    ) {
        val cleanCookie = sanitizeCookieString(cookie)
        val cleanSyncId = sanitizeDataSyncId(dataSyncId)
        val cleanAuthUser = sanitizeAuthUser(authUser)
        prefs(context).edit()
            .putString(KEY_COOKIE, cleanCookie)
            .putString(KEY_VISITOR_DATA, visitorData.trim())
            .putString(KEY_DATASYNC_ID, cleanSyncId)
            .putString(KEY_AUTH_USER, cleanAuthUser)
            .putString(KEY_ACCOUNT_NAME, accountInfo.name)
            .putString(KEY_ACCOUNT_EMAIL, accountInfo.email.orEmpty())
            .putString(KEY_ACCOUNT_HANDLE, accountInfo.channelHandle.orEmpty())
            .putString(KEY_ACCOUNT_AVATAR, accountInfo.thumbnailUrl.orEmpty())
            .putLong(KEY_LAST_SYNC_MS, 0L)
            .remove(KEY_PREV_REMOTE_SUB_IDS)
            .commit()
        syncToDownloader(context)
        notifyListeners()
    }

    @JvmStatic
    fun saveVisitorData(context: Context, visitorData: String) {
        if (visitorData.isBlank()) return
        prefs(context).edit().putString(KEY_VISITOR_DATA, visitorData.trim()).apply()
    }

    @JvmStatic
    fun signOut(context: Context) {
        prefs(context).edit().clear().commit()
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }
        DownloaderImpl.getInstance()?.removeCookie(YOUTUBE_AUTH_COOKIE_KEY)
        notifyListeners()
    }

    @JvmStatic
    fun syncToDownloader(context: Context) {
        val downloader = DownloaderImpl.getInstance() ?: return
        val cookie = getCookie(context)
        if (cookie.isNotBlank() && useLoginForBrowse(context)) {
            downloader.setCookie(YOUTUBE_AUTH_COOKIE_KEY, cookie)
        } else {
            downloader.removeCookie(YOUTUBE_AUTH_COOKIE_KEY)
        }
    }

    /**
     * Generates a clean single SAPISIDHASH Authorization header matching the exact Origin
     * (matching Metroloop / InnerTubeX).
     */
    @JvmStatic
    fun buildAuthorizationHeader(
        cookie: String,
        origin: String = "https://www.youtube.com"
    ): String? {
        val map = parseCookieString(cookie)
        val sapisid = map["SAPISID"]?.takeIf { it.isNotEmpty() }
            ?: map["__Secure-3PAPISID"]?.takeIf { it.isNotEmpty() }
            ?: map["__Secure-1PAPISID"]?.takeIf { it.isNotEmpty() }
            ?: return null

        val timestamp = System.currentTimeMillis() / 1000L
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("$timestamp $sapisid $origin".toByteArray(Charsets.UTF_8))
        val hash = digest.joinToString("") { "%02x".format(it) }
        return "SAPISIDHASH ${timestamp}_$hash"
    }

    @JvmStatic
    fun parseMetrolistTokenInput(rawInput: String): ParsedMetroloopToken {
        val trimmed = rawInput.trim()
        val hasTemplateKeys = trimmed.contains("***INNERTUBE COOKIE***", ignoreCase = true)

        if (!hasTemplateKeys) {
            return ParsedMetroloopToken(
                cookie = sanitizeCookieString(trimmed),
                visitorData = null,
                dataSyncId = null,
                authUser = "0"
            )
        }

        var cookie = ""
        var visitorData: String? = null
        var dataSyncId: String? = null
        var authUser: String? = null
        var accountName: String? = null
        var accountEmail: String? = null
        var accountHandle: String? = null

        trimmed.lines().forEach { line ->
            val l = line.trim()
            when {
                l.startsWith("***INNERTUBE COOKIE***", ignoreCase = true) ->
                    cookie = l.substringAfter("=", "").trim()
                l.startsWith("***VISITOR DATA***", ignoreCase = true) ->
                    visitorData = l.substringAfter("=", "").trim().takeIf { it.isNotBlank() && it != "null" }
                l.startsWith("***DATASYNC ID***", ignoreCase = true) ->
                    dataSyncId = sanitizeDataSyncId(l.substringAfter("=", "")).takeIf { it.isNotBlank() }
                l.startsWith("***AUTH USER***", ignoreCase = true) ->
                    authUser = sanitizeAuthUser(l.substringAfter("=", ""))
                l.startsWith("***ACCOUNT NAME***", ignoreCase = true) ->
                    accountName = l.substringAfter("=", "").trim().takeIf { it.isNotBlank() && it != "null" }
                l.startsWith("***ACCOUNT EMAIL***", ignoreCase = true) ->
                    accountEmail = l.substringAfter("=", "").trim().takeIf { it.isNotBlank() && it != "null" }
                l.startsWith("***ACCOUNT CHANNEL HANDLE***", ignoreCase = true) ->
                    accountHandle = l.substringAfter("=", "").trim().takeIf { it.isNotBlank() && it != "null" }
            }
        }

        return ParsedMetroloopToken(
            cookie = sanitizeCookieString(cookie),
            visitorData = visitorData,
            dataSyncId = dataSyncId,
            authUser = authUser ?: "0",
            accountName = accountName,
            accountEmail = accountEmail,
            accountChannelHandle = accountHandle
        )
    }

    @JvmStatic
    fun extractOnBehalfOfUser(dataSyncId: String): String? {
        val clean = sanitizeDataSyncId(dataSyncId)
        return clean.takeIf { it.isNotEmpty() }
    }
}
