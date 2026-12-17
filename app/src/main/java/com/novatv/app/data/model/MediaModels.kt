package com.novatv.app.data.model

import kotlinx.serialization.Serializable

enum class MediaType(val routeValue: String, val displayLabel: String) {
    MOVIE("movie", "فيلم"),
    SERIES("tv", "مسلسل");

    companion object {
        fun fromRoute(value: String?): MediaType =
            entries.firstOrNull { it.routeValue == value } ?: MOVIE
    }
}

@Serializable
data class Genre(
    val id: Int,
    val name: String
)

@Serializable
data class MediaItem(
    val id: Int,
    val mediaType: MediaType,
    val title: String,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val releaseDate: String,
    val releaseYear: String,
    val voteAverage: Double,
    val genreIds: List<Int> = emptyList()
) {
    val mediaKey: String get() = "${mediaType.routeValue}:$id"
}

@Serializable
data class CastMember(
    val id: Int,
    val name: String,
    val character: String,
    val profileUrl: String?
)

@Serializable
data class SeasonSummary(
    val seasonNumber: Int,
    val name: String,
    val episodeCount: Int,
    val airDate: String,
    val posterUrl: String?,
    val overview: String
)

@Serializable
data class EpisodeItem(
    val id: Int,
    val episodeNumber: Int,
    val seasonNumber: Int,
    val name: String,
    val overview: String,
    val airDate: String,
    val runtimeMinutes: Int?,
    val stillUrl: String?,
    val voteAverage: Double
)

@Serializable
data class MediaDetails(
    val id: Int,
    val mediaType: MediaType,
    val title: String,
    val tagline: String,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val releaseDate: String,
    val releaseYear: String,
    val runtimeLabel: String,
    val voteAverage: Double,
    val genres: List<Genre>,
    val cast: List<CastMember>,
    val seasons: List<SeasonSummary> = emptyList(),
    val imdbId: String? = null
) {
    val mediaKey: String get() = "${mediaType.routeValue}:$id"

    fun toSummary(): MediaItem = MediaItem(
        id = id,
        mediaType = mediaType,
        title = title,
        overview = overview,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        releaseDate = releaseDate,
        releaseYear = releaseYear,
        voteAverage = voteAverage,
        genreIds = genres.map { it.id }
    )
}

sealed interface CatalogResult<out T> {
    data class Success<T>(val data: T, val fromCache: Boolean = false) : CatalogResult<T>
    data object MissingCredentials : CatalogResult<Nothing>
    data class Error(val message: String, val isNetworkError: Boolean = false) : CatalogResult<Nothing>
}
