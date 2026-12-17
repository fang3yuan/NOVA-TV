package com.novatv.app.network.subtitles

import com.novatv.app.BuildConfig
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.Interceptor
import okhttp3.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import java.io.IOException

class MissingOpenSubtitlesCredentialsException :
    IOException("OpenSubtitles API key is not configured.")

class OpenSubtitlesAuthInterceptor(
    private val apiKeyProvider: () -> String = { BuildConfig.OPENSUBTITLES_API_KEY },
    private val userAgent: String = "NovaTV v${BuildConfig.VERSION_NAME}"
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val key = apiKeyProvider().trim()
        if (key.isEmpty()) {
            throw MissingOpenSubtitlesCredentialsException()
        }
        val request = chain.request().newBuilder()
            .header("Api-Key", key)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .build()
        return chain.proceed(request)
    }
}

@Serializable
data class OpenSubtitlesSearchResponse(
    val data: List<OpenSubtitleEntryDto> = emptyList()
)

@Serializable
data class OpenSubtitleEntryDto(
    val id: String = "",
    val attributes: OpenSubtitleAttributesDto = OpenSubtitleAttributesDto()
)

@Serializable
data class OpenSubtitleAttributesDto(
    val language: String = "",
    val release: String? = null,
    @SerialName("download_count") val downloadCount: Int = 0,
    val files: List<OpenSubtitleFileDto> = emptyList()
)

@Serializable
data class OpenSubtitleFileDto(
    @SerialName("file_id") val fileId: Int,
    @SerialName("file_name") val fileName: String? = null
)

@Serializable
data class OpenSubtitlesDownloadRequest(
    @SerialName("file_id") val fileId: Int
)

@Serializable
data class OpenSubtitlesDownloadResponse(
    val link: String? = null,
    @SerialName("file_name") val fileName: String? = null
)

interface OpenSubtitlesApiService {

    @GET("subtitles")
    suspend fun searchSubtitles(
        @Query("tmdb_id") tmdbId: Int? = null,
        @Query("query") query: String? = null,
        @Query("languages") languages: String = "ar,en",
        @Query("type") type: String? = null,
        @Query("season_number") seasonNumber: Int? = null,
        @Query("episode_number") episodeNumber: Int? = null
    ): OpenSubtitlesSearchResponse

    @POST("download")
    suspend fun requestDownloadLink(
        @Body body: OpenSubtitlesDownloadRequest
    ): OpenSubtitlesDownloadResponse
}
