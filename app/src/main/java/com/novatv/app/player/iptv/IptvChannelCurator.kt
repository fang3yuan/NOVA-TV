package com.novatv.app.player.iptv

import com.novatv.app.data.model.IptvChannel
import com.novatv.app.data.model.IptvChannelCategory
import com.novatv.app.data.model.IptvOrgCatalog

/**
 * Curates large public IPTV-org playlists down to essential flagship channels per category
 * plus Arabic channels only, eliminating thousands of redundant, geo-blocked, or broken streams.
 */
object IptvChannelCurator {

    private val EXCLUDED_TITLE_TAGS = listOf(
        "[geo-blocked]",
        "(geo-blocked)",
        "[not 24/7]",
        "(not 24/7)",
        "[offline]",
        "radio ",
        " fm",
        "اذاعة",
        "إذاعة",
        "راديو",
        "test stream",
        "cam "
    )

    private val ARABIC_FLAGSHIP_KEYWORDS = listOf(
        "al jazeera", "aljazeera", "الجزيرة",
        "al arabiya", "alarabiya", "العربية",
        "al hadath", "الحدث",
        "sky news arabia", "سكاي نيوز",
        "asharq", "الشرق",
        "al araby", "العربي",
        "al ekhbariya", "الإخبارية",
        "bbc arabic", "france 24 arabic", "dw arabic", "rt arabic",
        "cnbc arabia", "alghad", "الغد",
        "mbc1", "mbc 1", "mbc2", "mbc 2", "mbc3", "mbc 3", "mbc4", "mbc 4",
        "mbc action", "mbc max", "mbc drama", "mbc masr", "mbc iraq", "mbc bollywood",
        "rotana cinema", "rotana drama", "rotana classic", "rotana khalijiah", "rotana music", "rotana aflam", "rotana comedy",
        "abu dhabi", "أبو ظبي", "abudhabi",
        "dubai tv", "dubai one", "dubai drama", "dubai sports", "dubai zaman", "sama dubai",
        "sharjah", "الشارقة",
        "al kass", "alkass", "الكاس",
        "ssc ", "ontime", "on time", "arryadia", "الرياضية",
        "bein", "beinsports",
        "spacetoon", "سبيس تون", "majid", "ماجد", "cn arabic", "cartoon network arabic",
        "nat geo abu dhabi", "national geographic abu dhabi",
        "saudi", "saudiya", "sbc", "qatar", "oman", "kuwait", "bahrain", "yemen",
        "cbc", "dmc", "al nahar", "al hayah", "on e", "maspero", "nile",
        "lbc", "mtv lebanon", "al jadeed", "2m", "al aoula", "nessma", "royatv", "roya",
        "wanasah", "mazzika", "aghani"
    )

    private val INTERNATIONAL_FLAGSHIP_KEYWORDS = listOf(
        "fifa+", "red bull", "olympic", "eurosport", "nba", "ufc", "motorsport", "tennis channel",
        "bbc news", "bbc world", "cnn", "bloomberg", "cnbc", "euronews", "france 24", "dw ", "reuters", "nhk world", "al jazeera english",
        "plex", "pluto", "rakuten", "filmrise", "popcornflix", "zee", "sony", "star ", "axn",
        "national geographic", "nasa", "discovery", "love nature", "curiosity", "history", "smithsonian",
        "cartoon network", "nickelodeon", "pbs kids", "disney", "babytv", "moonbug", "boomerang",
        "trace", "vevo", "stingray", "mtv", "deluxe music"
    )

    private val RESOLUTION_STRIP_REGEX = Regex("""\s*(\((?:1080p|720p|576p|540p|480p|360p|240p|sd|hd|4k)\)|\[[^\]]*]|\b(?:hd|sd|fhd|uhd|4k)\b|\+1)""", RegexOption.IGNORE_CASE)

    private val ARABIC_FLAGSHIP_REGEXES: List<Regex> = ARABIC_FLAGSHIP_KEYWORDS.map { keyword ->
        val escaped = Regex.escape(keyword.trim()).replace(Regex("""\\s+"""), """\s+""")
        Regex("""(?<![a-z0-9])$escaped(?![a-z0-9])""", RegexOption.IGNORE_CASE)
    }

    private val NON_ARAB_ORIGIN_NAME_REGEX = Regex(
        """\b(romania|romance|bulgaria|poland|hungary|czech|slovakia|ukraine|russia|turkiye|turkey|france|germany|spain|italy|portugal|brazil|mexico|india|pakistan|korea|japan|china|uk|usa)\b""",
        RegexOption.IGNORE_CASE
    )

    private val ARAB_COUNTRY_CODES = setOf(
        "SA", "AE", "EG", "QA", "KW", "BH", "OM", "JO", "LB", "MA",
        "TN", "DZ", "IQ", "SY", "PS", "YE", "SD", "LY", "MR", "SO", "DJ", "KM"
    )

    fun isBuiltInIptvOrgSource(sourceId: String): Boolean =
        sourceId.startsWith("iptv_org_")

    fun isArabic(ch: IptvChannel): Boolean = isArabicChannel(ch)

    fun sortArabicFirst(channels: List<IptvChannel>): List<IptvChannel> {
        if (channels.size <= 1) return channels
        return channels.sortedWith(
            compareBy<IptvChannel> { arabicPriorityTier(it) }
                .thenByDescending { it.isFavorite }
                .thenByDescending { scoreChannel(it) }
        )
    }

    fun curateEnabledChannels(channels: List<IptvChannel>): List<IptvChannel> {
        val customAndXtream = mutableListOf<IptvChannel>()
        val builtIn = mutableListOf<IptvChannel>()

        for (ch in channels) {
            if (isBuiltInIptvOrgSource(ch.sourceId)) {
                builtIn.add(ch)
            } else {
                customAndXtream.add(ch)
            }
        }

        if (builtIn.isEmpty()) return sortArabicFirst(channels)

        val curatedBuiltIn = curateBuiltInList(builtIn)
        // Always keep user favorites and recently watched visible regardless of curation score
        val retainedKeys = curatedBuiltIn.mapTo(HashSet()) { it.channelKey }
        val pinnedHistory = builtIn.filter {
            (it.isFavorite || it.lastWatchedAtEpochMs > 0L) && it.channelKey !in retainedKeys
        }
        return sortArabicFirst(customAndXtream + pinnedHistory + curatedBuiltIn)
    }

    private fun curateBuiltInList(channels: List<IptvChannel>): List<IptvChannel> {
        val cleaned = channels.filterNot { isLowQualityOrBlocked(it) }

        // 1. Deduplicate quality/resolution variants of the same channel name, keeping highest score
        val bestByNormalizedName = LinkedHashMap<String, Pair<IptvChannel, Int>>()
        for (ch in cleaned) {
            val baseKey = normalizeChannelName(ch.name)
            val score = scoreChannel(ch)
            val current = bestByNormalizedName[baseKey]
            if (current == null || score > current.second) {
                bestByNormalizedName[baseKey] = ch to score
            }
        }

        val ranked = bestByNormalizedName.values
            .sortedByDescending { it.second }
            .map { it.first }

        // 2. Partition Arabic channels vs International category channels
        val arabicChannels = ranked.filter { isArabicChannel(it) }
        val nonArabicChannels = ranked.filterNot { isArabicChannel(it) }

        val selected = mutableListOf<IptvChannel>()
        val seenKeys = HashSet<String>()

        // Pick up to MAX_ARABIC_CURATED Arabic channels balanced across every category (up to 16 per category)
        val arabicPerCategory = HashMap<IptvChannelCategory, Int>()
        val overflowArabic = mutableListOf<IptvChannel>()
        for (ch in arabicChannels) {
            if (selected.size >= MAX_ARABIC_CURATED) break
            val catCap = if (ch.category == IptvChannelCategory.OTHER) 10 else MAX_ARABIC_PER_CATEGORY
            val currentCount = arabicPerCategory[ch.category] ?: 0
            if (currentCount < catCap && seenKeys.add(ch.channelKey)) {
                selected.add(ch)
                arabicPerCategory[ch.category] = currentCount + 1
            } else {
                overflowArabic.add(ch)
            }
        }
        for (ch in overflowArabic) {
            if (selected.size >= MAX_ARABIC_CURATED) break
            if (ch.category == IptvChannelCategory.OTHER) continue
            if (seenKeys.add(ch.channelKey)) {
                selected.add(ch)
            }
        }

        // Pick top 8 important international channels per core category (exclude noisy OTHER)
        val perCategoryCounts = HashMap<IptvChannelCategory, Int>()
        for (ch in nonArabicChannels) {
            if (ch.category == IptvChannelCategory.OTHER) continue
            val currentCount = perCategoryCounts[ch.category] ?: 0
            if (currentCount >= MAX_NON_ARABIC_PER_CATEGORY) continue
            if (seenKeys.add(ch.channelKey)) {
                selected.add(ch)
                perCategoryCounts[ch.category] = currentCount + 1
            }
        }

        return selected
    }

    private fun isLowQualityOrBlocked(ch: IptvChannel): Boolean {
        val lowerName = ch.name.lowercase()
        val lowerGroup = ch.rawGroupTitle.lowercase()
        if (EXCLUDED_TITLE_TAGS.any { lowerName.contains(it) }) return true
        if (lowerGroup.contains("radio") || lowerGroup.contains("shop") || lowerGroup.contains("adult") || lowerGroup.contains("xxx")) {
            return true
        }
        return false
    }

    private fun matchesArabicHint(text: String): Boolean =
        text.isNotBlank() && ARABIC_FLAGSHIP_REGEXES.any { it.containsMatchIn(text) }

    private fun hasExplicitNonArabOrigin(ch: IptvChannel): Boolean {
        val cc = ch.country.trim().uppercase()
        if (cc.length == 2 && cc != "XX" && cc !in ARAB_COUNTRY_CODES) return true
        return NON_ARAB_ORIGIN_NAME_REGEX.containsMatchIn(ch.name)
    }

    private fun isArabicChannel(ch: IptvChannel): Boolean {
        if (ch.sourceId == IptvOrgCatalog.ARABIC_SOURCE_ID) return true
        val haystack = "${ch.name} ${ch.rawGroupTitle}"
        if (haystack.any { it in '\u0600'..'\u06FF' }) return true
        if (matchesArabicHint(haystack)) return true
        if (ch.country.trim().uppercase() in ARAB_COUNTRY_CODES) return true
        if (hasExplicitNonArabOrigin(ch)) return false
        return ch.language.contains("arab", ignoreCase = true) ||
            ch.language.equals("ara", ignoreCase = true) ||
            ch.language.equals("ar", ignoreCase = true)
    }

    private fun arabicPriorityTier(ch: IptvChannel): Int {
        if (!isArabicChannel(ch)) return 3
        val haystack = "${ch.name} ${ch.rawGroupTitle}"
        val isEnglishBranch = Regex("""\benglish\b""", RegexOption.IGNORE_CASE).containsMatchIn(haystack)
        if (haystack.any { it in '\u0600'..'\u06FF' }) return 0
        if (!isEnglishBranch && matchesArabicHint(haystack)) return 0
        if (!isEnglishBranch) return 1
        return 2
    }

    private fun normalizeChannelName(name: String): String {
        val stripped = RESOLUTION_STRIP_REGEX.replace(name, " ")
            .lowercase()
            .replace(Regex("""\s+"""), " ")
            .trim()
        return stripped.ifBlank { name.lowercase().trim() }
    }

    private fun scoreChannel(ch: IptvChannel): Int {
        var score = 0
        val lower = ch.name.lowercase()
        val haystack = "${ch.name} ${ch.rawGroupTitle}"

        if (isArabicChannel(ch)) score += 160
        if (matchesArabicHint(haystack)) score += 140
        if (INTERNATIONAL_FLAGSHIPS_SCORE_CHECK(lower)) score += 95

        if (ch.streamUrl.startsWith("https://", ignoreCase = true)) score += 30
        if (!ch.logoUrl.isNullOrBlank()) score += 20
        if (ch.tvgId.isNotBlank()) score += 10
        if (ch.category != IptvChannelCategory.OTHER) score += 15
        if (lower.contains("1080") || lower.contains(" hd")) score += 12
        else if (lower.contains("720")) score += 8
        if (ch.isFavorite) score += 200
        if (ch.lastWatchedAtEpochMs > 0L) score += 100
        return score
    }

    private fun INTERNATIONAL_FLAGSHIPS_SCORE_CHECK(lower: String): Boolean =
        INTERNATIONAL_FLAGSHIP_KEYWORDS.any { lower.contains(it) }

    private const val MAX_ARABIC_CURATED = 120
    private const val MAX_ARABIC_PER_CATEGORY = 16
    private const val MAX_NON_ARABIC_PER_CATEGORY = 8
}
