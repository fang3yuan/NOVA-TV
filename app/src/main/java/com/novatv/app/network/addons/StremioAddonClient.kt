package com.novatv.app.network.addons

import com.novatv.app.data.model.ExternalSubtitleTrack
import com.novatv.app.data.model.StremioCatalogDef
import com.novatv.app.data.model.StremioManifest
import com.novatv.app.data.model.StremioMetaItem
import com.novatv.app.data.model.StremioResourceDef
import com.novatv.app.data.model.StremioStreamOption
import com.novatv.app.data.model.StreamFormat
import com.novatv.app.data.model.SubtitleFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Implements the documented Stremio Addon HTTP Protocol:
 * - GET {base}/manifest.json
 * - GET {base}/catalog/{type}/{id}[/{extra}].json
 * - GET {base}/meta/{type}/{id}.json
 * - GET {base}/stream/{type}/{id}.json
 * - GET {base}/subtitles/{type}/{id}.json
 *
 * Strictly validates responses, isolates failures per provider, and never fabricates streams or items.
 */
class StremioAddonClient(
    private val okHttpClient: OkHttpClient
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun normalizeAddonBaseUrl(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Addon URL cannot be empty."))
        }
        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid addon URL syntax."))

        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "http" && scheme != "https") {
            return Result.failure(IllegalArgumentException("Addon URL must use http:// or https://."))
        }
        if (uri.host.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("Addon URL must include a valid host."))
        }
        if (!uri.userInfo.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("Embedded credentials in addon URLs are not allowed."))
        }

        var normalized = trimmed.substringBefore('#').substringBefore('?').trimEnd('/')
        if (normalized.endsWith("/manifest.json", ignoreCase = true)) {
            normalized = normalized.dropLast("/manifest.json".length)
        }
        normalized = normalized.trimEnd('/')
        return Result.success(normalized)
    }

    suspend fun fetchManifest(rawUrl: String): Result<Pair<String, StremioManifest>> =
        withContext(Dispatchers.IO) {
            val baseUrl = normalizeAddonBaseUrl(rawUrl).getOrElse {
                return@withContext Result.failure(it)
            }
            val manifestUrl = "$baseUrl/manifest.json"
            runCatching {
                val body = executeJsonGet(manifestUrl)
                val manifest = parseManifest(body)
                baseUrl to manifest
            }
        }

    suspend fun fetchCatalog(
        baseUrl: String,
        type: String,
        catalogId: String,
        search: String? = null,
        genre: String? = null
    ): Result<List<StremioMetaItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeAddonBaseUrl(baseUrl).getOrThrow()
            val extraParts = mutableListOf<String>()
            if (!search.isNullOrBlank()) {
                extraParts.add("search=${encodeSegment(search.trim())}")
            }
            if (!genre.isNullOrBlank()) {
                extraParts.add("genre=${encodeSegment(genre.trim())}")
            }
            val path = if (extraParts.isEmpty()) {
                "$cleanBase/catalog/${encodeSegment(type)}/${encodeSegment(catalogId)}.json"
            } else {
                "$cleanBase/catalog/${encodeSegment(type)}/${encodeSegment(catalogId)}/${extraParts.joinToString("&")}.json"
            }

            val root = parseJsonObject(executeJsonGet(path), "catalog")
            val metas = root["metas"] as? JsonArray ?: return@runCatching emptyList()
            metas.mapNotNull { elem ->
                (elem as? JsonObject)?.let(::parseMetaObject)
            }
        }
    }

    suspend fun fetchMeta(
        baseUrl: String,
        type: String,
        id: String
    ): Result<StremioMetaItem?> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeAddonBaseUrl(baseUrl).getOrThrow()
            val url = "$cleanBase/meta/${encodeSegment(type)}/${encodeSegment(id)}.json"
            val root = parseJsonObject(executeJsonGet(url), "meta")
            val metaObj = root["meta"] as? JsonObject ?: return@runCatching null
            parseMetaObject(metaObj)
        }
    }

    suspend fun fetchStreams(
        baseUrl: String,
        addonId: String,
        addonName: String,
        type: String,
        id: String
    ): Result<List<StremioStreamOption>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeAddonBaseUrl(baseUrl).getOrThrow()
            val url = "$cleanBase/stream/${encodeSegment(type)}/${encodeSegment(id)}.json"
            val root = parseJsonObject(executeJsonGet(url), "stream")
            val streams = root["streams"] as? JsonArray ?: return@runCatching emptyList()

            streams.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val streamUrl = obj.stringOrNull("url")?.trim().orEmpty()
                if (!streamUrl.startsWith("http://", ignoreCase = true) &&
                    !streamUrl.startsWith("https://", ignoreCase = true)
                ) {
                    // Only accept direct HTTP/HTTPS playable URLs for Media3
                    return@mapNotNull null
                }
                val title = obj.stringOrNull("name")?.takeIf { it.isNotBlank() }
                    ?: obj.stringOrNull("title")?.takeIf { it.isNotBlank() }
                    ?: addonName
                val subtitle = obj.stringOrNull("description")
                    ?: obj.stringOrNull("title")?.takeIf { it != title }
                    ?: streamUrl
                val hintsObj = obj["behaviorHints"] as? JsonObject
                val proxyHeaders = (hintsObj?.get("proxyHeaders") as? JsonObject)?.get("request") as? JsonObject
                val headerMap = buildMap<String, String> {
                    proxyHeaders?.forEach { (k, v) ->
                        val strVal = (v as? JsonPrimitive)?.contentOrNull?.trim()
                        if (!strVal.isNullOrEmpty()) put(k, strVal)
                    }
                }
                val customUserAgent = headerMap["User-Agent"] ?: headerMap["user-agent"]
                val inlineSubtitles = (obj["subtitles"] as? JsonArray)?.mapIndexedNotNull { idx, subElem ->
                    val subObj = subElem as? JsonObject ?: return@mapIndexedNotNull null
                    val subUrl = subObj.stringOrNull("url")?.trim().orEmpty()
                    if (!subUrl.startsWith("http://", ignoreCase = true) &&
                        !subUrl.startsWith("https://", ignoreCase = true)
                    ) {
                        return@mapIndexedNotNull null
                    }
                    val lang = subObj.stringOrNull("lang")?.ifBlank { "und" } ?: "und"
                    ExternalSubtitleTrack(
                        id = subObj.stringOrNull("id")?.ifBlank { null } ?: "${addonId}_sub_$idx",
                        label = subObj.stringOrNull("label")?.takeIf { it.isNotBlank() } ?: "$lang · $addonName",
                        languageCode = lang,
                        url = subUrl,
                        format = SubtitleFormat.inferFromUrl(subUrl),
                        providerName = addonName,
                        isRtl = lang.startsWith("ar", ignoreCase = true)
                    )
                }.orEmpty()
                StremioStreamOption(
                    addonId = addonId,
                    addonName = addonName,
                    title = title,
                    subtitle = subtitle,
                    streamUrl = streamUrl,
                    format = inferStreamFormat(streamUrl),
                    userAgent = customUserAgent,
                    headers = headerMap,
                    subtitles = inlineSubtitles
                )
            }
        }
    }

    suspend fun fetchSubtitles(
        baseUrl: String,
        addonName: String,
        type: String,
        id: String
    ): Result<List<ExternalSubtitleTrack>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeAddonBaseUrl(baseUrl).getOrThrow()
            val url = "$cleanBase/subtitles/${encodeSegment(type)}/${encodeSegment(id)}.json"
            val root = parseJsonObject(executeJsonGet(url), "subtitles")
            val subtitles = root["subtitles"] as? JsonArray ?: return@runCatching emptyList()

            subtitles.mapIndexedNotNull { index, elem ->
                val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
                val subUrl = obj.stringOrNull("url")?.trim().orEmpty()
                if (!subUrl.startsWith("http://", ignoreCase = true) &&
                    !subUrl.startsWith("https://", ignoreCase = true)
                ) {
                    return@mapIndexedNotNull null
                }
                val lang = obj.stringOrNull("lang")?.ifBlank { "und" } ?: "und"
                val displayLang = if (lang.startsWith("ar", ignoreCase = true)) {
                    "العربية ($lang)"
                } else {
                    lang.uppercase()
                }
                val customLabel = obj.stringOrNull("label")?.takeIf { it.isNotBlank() }
                ExternalSubtitleTrack(
                    id = obj.stringOrNull("id")?.ifBlank { null } ?: "${addonName}_${index}_$lang",
                    label = customLabel ?: "$displayLang · $addonName",
                    languageCode = lang,
                    url = subUrl,
                    format = SubtitleFormat.inferFromUrl(subUrl),
                    providerName = addonName,
                    isRtl = lang.startsWith("ar", ignoreCase = true)
                )
            }
        }
    }

    fun parseManifest(rawJson: String): StremioManifest {
        val root = parseJsonObject(rawJson, "manifest")
        val id = root.stringOrNull("id")?.trim().orEmpty()
        val name = root.stringOrNull("name")?.trim().orEmpty()
        val version = root.stringOrNull("version")?.trim().orEmpty()

        if (id.isEmpty() || name.isEmpty() || version.isEmpty()) {
            throw IOException("Invalid Stremio manifest: missing required id, name, or version.")
        }

        val resourcesArr = root["resources"] as? JsonArray
            ?: throw IOException("Invalid Stremio manifest: missing resources list.")

        val resources = resourcesArr.mapNotNull { elem ->
            when (elem) {
                is JsonPrimitive -> elem.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    StremioResourceDef(name = it)
                }
                is JsonObject -> {
                    val resName = elem.stringOrNull("name")?.trim().orEmpty()
                    if (resName.isEmpty()) null
                    else StremioResourceDef(
                        name = resName,
                        types = elem.stringList("types"),
                        idPrefixes = elem.stringList("idPrefixes")
                    )
                }
                else -> null
            }
        }

        if (resources.isEmpty()) {
            throw IOException("Invalid Stremio manifest: addon declares zero supported resources.")
        }

        val types = root.stringList("types")
        val idPrefixes = root.stringList("idPrefixes")
        val catalogs = (root["catalogs"] as? JsonArray)?.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val cType = obj.stringOrNull("type")?.trim().orEmpty()
            val cId = obj.stringOrNull("id")?.trim().orEmpty()
            if (cType.isEmpty() || cId.isEmpty()) return@mapNotNull null
            val cName = obj.stringOrNull("name")?.trim()?.ifEmpty { cId } ?: cId

            val extraArr = obj["extra"] as? JsonArray
            var supportsSearch = false
            val genresFromExtra = mutableListOf<String>()
            extraArr?.forEach { extraElem ->
                val extraObj = extraElem as? JsonObject ?: return@forEach
                val extraName = extraObj.stringOrNull("name").orEmpty()
                if (extraName.equals("search", ignoreCase = true)) {
                    supportsSearch = true
                }
                if (extraName.equals("genre", ignoreCase = true)) {
                    genresFromExtra.addAll(extraObj.stringList("options"))
                }
            }
            val directGenres = obj.stringList("genres")
            val combinedGenres = (directGenres + genresFromExtra).distinct()

            StremioCatalogDef(
                type = cType,
                id = cId,
                name = cName,
                genres = combinedGenres,
                supportsSearch = supportsSearch
            )
        }.orEmpty()

        val logo = root.stringOrNull("logo")?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        }

        return StremioManifest(
            id = id,
            name = name,
            version = version,
            description = root.stringOrNull("description").orEmpty(),
            logoUrl = logo,
            types = types,
            resources = resources,
            catalogs = catalogs,
            idPrefixes = idPrefixes
        )
    }

    private fun parseMetaObject(obj: JsonObject): StremioMetaItem? {
        val id = obj.stringOrNull("id")?.trim().orEmpty()
        val name = obj.stringOrNull("name")?.trim().orEmpty()
        if (id.isEmpty() || name.isEmpty()) return null
        val type = obj.stringOrNull("type")?.trim().orEmpty().ifEmpty { "movie" }
        val poster = obj.stringOrNull("poster")?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        }
        val bg = obj.stringOrNull("background")?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        }
        return StremioMetaItem(
            id = id,
            type = type,
            name = name,
            posterUrl = poster,
            backgroundUrl = bg,
            description = obj.stringOrNull("description").orEmpty(),
            releaseInfo = obj.stringOrNull("releaseInfo").orEmpty(),
            rating = obj.stringOrNull("imdbRating").orEmpty(),
            genres = obj.stringList("genres")
        )
    }

    private fun parseJsonObject(raw: String, endpointLabel: String): JsonObject {
        val element: JsonElement = try {
            json.parseToJsonElement(raw)
        } catch (e: Exception) {
            throw IOException("Malformed JSON from addon $endpointLabel endpoint.", e)
        }
        return element as? JsonObject
            ?: throw IOException("Unexpected non-object JSON payload from addon $endpointLabel.")
    }

    private fun executeJsonGet(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Addon returned HTTP ${response.code}.")
            }
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) {
                throw IOException("Addon returned an empty response.")
            }
            return body
        }
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        return primitive.contentOrNull
    }

    private fun JsonObject.stringList(key: String): List<String> {
        val arr = this[key] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
    }

    private fun encodeSegment(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun inferStreamFormat(url: String): StreamFormat {
        val lower = url.lowercase()
        return when {
            lower.contains(".m3u8") -> StreamFormat.HLS
            lower.contains(".mpd") -> StreamFormat.DASH
            lower.contains(".mp4") -> StreamFormat.MP4
            else -> StreamFormat.AUTO
        }
    }
}
