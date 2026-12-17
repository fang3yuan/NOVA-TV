package com.novatv.app.data.model

import kotlinx.serialization.Serializable

@Serializable
data class XtreamCredentials(
    val serverUrl: String,
    val username: String,
    val password: String,
    val isEnabled: Boolean = true
)

data class XtreamAccountInfo(
    val serverUrl: String,
    val username: String,
    val status: String,
    val expirationEpochSec: Long?,
    val activeConnections: Int,
    val maxConnections: Int,
    val isTrial: Boolean,
    val allowedOutputFormats: List<String> = emptyList()
)

data class XtreamCategory(
    val categoryId: String,
    val categoryName: String
)

data class XtreamLiveChannel(
    val streamId: Int,
    val name: String,
    val categoryId: String,
    val categoryName: String,
    val logoUrl: String?,
    val epgChannelId: String,
    val streamUrl: String
)

data class XtreamVodItem(
    val streamId: Int,
    val name: String,
    val categoryId: String,
    val categoryName: String,
    val posterUrl: String?,
    val rating: Double,
    val containerExtension: String,
    val streamUrl: String
)

data class XtreamSeriesItem(
    val seriesId: Int,
    val name: String,
    val categoryId: String,
    val categoryName: String,
    val coverUrl: String?,
    val plot: String,
    val releaseDate: String,
    val rating: Double
)

data class XtreamEpisodeItem(
    val id: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val containerExtension: String,
    val streamUrl: String,
    val durationLabel: String
)

data class XtreamEpgEntry(
    val id: String,
    val title: String,
    val description: String,
    val startEpochSec: Long,
    val stopEpochSec: Long
)

data class XtreamState(
    val isConfigured: Boolean = false,
    val isEnabled: Boolean = false,
    val serverUrl: String = "",
    val username: String = "",
    val accountInfo: XtreamAccountInfo? = null,
    val isConnecting: Boolean = false,
    val lastSyncedEpochMs: Long = 0L,
    val syncedLiveCount: Int = 0,
    val lastError: String? = null
)
