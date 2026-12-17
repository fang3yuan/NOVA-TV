package com.novatv.app.data.playback

import com.novatv.app.data.model.CanonicalMediaRequest
import com.novatv.app.data.model.FindAndPlayResult
import com.novatv.app.data.model.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Base64

/** Lenient string accessor (mirrors the old org.json optString semantics for primitives). */
private fun JsonObject.optString(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

/**
 * OpenStream-inspired Stream Resolution, Hoster Extraction, Range Verification & Resilience
 * Adapted from Ivorisnoob/OpenStream (MIT License, Copyright (c) 2026 Ivor).
 */

data class OpenStreamPresetSpec(
    val id: String,
    val name: String,
    val descriptionAr: String,
    val manifestUrl: String
)

data class OpenStreamWebRouteSpec(
    val id: String,
    val name: String,
    val descriptionAr: String,
    val priority: Int,
    val movieUrlTemplate: String,
    val tvUrlTemplate: String
) {
    fun buildUrl(request: CanonicalMediaRequest): String? {
        if (request.tmdbId <= 0) return null
        val imdb = request.imdbId.orEmpty().trim()
        return if (request.mediaType == MediaType.SERIES) {
            if (!request.hasValidEpisodeIdentity) return null
            val s = request.seasonNumber ?: return null
            val e = request.episodeNumber ?: return null
            if (s <= 0 || e <= 0) return null
            tvUrlTemplate
                .replace("{tmdbId}", request.tmdbId.toString())
                .replace("{imdbId}", imdb)
                .replace("{season}", s.toString())
                .replace("{episode}", e.toString())
        } else {
            movieUrlTemplate
                .replace("{tmdbId}", request.tmdbId.toString())
                .replace("{imdbId}", imdb)
        }
    }
}

object OpenStreamCatalog {
    val stremioPresets: List<OpenStreamPresetSpec> = listOf(
        OpenStreamPresetSpec(
            id = "hdhub",
            name = "HdHub",
            descriptionAr = "مصادر مباشرة للأفلام والمسلسلات بجودات تصل إلى 1080p و 4K",
            manifestUrl = "https://hdhub.thevolecitor.qzz.io/eyJ0b3Jib3giOiJ1bnNldCIsInF1YWxpdGllcyI6IjIxNjBwLDEwODBwLDcyMHAiLCJzb3J0IjoiZGVzYyJ9/manifest.json"
        )
    )

    val webRoutes: List<OpenStreamWebRouteSpec> = listOf(
        OpenStreamWebRouteSpec(
            id = "phoenix",
            name = "Phoenix · VidRock",
            descriptionAr = "بث HLS تكيفي سريع مع دعم الترجمة للأفلام والحلقات",
            priority = 1,
            movieUrlTemplate = "https://vidrock.net/movie/{tmdbId}",
            tvUrlTemplate = "https://vidrock.net/tv/{tmdbId}/{season}/{episode}"
        ),
        OpenStreamWebRouteSpec(
            id = "yoru",
            name = "Yoru · VidSrc",
            descriptionAr = "سيرفر استخراج مباشر متعدد الجودات للأفلام والمسلسلات",
            priority = 2,
            movieUrlTemplate = "https://vidsrc.su/embed/movie/{tmdbId}",
            tvUrlTemplate = "https://vidsrc.su/embed/tv/{tmdbId}/{season}/{episode}"
        ),
        OpenStreamWebRouteSpec(
            id = "omen",
            name = "Omen · Mapple",
            descriptionAr = "بث مباشر بدقة 1080p لأحدث الأفلام والأعمال",
            priority = 3,
            movieUrlTemplate = "https://mapple.tv/watch/movie/{tmdbId}",
            tvUrlTemplate = "https://mapple.tv/watch/tv/{tmdbId}/{season}/{episode}"
        ),
        OpenStreamWebRouteSpec(
            id = "jett",
            name = "Jett · VidLink",
            descriptionAr = "مشغل ويب سريع بجودة تكيفية وترجمات متعددة",
            priority = 4,
            movieUrlTemplate = "https://vidlink.pro/movie/{tmdbId}",
            tvUrlTemplate = "https://vidlink.pro/tv/{tmdbId}/{season}/{episode}"
        ),
        OpenStreamWebRouteSpec(
            id = "sage",
            name = "Sage · Videasy",
            descriptionAr = "تغطية واسعة للأفلام والمسلسلات مع دعم الترجمة",
            priority = 5,
            movieUrlTemplate = "https://player.videasy.net/movie/{tmdbId}",
            tvUrlTemplate = "https://player.videasy.net/tv/{tmdbId}/{season}/{episode}"
        ),
        OpenStreamWebRouteSpec(
            id = "sova",
            name = "Sova · VidFast",
            descriptionAr = "سيرفر سريع للإصدارات الحديثة والحلقات الجديدة",
            priority = 6,
            movieUrlTemplate = "https://vidfast.pro/movie/{tmdbId}?autoPlay=true",
            tvUrlTemplate = "https://vidfast.pro/tv/{tmdbId}/{season}/{episode}?autoPlay=true"
        )
    )

    val allowedEmbedHosts: Set<String> = setOf(
        "vidrock.net",
        "vidsrc.su",
        "mapple.tv",
        "mapple.fun",
        "vidlink.pro",
        "player.videasy.net",
        "player.videasy.to",
        "vidfast.pro",
        "vidfast.vc",
        "www.2embed.cc",
        "vidsrc.wtf",
        "spencerdevs.xyz"
    )

    fun isAllowedWebEmbedUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        return scheme == "https" && host in allowedEmbedHosts
    }
}

object PackerUnpacker {
    private val PACKED_REGEX = Regex(
        """\}\('([\s\S]*?)',\s*(\d+),\s*(\d+),\s*'([^']*)'\.split\('\|'\)"""
    )

    fun unpack(js: String): String {
        val match = PACKED_REGEX.find(js) ?: return js
        val rawPayload = match.groupValues[1]
        val radix = match.groupValues[2].toIntOrNull()?.takeIf { it in 2..62 } ?: return js
        val count = match.groupValues[3].toIntOrNull() ?: return js
        val words = match.groupValues[4].split('|')

        val dict = HashMap<String, String>(count)
        for (i in 0 until count) {
            val word = words.getOrNull(i).orEmpty()
            val token = encodeToken(i, radix)
            dict[token] = if (word.isNotEmpty()) word else token
        }

        return rawPayload
            .replace("\\'", "'")
            .replace(Regex("""\b\w+\b""")) { m -> dict[m.value] ?: m.value }
    }

    private fun encodeToken(value: Int, radix: Int): String {
        val prefix = if (value < radix) "" else encodeToken(value / radix, radix)
        val digit = value % radix
        val suffix = if (digit > 35) (digit + 29).toChar().toString() else digit.toString(36)
        return prefix + suffix
    }
}

enum class HosterFamily {
    FILEMOON,
    STREAMWISH,
    VIDHIDE,
    VOE,
    MP4UPLOAD,
    VIDMOLY,
    OKRU
}

data class ExtractedHosterStream(
    val url: String,
    val host: HosterFamily,
    val isHls: Boolean,
    val headers: Map<String, String> = emptyMap()
)

object HosterExtractors {
    private val hosterDomains: List<Pair<HosterFamily, List<String>>> = listOf(
        HosterFamily.FILEMOON to listOf("filemoon", "moonplayer", "kerapoxy", "bf0skv", "fmoonembed", "moflix", "cinegrab"),
        HosterFamily.STREAMWISH to listOf(
            "streamwish", "wishembed", "swdyu", "wishfast", "sfastwish", "strwish",
            "playerwish", "hlswish", "awish", "dwish", "embedwish", "mwish",
            "flaswish", "obeywish", "cdnwish", "asnwish", "jodwish", "streamhg", "dhcplay", "hglink"
        ),
        HosterFamily.VIDHIDE to listOf(
            "vidhide", "filelions", "alions", "dlions", "mlions", "vidhidepro",
            "vidhidevip", "vidhidefast", "ryderjet", "smoothpre", "movearnpre",
            "dinisglows", "mivalyo", "dintezuvio"
        ),
        HosterFamily.VOE to listOf(
            "voe.sx", "voe-", "voeun", "voeunblock", "tubelessceliolymph",
            "maxfinishseveral", "crystaltreatmenteast", "graceaddresscommunity",
            "christopheruntilpoint", "launchreliantcleaverriver", "jennifercertaindevelopment"
        ),
        HosterFamily.MP4UPLOAD to listOf("mp4upload"),
        HosterFamily.VIDMOLY to listOf("vidmoly"),
        HosterFamily.OKRU to listOf("ok.ru", "odnoklassniki")
    )

    fun detectHoster(rawUrl: String): HosterFamily? {
        val host = runCatching { URI(rawUrl.trim()).host?.lowercase() }.getOrNull() ?: return null
        return hosterDomains.firstOrNull { (_, domains) -> domains.any { host.contains(it) } }?.first
    }

    fun decodeVoePayload(encoded: String): String? {
        return runCatching {
            val rot13 = encoded.map { ch ->
                when (ch) {
                    in 'a'..'z' -> ('a'.code + (ch.code - 'a'.code + 13) % 26).toChar()
                    in 'A'..'Z' -> ('A'.code + (ch.code - 'A'.code + 13) % 26).toChar()
                    else -> ch
                }
            }.joinToString("")
            val markers = listOf("@$", "^^", "~@", "%?", "*~", "!!", "#&")
            val cleaned = markers.fold(rot13) { acc, marker -> acc.replace(marker, "") }
            val step1 = String(Base64.getDecoder().decode(cleaned), StandardCharsets.UTF_8)
            val shifted = step1.map { (it.code - 3).toChar() }.reversed().joinToString("")
            val jsonStr = String(Base64.getDecoder().decode(shifted), StandardCharsets.UTF_8)
            val obj = Json.parseToJsonElement(jsonStr).jsonObject
            val candidate = obj.optString("source").ifBlank { obj.optString("direct_access_url") }
            candidate.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        }.getOrNull()
    }

    fun extractFromHtml(family: HosterFamily, pageUrl: String, html: String): List<ExtractedHosterStream> {
        val origin = runCatching {
            val uri = URI(pageUrl)
            val port = if (uri.port > 0) ":${uri.port}" else ""
            "${uri.scheme}://${uri.host}$port"
        }.getOrElse { pageUrl }
        val defaultHeaders = mapOf("Referer" to "$origin/", "Origin" to origin)

        return when (family) {
            HosterFamily.FILEMOON -> {
                val unpacked = PackerUnpacker.unpack(findPackedBlock(html))
                val rawFile = Regex("""file\s*:\s*"([^"]+)"""").find(unpacked)?.groupValues?.getOrNull(1)
                    ?: return emptyList()
                val resolved = resolveUrl(rawFile, pageUrl)
                listOf(ExtractedHosterStream(resolved, family, resolved.contains(".m3u8"), defaultHeaders))
            }
            HosterFamily.STREAMWISH, HosterFamily.VIDHIDE -> {
                val unpacked = PackerUnpacker.unpack(findPackedBlock(html))
                val links = HashMap<String, String>()
                Regex(""""(hls\d)"\s*:\s*"([^"]+)"""").findAll(unpacked).forEach { m ->
                    links[m.groupValues[1]] = m.groupValues[2]
                }
                val candidate = links["hls4"] ?: links["hls2"] ?: links["hls3"]
                    ?: Regex("""file\s*:\s*"([^"]+\.m3u8[^"]*)"""").find(unpacked)?.groupValues?.getOrNull(1)
                    ?: return emptyList()
                val resolved = resolveUrl(candidate, pageUrl)
                listOf(ExtractedHosterStream(resolved, family, resolved.contains(".m3u8"), defaultHeaders))
            }
            HosterFamily.VOE -> {
                val hlsRaw = Regex("""['"]hls['"]\s*:\s*['"]([^'"]+)['"]""").find(html)?.groupValues?.getOrNull(1)
                if (!hlsRaw.isNullOrBlank()) {
                    val decoded = if (hlsRaw.startsWith("http")) hlsRaw else runCatching {
                        String(Base64.getDecoder().decode(hlsRaw), StandardCharsets.UTF_8)
                    }.getOrNull().orEmpty()
                    if (decoded.startsWith("http")) {
                        return listOf(ExtractedHosterStream(decoded, family, decoded.contains(".m3u8"), defaultHeaders))
                    }
                }
                val tagPayload = Regex(
                    """<script[^>]*type=["']application/json["'][^>]*>\s*\[\s*["']([^"']+)["']\s*]\s*</script>""",
                    RegexOption.IGNORE_CASE
                ).find(html)?.groupValues?.getOrNull(1)
                val decoded = tagPayload?.let(::decodeVoePayload) ?: return emptyList()
                listOf(ExtractedHosterStream(decoded, family, decoded.contains(".m3u8"), defaultHeaders))
            }
            HosterFamily.MP4UPLOAD -> {
                val unpacked = PackerUnpacker.unpack(findPackedBlock(html))
                val src = Regex("""src\s*:\s*"(https?://[^"]+\.mp4[^"]*)"""")
                    .find(unpacked)?.groupValues?.getOrNull(1) ?: return emptyList()
                listOf(ExtractedHosterStream(src, family, false, mapOf("Referer" to "https://www.mp4upload.com/")))
            }
            HosterFamily.VIDMOLY -> {
                val unpacked = PackerUnpacker.unpack(findPackedBlock(html))
                val file = Regex("""file\s*:\s*"([^"]+\.m3u8[^"]*)"""")
                    .find(unpacked)?.groupValues?.getOrNull(1) ?: return emptyList()
                listOf(ExtractedHosterStream(file, family, true, defaultHeaders))
            }
            HosterFamily.OKRU -> {
                val attr = Regex("""data-options="([^"]+)"""").find(html)?.groupValues?.getOrNull(1)
                    ?: return emptyList()
                runCatching {
                    val unescaped = attr
                        .replace("&quot;", "\"")
                        .replace("&#34;", "\"")
                        .replace("&apos;", "'")
                        .replace("&#39;", "'")
                        .replace("&lt;", "<")
                        .replace("&gt;", ">")
                        .replace("&amp;", "&")
                    val opts = Json.parseToJsonElement(unescaped).jsonObject
                    val flashvars = opts["flashvars"] as? JsonObject ?: return@runCatching emptyList()
                    val metaElement = flashvars["metadata"]
                    val meta: JsonObject = when {
                        metaElement is JsonPrimitive && metaElement.contentOrNull.orEmpty().isNotBlank() ->
                            Json.parseToJsonElement(metaElement.content).jsonObject
                        metaElement is JsonObject -> metaElement
                        else -> return@runCatching emptyList()
                    }
                    val hls = meta.optString("hlsManifestUrl")
                    if (hls.startsWith("http")) {
                        return@runCatching listOf(
                            ExtractedHosterStream(hls, family, true, mapOf("Referer" to "https://ok.ru/"))
                        )
                    }
                    val order = listOf("mobile", "lowest", "low", "sd", "hd", "full")
                    val videos = meta["videos"] as? JsonArray ?: return@runCatching emptyList()
                    var bestUrl = ""
                    var bestScore = -1
                    for (element in videos) {
                        val v = element as? JsonObject ?: continue
                        val u = v.optString("url")
                        val n = v.optString("name")
                        val idx = order.indexOf(n)
                        if (u.startsWith("http") && idx >= bestScore) {
                            bestScore = idx
                            bestUrl = u
                        }
                    }
                    if (bestUrl.isNotBlank()) {
                        listOf(ExtractedHosterStream(bestUrl, family, false, mapOf("Referer" to "https://ok.ru/")))
                    } else {
                        emptyList()
                    }
                }.getOrDefault(emptyList())
            }
        }
    }

    private fun findPackedBlock(html: String): String =
        Regex("""eval\(function\(p,a,c,k,e,[dr]\)[\s\S]*?\.split\('\|'\)[^<]*""")
            .find(html)?.value ?: html

    private fun resolveUrl(candidate: String, baseUrl: String): String {
        if (candidate.startsWith("http://") || candidate.startsWith("https://")) return candidate
        return runCatching { URI(baseUrl).resolve(candidate).toString() }.getOrElse { candidate }
    }
}

object StreamProbeHelper {
    fun isValidStreamProbeHead(headText: String, isHls: Boolean): Boolean {
        val trimmed = headText.trimStart()
        if (trimmed.isEmpty()) return false
        if (isHls) return trimmed.startsWith("#EXTM3U")
        if (trimmed.startsWith("<") || trimmed.startsWith("{") || trimmed.startsWith("[")) return false
        return true
    }

    fun probePlayableRangeHead(
        client: OkHttpClient,
        streamUrl: String,
        headers: Map<String, String> = emptyMap()
    ): Boolean {
        val isHls = streamUrl.contains(".m3u8", ignoreCase = true)
        return runCatching {
            val builder = Request.Builder()
                .url(streamUrl)
                .header("Range", "bytes=0-63")
            headers.forEach { (k, v) -> builder.header(k, v) }
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val contentType = resp.header("Content-Type")?.lowercase().orEmpty()
                if (contentType.contains("text/html") || contentType.contains("application/json")) {
                    return@use false
                }
                val source = resp.body?.source() ?: return@use false
                val buf = okio.Buffer()
                source.read(buf, 64L)
                val head = buf.readString(StandardCharsets.ISO_8859_1)
                isValidStreamProbeHead(head, isHls)
            }
        }.getOrDefault(false)
    }
}

class ResolvedStreamCache(
    private val ttlMs: Long = 10 * 60_000L,
    private val maxEntries: Int = 24,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    private data class Entry(
        val fingerprint: String,
        val result: FindAndPlayResult,
        val storedAtMs: Long
    )

    private val lock = Any()
    private val map = LinkedHashMap<String, Entry>(maxEntries, 0.75f, true)

    fun get(key: String, fingerprint: String): FindAndPlayResult? = synchronized(lock) {
        val entry = map[key] ?: return null
        val age = clockMs() - entry.storedAtMs
        if (entry.fingerprint != fingerprint || age < 0L || age >= ttlMs) {
            map.remove(key)
            return null
        }
        entry.result
    }

    fun put(key: String, fingerprint: String, result: FindAndPlayResult) = synchronized(lock) {
        if (map.size >= maxEntries && !map.containsKey(key)) {
            val eldestKey = map.entries.firstOrNull()?.key
            if (eldestKey != null) map.remove(eldestKey)
        }
        map[key] = Entry(fingerprint, result, clockMs())
    }

    fun clear() = synchronized(lock) {
        map.clear()
    }
}

class ProviderCircuitBreaker(
    private val failureThreshold: Int = 3,
    private val cooldownMs: Long = 60_000L,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    private val lock = Any()
    private val failures = HashMap<String, Int>()
    private val openedAt = HashMap<String, Long>()

    fun isOpen(providerId: String): Boolean = synchronized(lock) {
        val opened = openedAt[providerId] ?: return false
        if (clockMs() - opened >= cooldownMs) {
            openedAt.remove(providerId)
            failures.remove(providerId)
            return false
        }
        true
    }

    fun recordSuccess(providerId: String) = synchronized(lock) {
        failures.remove(providerId)
        openedAt.remove(providerId)
    }

    fun recordFailure(providerId: String) = synchronized(lock) {
        val count = (failures[providerId] ?: 0) + 1
        failures[providerId] = count
        if (count >= failureThreshold) {
            openedAt[providerId] = clockMs()
        }
    }
}
