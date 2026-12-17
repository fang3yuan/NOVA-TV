package com.novatv.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val mediaKey: String,
    val tmdbId: Int,
    val mediaType: String,
    val title: String,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val releaseDate: String,
    val releaseYear: String,
    val voteAverage: Double,
    val addedAtEpochMs: Long
)

@Entity(tableName = "recently_viewed")
data class RecentlyViewedEntity(
    @PrimaryKey val mediaKey: String,
    val tmdbId: Int,
    val mediaType: String,
    val title: String,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val releaseDate: String,
    val releaseYear: String,
    val voteAverage: Double,
    val viewedAtEpochMs: Long
)

@Entity(tableName = "cached_catalog")
data class CachedCatalogEntity(
    @PrimaryKey val cacheKey: String,
    val payloadJson: String,
    val cachedAtEpochMs: Long
)

@Entity(tableName = "watch_progress")
data class WatchProgressEntity(
    @PrimaryKey val mediaKey: String,
    val tmdbId: Int,
    val mediaType: String,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val title: String,
    val subtitleLabel: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val streamUrl: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtEpochMs: Long
)

@Entity(tableName = "iptv_playlists")
data class IptvPlaylistEntity(
    @PrimaryKey val sourceId: String,
    val name: String,
    val url: String,
    val isEnabled: Boolean,
    val isBuiltInCatalog: Boolean,
    val categoryHint: String?,
    val epgUrl: String?,
    val channelCount: Int,
    val lastRefreshedEpochMs: Long,
    val lastError: String?
)

@Entity(
    tableName = "iptv_channels",
    indices = [
        Index(value = ["sourceId"]),
        Index(value = ["category"]),
        Index(value = ["isFavorite"]),
        Index(value = ["lastWatchedAtEpochMs"]),
        Index(value = ["streamFingerprint"])
    ]
)
data class IptvChannelEntity(
    @PrimaryKey val channelKey: String,
    val sourceId: String,
    val sourceName: String,
    val tvgId: String,
    val name: String,
    val logoUrl: String?,
    val streamUrl: String,
    val streamFingerprint: String,
    val category: String,
    val rawGroupTitle: String,
    val language: String,
    val country: String,
    val userAgent: String?,
    val isFavorite: Boolean,
    val lastWatchedAtEpochMs: Long,
    val epgNowTitle: String?,
    val epgNowWindow: String?,
    val sortOrder: Int
)

@Entity(tableName = "stremio_addons")
data class StremioAddonEntity(
    @PrimaryKey val addonUrl: String,
    val manifestId: String,
    val name: String,
    val version: String,
    val description: String,
    val logoUrl: String?,
    val isEnabled: Boolean,
    val descriptorJson: String,
    val lastCheckedEpochMs: Long,
    val lastError: String?
)

