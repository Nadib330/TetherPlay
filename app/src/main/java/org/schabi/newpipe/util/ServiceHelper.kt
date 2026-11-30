/*
 * SPDX-FileCopyrightText: 2018-2026 NewPipe / TetherPipe contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.util

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import java.util.concurrent.TimeUnit
import org.schabi.newpipe.R
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService

object ServiceHelper {
    private val YOUTUBE_SERVICE: StreamingService = ServiceList.YouTube

    @JvmStatic
    @DrawableRes
    fun getIcon(serviceId: Int): Int {
        return R.drawable.ic_smart_display
    }

    @JvmStatic
    fun getTranslatedFilterString(filter: String, context: Context): String {
        return when (filter) {
            "all" -> context.getString(R.string.all)
            "videos", "music_videos" -> context.getString(R.string.videos_string)
            "channels" -> context.getString(R.string.channels)
            "playlists", "music_playlists" -> context.getString(R.string.playlists)
            "music_songs" -> context.getString(R.string.songs)
            "music_albums" -> context.getString(R.string.albums)
            "music_artists" -> context.getString(R.string.artists)
            else -> filter
        }
    }

    @JvmStatic
    @StringRes
    fun getImportInstructions(serviceId: Int): Int {
        return -1
    }

    @JvmStatic
    @StringRes
    fun getImportInstructionsHint(serviceId: Int): Int {
        return -1
    }

    @JvmStatic
    fun getSelectedServiceId(context: Context): Int {
        return YOUTUBE_SERVICE.serviceId
    }

    @JvmStatic
    fun getSelectedService(context: Context): StreamingService {
        return YOUTUBE_SERVICE
    }

    @JvmStatic
    fun getNameOfServiceById(serviceId: Int): String {
        return YOUTUBE_SERVICE.serviceInfo.name
    }

    @JvmStatic
    fun getServiceById(serviceId: Int): StreamingService {
        return YOUTUBE_SERVICE
    }

    @JvmStatic
    fun setSelectedServiceId(context: Context, serviceId: Int) {
        val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
        sharedPreferences.edit {
            putString(context.getString(R.string.current_service_key), YOUTUBE_SERVICE.serviceInfo.name)
        }
    }

    @JvmStatic
    fun getCacheExpirationMillis(serviceId: Int): Long {
        return TimeUnit.MILLISECONDS.convert(1, TimeUnit.HOURS)
    }

    fun initService(context: Context, serviceId: Int) {
        // TetherPipe is YouTube-only; no external service instances required.
    }

    @JvmStatic
    fun initServices(context: Context) {
        setSelectedServiceId(context, YOUTUBE_SERVICE.serviceId)
    }
}
