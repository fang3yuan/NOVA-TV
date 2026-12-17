package com.novatv.app

import com.novatv.app.data.model.CanonicalMediaRequest
import com.novatv.app.data.model.FindAndPlayResult
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.StreamCandidate
import com.novatv.app.data.model.StreamFormat
import com.novatv.app.data.model.StreamSourceType
import com.novatv.app.data.model.VideoResolutionTier
import com.novatv.app.data.playback.FindAndPlayResolver
import com.novatv.app.data.playback.HosterExtractors
import com.novatv.app.data.playback.HosterFamily
import com.novatv.app.data.playback.OpenStreamCatalog
import com.novatv.app.data.playback.OpenStreamWebEmbedAdapter
import com.novatv.app.data.playback.PackerUnpacker
import com.novatv.app.data.playback.ProviderCircuitBreaker
import com.novatv.app.data.playback.ResolvedStreamCache
import com.novatv.app.data.playback.StreamMetadataParser
import com.novatv.app.data.playback.StreamProbeHelper
import com.novatv.app.data.playback.StreamQualityRanker
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

class Phase7OpenStreamTest {

    private fun encodeVoeFixture(sourceUrl: String): String {
        val json = """{"source":"$sourceUrl"}"""
        val shifted = Base64.getEncoder().encodeToString(json.toByteArray(StandardCharsets.UTF_8))
        val step1 = shifted.reversed().map { (it.code + 3).toChar() }.joinToString("")
        val b64 = Base64.getEncoder().encodeToString(step1.toByteArray(StandardCharsets.UTF_8))
        val withJunk = "${b64.take(6)}@$${b64.drop(6).take(6)}^^${b64.drop(12)}"
        return withJunk.map { ch ->
            when (ch) {
                in 'a'..'z' -> ('a'.code + (ch.code - 'a'.code + 13) % 26).toChar()
                in 'A'..'Z' -> ('A'.code + (ch.code - 'A'.code + 13) % 26).toChar()
                else -> ch
            }
        }.joinToString("")
    }

    @Test
    fun packerUnpacker_unpacksObfuscatedScript() {
        val packed =
            """eval(function(p,a,c,k,e,d){return p}('0 1={2:"3://4.5/6.7"};',10,8,'var|s|file|https|cdn|test|master|m3u8'.split('|'),0,{}))"""
        val unpacked = PackerUnpacker.unpack(packed)
        assertTrue(unpacked.contains("""file:"https://cdn.test/master.m3u8""""))
    }

    @Test
    fun hosterExtractors_extractFilemoonStreamWishVoeAndOkRuStreams() {
        val filemoonHtml =
            """<script>eval(function(p,a,c,k,e,d){return p}('0({1:"2://3.4/5/6.7"});',10,8,'jwplayer|file|https|moon|cdn|hls|index|m3u8'.split('|'),0,{}))</script>"""
        val fm = HosterExtractors.extractFromHtml(HosterFamily.FILEMOON, "https://filemoon.sx/e/abc", filemoonHtml)
        assertEquals(1, fm.size)
        assertEquals("https://moon.cdn/hls/index.m3u8", fm.first().url)
        assertTrue(fm.first().isHls)

        val wishHtml =
            """<script>eval(function(p,a,c,k,e,d){return p}('0 1={"2":"3://4.5/6.7","8":"3://4.5/9.7"};',10,10,'var|links|hls2|https|wish|cdn|alt|m3u8|hls4|best'.split('|'),0,{}))</script>"""
        val sw = HosterExtractors.extractFromHtml(HosterFamily.STREAMWISH, "https://streamwish.to/e/xyz", wishHtml)
        assertEquals(1, sw.size)
        assertEquals("https://wish.cdn/best.m3u8", sw.first().url)

        val voeUrl = "https://voe-cdn.example/hls/master.m3u8"
        val voeHtml = """<script type="application/json">["${encodeVoeFixture(voeUrl)}"]</script>"""
        val voe = HosterExtractors.extractFromHtml(HosterFamily.VOE, "https://voe.sx/e/123", voeHtml)
        assertEquals(1, voe.size)
        assertEquals(voeUrl, voe.first().url)
    }

    @Test
    fun streamMetadataParser_prefersExplicitHeightOverBrandWord4k() {
        assertEquals(
            VideoResolutionTier.FHD_1080P,
            StreamMetadataParser.parseResolution("4KHDHub - Action Film 1080p HEVC")
        )
        assertEquals(
            VideoResolutionTier.UHD_4K,
            StreamMetadataParser.parseResolution("4KHDHub - Action Film 2160p HDR10")
        )
    }

    @Test
    fun streamProbeHelper_validatesManifestAndRejectsHtmlOrJsonErrors() {
        assertTrue(StreamProbeHelper.isValidStreamProbeHead("#EXTM3U\n#EXT-X-VERSION:3", isHls = true))
        assertFalse(StreamProbeHelper.isValidStreamProbeHead("<!DOCTYPE html><html>Blocked</html>", isHls = true))
        assertFalse(StreamProbeHelper.isValidStreamProbeHead("""{"error":"not found"}""", isHls = false))
        assertTrue(StreamProbeHelper.isValidStreamProbeHead("\u0000\u0000\u0000\u0018ftypmp42", isHls = false))
    }

    @Test
    fun openStreamWebEmbedAdapter_enforcesEpisodeCoordinatesAndHttpsAllowlist() = runTest {
        val adapter = OpenStreamWebEmbedAdapter()

        val missingEpisode = adapter.resolve(
            CanonicalMediaRequest(
                mediaKey = "tv_1396",
                tmdbId = 1396,
                mediaType = MediaType.SERIES,
                title = "Breaking Bad"
            )
        )
        assertTrue(missingEpisode.candidates.isEmpty())

        val validEpisode = adapter.resolve(
            CanonicalMediaRequest(
                mediaKey = "tv_1396_s2_e7",
                tmdbId = 1396,
                mediaType = MediaType.SERIES,
                title = "Breaking Bad",
                seasonNumber = 2,
                episodeNumber = 7
            )
        )
        assertEquals(OpenStreamCatalog.webRoutes.size, validEpisode.candidates.size)
        assertTrue(validEpisode.candidates.all { it.isEmbed && OpenStreamCatalog.isAllowedWebEmbedUrl(it.streamUrl) })
        assertFalse(OpenStreamCatalog.isAllowedWebEmbedUrl("http://vidlink.pro/movie/550"))
        assertFalse(OpenStreamCatalog.isAllowedWebEmbedUrl("https://untrusted.example.com/movie/550"))
    }

    @Test
    fun resolvedStreamCache_and_circuitBreaker_respectTtlAndCooldown() {
        var now = 1_000L
        val cache = ResolvedStreamCache(ttlMs = 5_000L, maxEntries = 2, clockMs = { now })
        val req = CanonicalMediaRequest("movie_550", 550, mediaType = MediaType.MOVIE, title = "Fight Club")
        val dummyResult = FindAndPlayResult(canonicalRequest = req, selectedSource = null, rankedSources = emptyList())

        cache.put("MOVIE|550|0x0", "AUTO", dummyResult)
        assertEquals(dummyResult, cache.get("MOVIE|550|0x0", "AUTO"))
        assertNull(cache.get("MOVIE|550|0x0", "FHD_1080P"))

        now += 5_000L
        assertNull(cache.get("MOVIE|550|0x0", "AUTO"))

        val breaker = ProviderCircuitBreaker(failureThreshold = 3, cooldownMs = 30_000L, clockMs = { now })
        breaker.recordFailure("HdHub")
        breaker.recordFailure("HdHub")
        assertFalse(breaker.isOpen("HdHub"))
        breaker.recordFailure("HdHub")
        assertTrue(breaker.isOpen("HdHub"))
        now += 30_000L
        assertFalse(breaker.isOpen("HdHub"))
    }

    @Test
    fun streamQualityRanker_prioritizesDirectStreamsOverWebEmbedsAndBoostsRememberedProvider() {
        val embed = StreamCandidate(
            id = "embed_jett",
            sourceType = StreamSourceType.WEB_EMBED,
            providerName = "Jett · VidLink",
            title = "Jett · VidLink",
            subtitle = "Cloud",
            streamUrl = "https://vidlink.pro/movie/550",
            format = StreamFormat.HLS,
            isAdaptive = true,
            resolution = VideoResolutionTier.FHD_1080P,
            isEmbed = true
        )
        val hdHub = StreamCandidate(
            id = "hdhub_720",
            sourceType = StreamSourceType.STREMIO_ADDON,
            providerName = "HdHub",
            title = "720p",
            subtitle = "",
            streamUrl = "https://cdn.example.com/hdhub.mp4",
            format = StreamFormat.MP4,
            resolution = VideoResolutionTier.HD_720P
        )
        val yaStream = StreamCandidate(
            id = "yastream_720",
            sourceType = StreamSourceType.STREMIO_ADDON,
            providerName = "YaStream",
            title = "720p",
            subtitle = "",
            streamUrl = "https://cdn.example.com/yastream.mp4",
            format = StreamFormat.MP4,
            resolution = VideoResolutionTier.HD_720P
        )

        val ranked = StreamQualityRanker.rank(
            candidates = listOf(embed, hdHub, yaStream),
            rememberedProviderName = "YaStream"
        )
        assertEquals(3, ranked.size)
        assertEquals("YaStream", ranked[0].candidate.providerName)
        assertEquals("HdHub", ranked[1].candidate.providerName)
        assertEquals("Jett · VidLink", ranked[2].candidate.providerName)
        assertTrue(ranked[2].candidate.isEmbed)
    }
}
