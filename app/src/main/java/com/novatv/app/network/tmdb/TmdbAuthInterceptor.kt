package com.novatv.app.network.tmdb

import com.novatv.app.BuildConfig
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

class MissingTmdbCredentialsException :
    IOException("TMDB API key is missing. Set tmdb.api.key in local.properties or TMDB_API_KEY env var.")

/**
 * Injects the TMDB v3 API key (or v4 Bearer token when provided) from BuildConfig.
 * Fails fast with MissingTmdbCredentialsException when no key is configured.
 */
class TmdbAuthInterceptor(
    private val credentialProvider: () -> String = { BuildConfig.TMDB_API_KEY }
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val rawCredential = credentialProvider().trim()
        if (rawCredential.isEmpty()) {
            throw MissingTmdbCredentialsException()
        }

        val original = chain.request()
        // Support both TMDB v3 API keys and v4 JWT Read Access Tokens transparently.
        val updatedRequest = if (rawCredential.contains('.')) {
            original.newBuilder()
                .header("Authorization", "Bearer $rawCredential")
                .header("Accept", "application/json")
                .build()
        } else {
            val urlWithKey = original.url.newBuilder()
                .addQueryParameter("api_key", rawCredential)
                .build()
            original.newBuilder()
                .url(urlWithKey)
                .header("Accept", "application/json")
                .build()
        }

        return chain.proceed(updatedRequest)
    }
}

object TmdbImageUrl {
    fun poster(path: String?, size: String = "w500"): String? =
        path?.takeIf { it.isNotBlank() }?.let { "${BuildConfig.TMDB_IMAGE_BASE_URL}$size$it" }

    fun backdrop(path: String?, size: String = "w1280"): String? =
        path?.takeIf { it.isNotBlank() }?.let { "${BuildConfig.TMDB_IMAGE_BASE_URL}$size$it" }

    fun profile(path: String?, size: String = "w185"): String? =
        path?.takeIf { it.isNotBlank() }?.let { "${BuildConfig.TMDB_IMAGE_BASE_URL}$size$it" }

    fun still(path: String?, size: String = "w500"): String? =
        path?.takeIf { it.isNotBlank() }?.let { "${BuildConfig.TMDB_IMAGE_BASE_URL}$size$it" }
}
