package com.novatv.app.data.repository

import com.novatv.app.data.local.FavoriteEntity
import com.novatv.app.data.local.RecentlyViewedEntity
import com.novatv.app.data.model.CastMember
import com.novatv.app.data.model.EpisodeItem
import com.novatv.app.data.model.Genre
import com.novatv.app.data.model.MediaDetails
import com.novatv.app.data.model.MediaItem
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.SeasonSummary
import com.novatv.app.network.tmdb.TmdbEpisodeDto
import com.novatv.app.network.tmdb.TmdbGenreDto
import com.novatv.app.network.tmdb.TmdbMediaSummaryDto
import com.novatv.app.network.tmdb.TmdbMovieDetailDto
import com.novatv.app.network.tmdb.TmdbTvDetailDto
import com.novatv.app.network.tmdb.TmdbImageUrl

object TmdbMapper {

    fun mapSummary(dto: TmdbMediaSummaryDto, fallbackType: MediaType? = null): MediaItem? {
        val resolvedType = when (dto.mediaType) {
            "movie" -> MediaType.MOVIE
            "tv" -> MediaType.SERIES
            null -> fallbackType ?: return null
            else -> return null // Skip "person" results in /search/multi
        }

        val resolvedTitle = when (resolvedType) {
            MediaType.MOVIE -> dto.title ?: dto.name
            MediaType.SERIES -> dto.name ?: dto.title
        }?.takeIf { it.isNotBlank() } ?: return null

        val rawDate = when (resolvedType) {
            MediaType.MOVIE -> dto.releaseDate ?: dto.firstAirDate ?: ""
            MediaType.SERIES -> dto.firstAirDate ?: dto.releaseDate ?: ""
        }

        return MediaItem(
            id = dto.id,
            mediaType = resolvedType,
            title = resolvedTitle,
            overview = dto.overview.orEmpty(),
            posterUrl = TmdbImageUrl.poster(dto.posterPath),
            backdropUrl = TmdbImageUrl.backdrop(dto.backdropPath),
            releaseDate = rawDate,
            releaseYear = extractYear(rawDate),
            voteAverage = dto.voteAverage,
            genreIds = dto.genreIds
        )
    }

    fun mapGenre(dto: TmdbGenreDto): Genre = Genre(id = dto.id, name = dto.name)

    fun mapMovieDetails(dto: TmdbMovieDetailDto): MediaDetails {
        val rawDate = dto.releaseDate.orEmpty()
        val runtimeLabel = dto.runtime?.takeIf { it > 0 }?.let { mins ->
            val hours = mins / 60
            val remainder = mins % 60
            if (hours > 0) "${hours}h ${remainder}m" else "${remainder}m"
        } ?: ""

        return MediaDetails(
            id = dto.id,
            mediaType = MediaType.MOVIE,
            title = dto.title,
            tagline = dto.tagline.orEmpty(),
            overview = dto.overview.orEmpty(),
            posterUrl = TmdbImageUrl.poster(dto.posterPath, size = "w500"),
            backdropUrl = TmdbImageUrl.backdrop(dto.backdropPath, size = "w1280"),
            releaseDate = rawDate,
            releaseYear = extractYear(rawDate),
            runtimeLabel = runtimeLabel,
            voteAverage = dto.voteAverage,
            genres = dto.genres.map(::mapGenre),
            cast = dto.credits?.cast
                ?.sortedBy { it.order }
                ?.take(16)
                ?.map { member ->
                    CastMember(
                        id = member.id,
                        name = member.name,
                        character = member.character.orEmpty(),
                        profileUrl = TmdbImageUrl.profile(member.profilePath)
                    )
                }
                .orEmpty(),
            imdbId = dto.externalIds?.imdbId?.takeIf { it.isNotBlank() }
                ?: dto.imdbId?.takeIf { it.isNotBlank() }
        )
    }

    fun mapTvDetails(dto: TmdbTvDetailDto): MediaDetails {
        val rawDate = dto.firstAirDate.orEmpty()
        val seasonsLabel = when (dto.numberOfSeasons) {
            0 -> ""
            1 -> "1 Season"
            else -> "${dto.numberOfSeasons} Seasons"
        }

        return MediaDetails(
            id = dto.id,
            mediaType = MediaType.SERIES,
            title = dto.name,
            tagline = dto.tagline.orEmpty(),
            overview = dto.overview.orEmpty(),
            posterUrl = TmdbImageUrl.poster(dto.posterPath, size = "w500"),
            backdropUrl = TmdbImageUrl.backdrop(dto.backdropPath, size = "w1280"),
            releaseDate = rawDate,
            releaseYear = extractYear(rawDate),
            runtimeLabel = seasonsLabel,
            voteAverage = dto.voteAverage,
            genres = dto.genres.map(::mapGenre),
            cast = dto.credits?.cast
                ?.sortedBy { it.order }
                ?.take(16)
                ?.map { member ->
                    CastMember(
                        id = member.id,
                        name = member.name,
                        character = member.character.orEmpty(),
                        profileUrl = TmdbImageUrl.profile(member.profilePath)
                    )
                }
                .orEmpty(),
            seasons = dto.seasons
                .filter { it.seasonNumber >= 0 }
                .sortedBy { it.seasonNumber }
                .map { season ->
                    SeasonSummary(
                        seasonNumber = season.seasonNumber,
                        name = season.name,
                        episodeCount = season.episodeCount,
                        airDate = season.airDate.orEmpty(),
                        posterUrl = TmdbImageUrl.poster(season.posterPath, size = "w342"),
                        overview = season.overview.orEmpty()
                    )
                },
            imdbId = dto.externalIds?.imdbId?.takeIf { it.isNotBlank() }
        )
    }

    fun mapEpisode(dto: TmdbEpisodeDto): EpisodeItem = EpisodeItem(
        id = dto.id,
        episodeNumber = dto.episodeNumber,
        seasonNumber = dto.seasonNumber,
        name = dto.name,
        overview = dto.overview.orEmpty(),
        airDate = dto.airDate.orEmpty(),
        runtimeMinutes = dto.runtime,
        stillUrl = TmdbImageUrl.still(dto.stillPath),
        voteAverage = dto.voteAverage
    )

    fun toFavoriteEntity(item: MediaItem, nowMs: Long): FavoriteEntity = FavoriteEntity(
        mediaKey = item.mediaKey,
        tmdbId = item.id,
        mediaType = item.mediaType.routeValue,
        title = item.title,
        overview = item.overview,
        posterUrl = item.posterUrl,
        backdropUrl = item.backdropUrl,
        releaseDate = item.releaseDate,
        releaseYear = item.releaseYear,
        voteAverage = item.voteAverage,
        addedAtEpochMs = nowMs
    )

    fun fromFavoriteEntity(entity: FavoriteEntity): MediaItem = MediaItem(
        id = entity.tmdbId,
        mediaType = MediaType.fromRoute(entity.mediaType),
        title = entity.title,
        overview = entity.overview,
        posterUrl = entity.posterUrl,
        backdropUrl = entity.backdropUrl,
        releaseDate = entity.releaseDate,
        releaseYear = entity.releaseYear,
        voteAverage = entity.voteAverage
    )

    fun toRecentlyViewedEntity(item: MediaItem, nowMs: Long): RecentlyViewedEntity = RecentlyViewedEntity(
        mediaKey = item.mediaKey,
        tmdbId = item.id,
        mediaType = item.mediaType.routeValue,
        title = item.title,
        overview = item.overview,
        posterUrl = item.posterUrl,
        backdropUrl = item.backdropUrl,
        releaseDate = item.releaseDate,
        releaseYear = entityYearFallback(item.releaseYear, item.releaseDate),
        voteAverage = item.voteAverage,
        viewedAtEpochMs = nowMs
    )

    fun fromRecentlyViewedEntity(entity: RecentlyViewedEntity): MediaItem = MediaItem(
        id = entity.tmdbId,
        mediaType = MediaType.fromRoute(entity.mediaType),
        title = entity.title,
        overview = entity.overview,
        posterUrl = entity.posterUrl,
        backdropUrl = entity.backdropUrl,
        releaseDate = entity.releaseDate,
        releaseYear = entity.releaseYear,
        voteAverage = entity.voteAverage
    )

    private fun entityYearFallback(year: String, date: String): String =
        year.ifBlank { extractYear(date) }

    private fun extractYear(date: String): String =
        if (date.length >= 4) date.take(4) else ""
}
