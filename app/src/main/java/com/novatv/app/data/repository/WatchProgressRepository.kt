package com.novatv.app.data.repository

import com.novatv.app.data.local.NovaDao
import com.novatv.app.data.local.WatchProgressEntity
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.WatchProgressItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface WatchProgressRepository {
    fun observeContinueWatching(): Flow<List<WatchProgressItem>>
    suspend fun getProgress(mediaKey: String): WatchProgressItem?
    suspend fun saveProgress(
        mediaKey: String,
        tmdbId: Int,
        mediaType: MediaType,
        seasonNumber: Int?,
        episodeNumber: Int?,
        title: String,
        subtitleLabel: String,
        posterUrl: String?,
        backdropUrl: String?,
        streamUrl: String,
        positionMs: Long,
        durationMs: Long
    )
    suspend fun clearProgress(mediaKey: String)
}

class RoomWatchProgressRepository(
    private val dao: NovaDao,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : WatchProgressRepository {

    override fun observeContinueWatching(): Flow<List<WatchProgressItem>> =
        dao.observeContinueWatching().map { list ->
            list.map { entity ->
                WatchProgressItem(
                    mediaKey = entity.mediaKey,
                    tmdbId = entity.tmdbId,
                    mediaType = MediaType.fromRoute(entity.mediaType),
                    seasonNumber = entity.seasonNumber,
                    episodeNumber = entity.episodeNumber,
                    title = entity.title,
                    subtitleLabel = entity.subtitleLabel,
                    posterUrl = entity.posterUrl,
                    backdropUrl = entity.backdropUrl,
                    streamUrl = entity.streamUrl,
                    positionMs = entity.positionMs,
                    durationMs = entity.durationMs,
                    updatedAtEpochMs = entity.updatedAtEpochMs
                )
            }
        }

    override suspend fun getProgress(mediaKey: String): WatchProgressItem? {
        val entity = dao.getWatchProgress(mediaKey) ?: return null
        return WatchProgressItem(
            mediaKey = entity.mediaKey,
            tmdbId = entity.tmdbId,
            mediaType = MediaType.fromRoute(entity.mediaType),
            seasonNumber = entity.seasonNumber,
            episodeNumber = entity.episodeNumber,
            title = entity.title,
            subtitleLabel = entity.subtitleLabel,
            posterUrl = entity.posterUrl,
            backdropUrl = entity.backdropUrl,
            streamUrl = entity.streamUrl,
            positionMs = entity.positionMs,
            durationMs = entity.durationMs,
            updatedAtEpochMs = entity.updatedAtEpochMs
        )
    }

    override suspend fun saveProgress(
        mediaKey: String,
        tmdbId: Int,
        mediaType: MediaType,
        seasonNumber: Int?,
        episodeNumber: Int?,
        title: String,
        subtitleLabel: String,
        posterUrl: String?,
        backdropUrl: String?,
        streamUrl: String,
        positionMs: Long,
        durationMs: Long
    ) {
        if (positionMs < MIN_SAVE_THRESHOLD_MS) return

        // If user watched >= 95% of known duration, clear Continue Watching entry.
        if (durationMs > 0L && positionMs.toFloat() / durationMs.toFloat() >= COMPLETION_RATIO) {
            dao.deleteWatchProgress(mediaKey)
            return
        }

        dao.upsertWatchProgress(
            WatchProgressEntity(
                mediaKey = mediaKey,
                tmdbId = tmdbId,
                mediaType = mediaType.routeValue,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                title = title,
                subtitleLabel = subtitleLabel,
                posterUrl = posterUrl,
                backdropUrl = backdropUrl,
                streamUrl = streamUrl,
                positionMs = positionMs,
                durationMs = durationMs,
                updatedAtEpochMs = clockMs()
            )
        )
    }

    override suspend fun clearProgress(mediaKey: String) {
        dao.deleteWatchProgress(mediaKey)
    }

    private companion object {
        const val MIN_SAVE_THRESHOLD_MS = 2_000L
        const val COMPLETION_RATIO = 0.95f
    }
}
