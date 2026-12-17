package com.novatv.app.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.novatv.app.BuildConfig
import com.novatv.app.network.subtitles.OpenSubtitlesApiService
import com.novatv.app.network.subtitles.OpenSubtitlesAuthInterceptor
import com.novatv.app.network.tmdb.TmdbApiService
import com.novatv.app.network.tmdb.TmdbAuthInterceptor
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Result wrapper prepared for media catalog and future live source network operations.
 */
sealed interface ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>
    data class Error(val message: String, val cause: Throwable? = null) : ApiResult<Nothing>
    data object Empty : ApiResult<Nothing>
}

data class NetworkConfig(
    val connectTimeoutMs: Long = 10_000L,
    val readTimeoutMs: Long = 15_000L,
    val userAgent: String = "NovaTV-AndroidTV/${BuildConfig.VERSION_NAME}"
)

interface NetworkClient {
    val config: NetworkConfig
    val tmdbApiService: TmdbApiService
    val openSubtitlesApiService: OpenSubtitlesApiService
    val sharedOkHttpClient: OkHttpClient
    fun isNetworkAvailable(): Boolean
    fun hasTmdbCredentials(): Boolean
    fun hasOpenSubtitlesCredentials(): Boolean
}

class AndroidNetworkClient(
    private val context: Context,
    override val config: NetworkConfig = NetworkConfig()
) : NetworkClient {

    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    override val sharedOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(config.connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(config.readTimeoutMs, TimeUnit.MILLISECONDS)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", config.userAgent)
                    .build()
                chain.proceed(request)
            }
            .build()
    }

    private val tmdbOkHttpClient: OkHttpClient by lazy {
        sharedOkHttpClient.newBuilder()
            .addInterceptor(TmdbAuthInterceptor())
            .build()
    }

    private val openSubtitlesOkHttpClient: OkHttpClient by lazy {
        sharedOkHttpClient.newBuilder()
            .addInterceptor(OpenSubtitlesAuthInterceptor(userAgent = config.userAgent))
            .build()
    }

    override val tmdbApiService: TmdbApiService by lazy {
        Retrofit.Builder()
            .baseUrl(BuildConfig.TMDB_BASE_URL)
            .client(tmdbOkHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(TmdbApiService::class.java)
    }

    override val openSubtitlesApiService: OpenSubtitlesApiService by lazy {
        Retrofit.Builder()
            .baseUrl(BuildConfig.OPENSUBTITLES_BASE_URL)
            .client(openSubtitlesOkHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(OpenSubtitlesApiService::class.java)
    }

    override fun isNetworkAvailable(): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val activeNetwork = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    override fun hasTmdbCredentials(): Boolean = BuildConfig.TMDB_API_KEY.isNotBlank()

    override fun hasOpenSubtitlesCredentials(): Boolean = BuildConfig.OPENSUBTITLES_API_KEY.isNotBlank()
}
