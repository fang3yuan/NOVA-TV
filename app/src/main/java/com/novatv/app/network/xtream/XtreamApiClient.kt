package com.novatv.app.network.xtream

import android.util.Base64
import com.novatv.app.data.model.XtreamAccountInfo
import com.novatv.app.data.model.XtreamCategory
import com.novatv.app.data.model.XtreamCredentials
import com.novatv.app.data.model.XtreamEpgEntry
import com.novatv.app.data.model.XtreamEpisodeItem
import com.novatv.app.data.model.XtreamLiveChannel
import com.novatv.app.data.model.XtreamSeriesItem
import com.novatv.app.data.model.XtreamVodItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.nio.charset.StandardCharsets

/**
 * Xtream Codes Player API client (`player_api.php`).
 * Validates server URLs, authenticates accounts, and maps live TV, VOD, series, and EPG entries
 * strictly from server responses without fabricating streams or authorization status.
 */
class XtreamApiClient(
    private val okHttpClient: OkHttpClient
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun normalizeServerUrl(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Xtream Server URL cannot be empty."))
        }
        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid Xtream Server URL syntax."))

        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "http" && scheme != "https") {
            return Result.failure(IllegalArgumentException("Xtream Server URL must use http:// or https://."))
        }
        if (uri.host.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("Xtream Server URL must include a valid hostname."))
        }
        if (!uri.userInfo.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("Enter username/password in their fields, not in the URL."))
        }

        var cleaned = trimmed.substringBefore('#').substringBefore('?')
        if (cleaned.endsWith("/player_api.php", ignoreCase = true)) {
            cleaned = cleaned.dropLast("/player_api.php".length)
        }
        return Result.success(cleaned.trimEnd('/'))
    }

    suspend fun authenticate(credentials: XtreamCredentials): Result<XtreamAccountInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = normalizeServerUrl(credentials.serverUrl).getOrThrow()
                if (credentials.username.isBlank() || credentials.password.isBlank()) {
                    throw IllegalArgumentException("Username and password are required.")
                }

                val payload = executePlayerApi(base, credentials.username, credentials.password)
                val obj = payload as? JsonObject
                    ?: throw IOException("Malformed Xtream authentication payload.")
                val userInfo = obj["user_info"] as? JsonObject
                    ?: throw IOException("Server response missing Xtream user_info block.")

                val authInt = userInfo.intLike("auth") ?: 0
                val status = userInfo.stringOrNull("status").orEmpty().ifBlank { "Unknown" }
                if (authInt != 1) {
                    val msg = userInfo.stringOrNull("message")?.takeIf { it.isNotBlank() }
                        ?: "Xtream authentication failed (status: $status)."
                    throw IOException(msg)
                }
                if (status.equals("Expired", ignoreCase = true) ||
                    status.equals("Disabled", ignoreCase = true) ||
                    status.equals("Banned", ignoreCase = true)
                ) {
                    throw IOException("Xtream account is $status.")
                }

                val formats = (userInfo["allowed_output_formats"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    .orEmpty()

                XtreamAccountInfo(
                    serverUrl = base,
                    username = userInfo.stringOrNull("username")?.ifBlank { credentials.username }
                        ?: credentials.username,
                    status = status,
                    expirationEpochSec = userInfo.longLike("exp_date"),
                    activeConnections = userInfo.intLike("active_cons") ?: 0,
                    maxConnections = userInfo.intLike("max_connections") ?: 1,
                    isTrial = userInfo.intLike("is_trial") == 1,
                    allowedOutputFormats = formats
                )
            }
        }

    suspend fun getLiveCategories(credentials: XtreamCredentials): Result<List<XtreamCategory>> =
        fetchCategories(credentials, action = "get_live_categories")

    suspend fun getVodCategories(credentials: XtreamCredentials): Result<List<XtreamCategory>> =
        fetchCategories(credentials, action = "get_vod_categories")

    suspend fun getSeriesCategories(credentials: XtreamCredentials): Result<List<XtreamCategory>> =
        fetchCategories(credentials, action = "get_series_categories")

    suspend fun getLiveStreams(
        credentials: XtreamCredentials,
        categoryMap: Map<String, String> = emptyMap(),
        preferredExtension: String = "m3u8"
    ): Result<List<XtreamLiveChannel>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServerUrl(credentials.serverUrl).getOrThrow()
            val arr = executePlayerApi(base, credentials.username, credentials.password, "get_live_streams")
                as? JsonArray ?: return@runCatching emptyList()

            val ext = if (preferredExtension.equals("ts", ignoreCase = true)) "ts" else "m3u8"
            arr.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val streamId = obj.intLike("stream_id") ?: return@mapNotNull null
                val name = obj.stringOrNull("name")?.trim().orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                val catId = obj.stringOrNull("category_id").orEmpty()
                val icon = obj.stringOrNull("stream_icon")?.takeIf {
                    it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
                }
                XtreamLiveChannel(
                    streamId = streamId,
                    name = name,
                    categoryId = catId,
                    categoryName = categoryMap[catId].orEmpty().ifBlank { "Live" },
                    logoUrl = icon,
                    epgChannelId = obj.stringOrNull("epg_channel_id").orEmpty(),
                    streamUrl = "$base/live/${encodePath(credentials.username)}/${encodePath(credentials.password)}/$streamId.$ext"
                )
            }
        }
    }

    suspend fun getVodStreams(
        credentials: XtreamCredentials,
        categoryMap: Map<String, String> = emptyMap(),
        categoryId: String? = null
    ): Result<List<XtreamVodItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServerUrl(credentials.serverUrl).getOrThrow()
            val extra = if (!categoryId.isNullOrBlank()) mapOf("category_id" to categoryId) else emptyMap()
            val arr = executePlayerApi(base, credentials.username, credentials.password, "get_vod_streams", extra)
                as? JsonArray ?: return@runCatching emptyList()

            arr.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val streamId = obj.intLike("stream_id") ?: return@mapNotNull null
                val name = obj.stringOrNull("name")?.trim().orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                val catId = obj.stringOrNull("category_id").orEmpty()
                val ext = obj.stringOrNull("container_extension")?.ifBlank { "mp4" } ?: "mp4"
                val icon = obj.stringOrNull("stream_icon")?.takeIf {
                    it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
                }
                XtreamVodItem(
                    streamId = streamId,
                    name = name,
                    categoryId = catId,
                    categoryName = categoryMap[catId].orEmpty().ifBlank { "Movies" },
                    posterUrl = icon,
                    rating = obj.doubleLike("rating_5based")?.times(2.0) ?: obj.doubleLike("rating") ?: 0.0,
                    containerExtension = ext,
                    streamUrl = "$base/movie/${encodePath(credentials.username)}/${encodePath(credentials.password)}/$streamId.$ext"
                )
            }
        }
    }

    suspend fun getSeries(
        credentials: XtreamCredentials,
        categoryMap: Map<String, String> = emptyMap(),
        categoryId: String? = null
    ): Result<List<XtreamSeriesItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServerUrl(credentials.serverUrl).getOrThrow()
            val extra = if (!categoryId.isNullOrBlank()) mapOf("category_id" to categoryId) else emptyMap()
            val arr = executePlayerApi(base, credentials.username, credentials.password, "get_series", extra)
                as? JsonArray ?: return@runCatching emptyList()

            arr.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val seriesId = obj.intLike("series_id") ?: return@mapNotNull null
                val name = obj.stringOrNull("name")?.trim().orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                val catId = obj.stringOrNull("category_id").orEmpty()
                val cover = obj.stringOrNull("cover")?.takeIf {
                    it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
                }
                XtreamSeriesItem(
                    seriesId = seriesId,
                    name = name,
                    categoryId = catId,
                    categoryName = categoryMap[catId].orEmpty().ifBlank { "Series" },
                    coverUrl = cover,
                    plot = obj.stringOrNull("plot").orEmpty(),
                    releaseDate = obj.stringOrNull("releaseDate").orEmpty(),
                    rating = obj.doubleLike("rating_5based")?.times(2.0) ?: obj.doubleLike("rating") ?: 0.0
                )
            }
        }
    }

    suspend fun getSeriesEpisodes(
        credentials: XtreamCredentials,
        seriesId: Int
    ): Result<List<XtreamEpisodeItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServerUrl(credentials.serverUrl).getOrThrow()
            val obj = executePlayerApi(
                base,
                credentials.username,
                credentials.password,
                "get_series_info",
                mapOf("series_id" to seriesId.toString())
            ) as? JsonObject ?: return@runCatching emptyList()

            val episodesObj = obj["episodes"] as? JsonObject ?: return@runCatching emptyList()
            val result = mutableListOf<XtreamEpisodeItem>()
            for ((seasonKey, seasonValue) in episodesObj.entries) {
                val seasonNum = seasonKey.toIntOrNull() ?: 1
                val epArray = seasonValue as? JsonArray ?: continue
                for (elem in epArray) {
                    val ep = elem as? JsonObject ?: continue
                    val id = ep.stringOrNull("id")?.trim().orEmpty()
                    if (id.isEmpty()) continue
                    val epNum = ep.intLike("episode_num") ?: 1
                    val ext = ep.stringOrNull("container_extension")?.ifBlank { "mp4" } ?: "mp4"
                    val info = ep["info"] as? JsonObject
                    result.add(
                        XtreamEpisodeItem(
                            id = id,
                            seasonNumber = seasonNum,
                            episodeNumber = epNum,
                            title = ep.stringOrNull("title")?.ifBlank { "Episode $epNum" } ?: "Episode $epNum",
                            containerExtension = ext,
                            streamUrl = "$base/series/${encodePath(credentials.username)}/${encodePath(credentials.password)}/$id.$ext",
                            durationLabel = info?.stringOrNull("duration").orEmpty()
                        )
                    )
                }
            }
            result.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
        }
    }

    suspend fun getShortEpg(
        credentials: XtreamCredentials,
        streamId: Int,
        limit: Int = 4
    ): Result<List<XtreamEpgEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServerUrl(credentials.serverUrl).getOrThrow()
            val obj = executePlayerApi(
                base,
                credentials.username,
                credentials.password,
                "get_short_epg",
                mapOf("stream_id" to streamId.toString(), "limit" to limit.toString())
            ) as? JsonObject ?: return@runCatching emptyList()

            val listings = obj["epg_listings"] as? JsonArray ?: return@runCatching emptyList()
            listings.mapNotNull { elem ->
                val item = elem as? JsonObject ?: return@mapNotNull null
                val rawTitle = item.stringOrNull("title").orEmpty()
                val title = decodeMaybeBase64(rawTitle).ifBlank { return@mapNotNull null }
                val desc = decodeMaybeBase64(item.stringOrNull("description").orEmpty())
                XtreamEpgEntry(
                    id = item.stringOrNull("id").orEmpty(),
                    title = title,
                    description = desc,
                    startEpochSec = item.longLike("start_timestamp") ?: 0L,
                    stopEpochSec = item.longLike("stop_timestamp") ?: 0L
                )
            }
        }
    }

    private suspend fun fetchCategories(
        credentials: XtreamCredentials,
        action: String
    ): Result<List<XtreamCategory>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServerUrl(credentials.serverUrl).getOrThrow()
            val arr = executePlayerApi(base, credentials.username, credentials.password, action)
                as? JsonArray ?: return@runCatching emptyList()
            arr.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val id = obj.stringOrNull("category_id")?.trim().orEmpty()
                val name = obj.stringOrNull("category_name")?.trim().orEmpty()
                if (id.isEmpty() || name.isEmpty()) null else XtreamCategory(id, name)
            }
        }
    }

    private fun executePlayerApi(
        baseUrl: String,
        username: String,
        password: String,
        action: String? = null,
        extraParams: Map<String, String> = emptyMap()
    ): JsonElement {
        val builder = "$baseUrl/player_api.php".toHttpUrlOrNull()?.newBuilder()
            ?: throw IOException("Invalid Xtream API endpoint.")
        builder.addQueryParameter("username", username)
        builder.addQueryParameter("password", password)
        if (!action.isNullOrBlank()) {
            builder.addQueryParameter("action", action)
        }
        for ((k, v) in extraParams) {
            builder.addQueryParameter(k, v)
        }

        val request = Request.Builder()
            .url(builder.build())
            .header("Accept", "application/json")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Xtream server returned HTTP ${response.code}.")
            }
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) {
                throw IOException("Xtream server returned an empty response.")
            }
            return try {
                json.parseToJsonElement(body)
            } catch (e: Exception) {
                throw IOException("Malformed JSON from Xtream server.", e)
            }
        }
    }

    private fun decodeMaybeBase64(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""
        return runCatching {
            val decoded = Base64.decode(trimmed, Base64.DEFAULT)
            val str = String(decoded, StandardCharsets.UTF_8)
            if (str.isNotBlank() && str.all { it >= ' ' || it == '\n' || it == '\t' }) str else trimmed
        }.getOrDefault(trimmed)
    }

    private fun encodePath(segment: String): String =
        java.net.URLEncoder.encode(segment, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.intLike(key: String): Int? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.intOrNull ?: p.contentOrNull?.toIntOrNull()
    }

    private fun JsonObject.longLike(key: String): Long? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.longOrNull ?: p.contentOrNull?.toLongOrNull()
    }

    private fun JsonObject.doubleLike(key: String): Double? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.contentOrNull?.toDoubleOrNull()
    }
}
