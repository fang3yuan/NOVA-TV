package com.novatv.app.player.iptv

import com.novatv.app.data.model.IptvChannelCategory
import java.io.BufferedReader
import java.io.StringReader
import java.security.MessageDigest

data class ParsedM3uChannel(
    val tvgId: String,
    val name: String,
    val logoUrl: String?,
    val streamUrl: String,
    val normalizedStreamKey: String,
    val category: IptvChannelCategory,
    val rawGroupTitle: String,
    val language: String,
    val country: String,
    val userAgent: String?
)

data class ParsedM3uPlaylist(
    val epgUrl: String?,
    val channels: List<ParsedM3uChannel>,
    val totalEntriesSeen: Int,
    val duplicatesRemoved: Int
)

/**
 * Streaming M3U / M3U8 parser designed to handle massive IPTV playlists on a background dispatcher
 * without loading entire files into concatenated UI strings.
 */
object M3uPlaylistParser {

    private val ATTRIBUTE_REGEX = Regex("""([a-zA-Z0-9_-]+)=["']([^"']*)["']""")

    fun parse(
        rawContent: String,
        categoryHint: IptvChannelCategory? = null,
        languageHint: String? = null
    ): ParsedM3uPlaylist {
        return BufferedReader(StringReader(rawContent)).use { reader ->
            parse(reader, categoryHint, languageHint)
        }
    }

    fun parse(
        reader: BufferedReader,
        categoryHint: IptvChannelCategory? = null,
        languageHint: String? = null
    ): ParsedM3uPlaylist {
        var headerEpgUrl: String? = null
        val dedupedByUrl = LinkedHashMap<String, ParsedM3uChannel>()
        var totalEntriesSeen = 0

        var pendingTvgId = ""
        var pendingTvgName = ""
        var pendingLogo: String? = null
        var pendingGroup = ""
        var pendingLanguage = ""
        var pendingCountry = ""
        var pendingTitle = ""
        var pendingUserAgent: String? = null
        var hasPendingExtInf = false

        fun resetPending() {
            pendingTvgId = ""
            pendingTvgName = ""
            pendingLogo = null
            pendingGroup = ""
            pendingLanguage = ""
            pendingCountry = ""
            pendingTitle = ""
            pendingUserAgent = null
            hasPendingExtInf = false
        }

        reader.forEachLine { rawLine ->
            val line = rawLine.trim().removePrefix("\uFEFF")
            if (line.isEmpty()) return@forEachLine

            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    val attrs = parseAttributes(line)
                    val epgCandidate = attrs["url-tvg"] ?: attrs["x-tvg-url"] ?: attrs["tvg-url"]
                    if (!epgCandidate.isNullOrBlank()) {
                        headerEpgUrl = epgCandidate.split(",").firstOrNull()?.trim()
                    }
                }

                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    resetPending()
                    hasPendingExtInf = true
                    val commaIdx = findDisplayTitleCommaIndex(line)
                    val metaPart = if (commaIdx >= 0) line.substring(0, commaIdx) else line
                    val titlePart = if (commaIdx >= 0 && commaIdx + 1 < line.length) {
                        line.substring(commaIdx + 1).trim()
                    } else {
                        ""
                    }

                    val attrs = parseAttributes(metaPart)
                    pendingTvgId = attrs["tvg-id"].orEmpty().trim()
                    pendingTvgName = attrs["tvg-name"].orEmpty().trim()
                    pendingLogo = attrs["tvg-logo"]?.trim()?.takeIf { isHttpUrl(it) }
                    pendingGroup = attrs["group-title"].orEmpty().trim()
                    pendingLanguage = (attrs["tvg-language"] ?: attrs["language"]).orEmpty().trim()
                    pendingCountry = (attrs["tvg-country"] ?: attrs["country"]).orEmpty().trim()
                        .ifBlank { extractCountryFromTvgId(pendingTvgId) }
                    pendingUserAgent = attrs["http-user-agent"]?.trim()?.takeIf { it.isNotBlank() }
                    pendingTitle = titlePart.ifBlank { pendingTvgName }
                }

                line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                    val grp = line.substringAfter(':', "").trim()
                    if (grp.isNotBlank()) {
                        pendingGroup = grp
                    }
                }

                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(':', "").trim()
                    if (opt.startsWith("http-user-agent=", ignoreCase = true)) {
                        pendingUserAgent = opt.substringAfter('=', "").trim().takeIf { it.isNotBlank() }
                    }
                }

                line.startsWith("#") -> {
                    // Other comment or metadata tag; ignore cleanly
                }

                else -> {
                    val streamUrl = line.trim()
                    if (!isHttpUrl(streamUrl)) {
                        resetPending()
                        return@forEachLine
                    }

                    totalEntriesSeen++
                    val resolvedName = pendingTitle.ifBlank {
                        pendingTvgName.ifBlank { deriveNameFromUrl(streamUrl) }
                    }
                    val resolvedCategory = IptvChannelCategory.fromRaw(
                        rawGroup = pendingGroup,
                        channelName = resolvedName,
                        fallbackHint = categoryHint
                    )
                    val resolvedLanguage = pendingLanguage.ifBlank {
                        languageHint?.takeIf { it.isNotBlank() && it != "Multi" && it != "Global" } ?: "Unspecified"
                    }
                    val normalizedKey = normalizeStreamFingerprint(streamUrl)
                    val candidate = ParsedM3uChannel(
                        tvgId = pendingTvgId,
                        name = resolvedName,
                        logoUrl = pendingLogo,
                        streamUrl = streamUrl,
                        normalizedStreamKey = normalizedKey,
                        category = resolvedCategory,
                        rawGroupTitle = pendingGroup.ifBlank { resolvedCategory.label },
                        language = resolvedLanguage,
                        country = pendingCountry.ifBlank { "Global" },
                        userAgent = pendingUserAgent
                    )

                    val existing = dedupedByUrl[normalizedKey]
                    if (existing == null) {
                        dedupedByUrl[normalizedKey] = candidate
                    } else {
                        dedupedByUrl[normalizedKey] = mergePreferRicher(existing, candidate)
                    }

                    if (hasPendingExtInf) {
                        resetPending()
                    }
                }
            }
        }

        val uniqueList = dedupedByUrl.values.toList()
        return ParsedM3uPlaylist(
            epgUrl = headerEpgUrl,
            channels = uniqueList,
            totalEntriesSeen = totalEntriesSeen,
            duplicatesRemoved = (totalEntriesSeen - uniqueList.size).coerceAtLeast(0)
        )
    }

    private fun extractCountryFromTvgId(tvgId: String): String {
        val beforeAt = tvgId.substringBefore('@').trim()
        val suffix = beforeAt.substringAfterLast('.', "").trim()
        return if (suffix.length == 2 && suffix.all { it.isLetter() }) {
            suffix.uppercase()
        } else {
            ""
        }
    }

    private fun parseAttributes(header: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        ATTRIBUTE_REGEX.findAll(header).forEach { match ->
            val key = match.groupValues[1].lowercase()
            val value = match.groupValues[2]
            map[key] = value
        }
        return map
    }

    /**
     * Finds the comma separating #EXTINF attributes from the channel display name,
     * ignoring commas enclosed within single or double quotes.
     */
    private fun findDisplayTitleCommaIndex(line: String): Int {
        var inDoubleQuotes = false
        var inSingleQuotes = false
        for (i in line.indices) {
            when (line[i]) {
                '"' -> if (!inSingleQuotes) inDoubleQuotes = !inDoubleQuotes
                '\'' -> if (!inDoubleQuotes) inSingleQuotes = !inSingleQuotes
                ',' -> if (!inDoubleQuotes && !inSingleQuotes) return i
            }
        }
        return -1
    }

    private fun mergePreferRicher(
        existing: ParsedM3uChannel,
        incoming: ParsedM3uChannel
    ): ParsedM3uChannel {
        return existing.copy(
            tvgId = existing.tvgId.ifBlank { incoming.tvgId },
            logoUrl = existing.logoUrl ?: incoming.logoUrl,
            language = if (existing.language == "Unspecified") incoming.language else existing.language,
            country = if (existing.country == "Global") incoming.country else existing.country,
            userAgent = existing.userAgent ?: incoming.userAgent,
            category = if (existing.category == IptvChannelCategory.OTHER) incoming.category else existing.category
        )
    }

    fun normalizeStreamFingerprint(streamUrl: String): String {
        val trimmed = streamUrl.trim()
        val digest = MessageDigest.getInstance("SHA-256").digest(trimmed.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    private fun deriveNameFromUrl(url: String): String {
        val segment = url.substringAfterLast('/').substringBefore('?').trim()
        return segment.ifBlank { "Live Channel" }
    }

    private fun isHttpUrl(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
}
