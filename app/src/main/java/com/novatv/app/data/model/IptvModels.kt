package com.novatv.app.data.model

/**
 * Standard Live TV channel organization categories for NOVA TV Phase 4.
 */
enum class IptvChannelCategory(val label: String) {
    SPORTS("الرياضة"),
    NEWS("الأخبار"),
    MOVIES("الأفلام"),
    SERIES("المسلسلات"),
    ENTERTAINMENT("الترفيه"),
    KIDS("الأطفال"),
    MUSIC("الموسيقى"),
    DOCUMENTARY("الوثائقيات"),
    OTHER("أخرى");

    companion object {
        fun fromRaw(rawGroup: String?, channelName: String?, fallbackHint: IptvChannelCategory? = null): IptvChannelCategory {
            val combined = "${rawGroup.orEmpty()} ${channelName.orEmpty()}".lowercase()
            return when {
                combined.containsAny("sport", "football", "soccer", "racing", "tennis", "nba", "ufc", "cricket", "رياض") -> SPORTS
                combined.containsAny("news", "أخبار", "اخبار", "weather", "cnbc", "bloomberg", "cnn", "jazeera", "alarabiya") -> NEWS
                combined.containsAny("movie", "cinema", "film", "أفلام", "افلام", "mbc2", "rotana cinema") -> MOVIES
                combined.containsAny("series", "drama", "مسلسلات", "sitcom", "novela") -> SERIES
                combined.containsAny("kid", "cartoon", "anime", "children", "junior", "spacetoon", "أطفال", "اطفال") -> KIDS
                combined.containsAny("music", "mtv", "hits", "mazzika", "موسيقى", "اغاني", "أغاني", "radio") -> MUSIC
                combined.containsAny("doc", "history", "science", "nature", "wildlife", "discovery", "natgeo", "وثائق") -> DOCUMENTARY
                combined.containsAny("entertain", "general", "variety", "culture", "lifestyle", "cooking", "travel", "mbc", "dubai", "ترفيه") -> ENTERTAINMENT
                fallbackHint != null && fallbackHint != OTHER -> fallbackHint
                else -> OTHER
            }
        }

        private fun String.containsAny(vararg needles: String): Boolean =
            needles.any { this.contains(it) }
    }
}

enum class LiveTvSidebarSection(val label: String) {
    ALL("جميع القنوات"),
    FAVORITES("المفضلة"),
    RECENTLY_WATCHED("شُوهدت مؤخراً")
}

data class IptvOrgPreset(
    val sourceId: String,
    val name: String,
    val url: String,
    val categoryHint: IptvChannelCategory?,
    val languageHint: String,
    val description: String
)

/**
 * Optional public IPTV-org playlists referenced cleanly without assuming every stream works in every region.
 */
object IptvOrgCatalog {
    const val REPOSITORY_URL = "https://github.com/iptv-org/iptv"
    const val CHANNELS_API_URL = "https://iptv-org.github.io/api/channels.json"
    const val ARABIC_SOURCE_ID = "iptv_org_arabic"
    val starterPresetIds: Set<String> = setOf(
        ARABIC_SOURCE_ID,
        "iptv_org_sports",
        "iptv_org_news",
        "iptv_org_movies",
        "iptv_org_series",
        "iptv_org_entertainment",
        "iptv_org_kids"
    )
    const val USAGE_DISCLAIMER =
        "قوائم IPTV-org هي دليل عام للقنوات المتاحة، وقد يختلف توفر البث حسب المنطقة وحقوق البث."

    val presets: List<IptvOrgPreset> = listOf(
        IptvOrgPreset(
            sourceId = "iptv_org_sports",
            name = "IPTV-org · Sports",
            url = "https://iptv-org.github.io/iptv/categories/sports.m3u",
            categoryHint = IptvChannelCategory.SPORTS,
            languageHint = "Multi",
            description = "Publicly listed international sports channels"
        ),
        IptvOrgPreset(
            sourceId = "iptv_org_news",
            name = "IPTV-org · News",
            url = "https://iptv-org.github.io/iptv/categories/news.m3u",
            categoryHint = IptvChannelCategory.NEWS,
            languageHint = "Multi",
            description = "Global news & current affairs broadcasts"
        ),
        IptvOrgPreset(
            sourceId = "iptv_org_movies",
            name = "IPTV-org · Movies",
            url = "https://iptv-org.github.io/iptv/categories/movies.m3u",
            categoryHint = IptvChannelCategory.MOVIES,
            languageHint = "Multi",
            description = "Publicly accessible cinema & film channels"
        ),
        IptvOrgPreset(
            sourceId = "iptv_org_series",
            name = "IPTV-org · Series",
            url = "https://iptv-org.github.io/iptv/categories/series.m3u",
            categoryHint = IptvChannelCategory.SERIES,
            languageHint = "Multi",
            description = "Drama, episodic & classic series streams"
        ),
        IptvOrgPreset(
            sourceId = "iptv_org_entertainment",
            name = "IPTV-org · Entertainment",
            url = "https://iptv-org.github.io/iptv/categories/entertainment.m3u",
            categoryHint = IptvChannelCategory.ENTERTAINMENT,
            languageHint = "Multi",
            description = "General entertainment & variety networks"
        ),
        IptvOrgPreset(
            sourceId = "iptv_org_kids",
            name = "IPTV-org · Kids",
            url = "https://iptv-org.github.io/iptv/categories/kids.m3u",
            categoryHint = IptvChannelCategory.KIDS,
            languageHint = "Multi",
            description = "Family-friendly animation & youth channels"
        ),
        IptvOrgPreset(
            sourceId = "iptv_org_arabic",
            name = "IPTV-org · Arabic",
            url = "https://iptv-org.github.io/iptv/languages/ara.m3u",
            categoryHint = null,
            languageHint = "Arabic",
            description = "Arabic-language channels across categories"
        ),
        IptvOrgPreset(
            sourceId = "iptv_org_full",
            name = "IPTV-org · Full Index",
            url = "https://iptv-org.github.io/iptv/index.m3u",
            categoryHint = null,
            languageHint = "Global",
            description = "Complete public catalog (large playlist, streamed in background)"
        )
    )
}

data class IptvPlaylistSource(
    val sourceId: String,
    val name: String,
    val url: String,
    val isEnabled: Boolean,
    val isBuiltInCatalog: Boolean,
    val categoryHint: String?,
    val epgUrl: String?,
    val channelCount: Int,
    val lastRefreshedEpochMs: Long,
    val lastError: String?
)

data class IptvChannel(
    val channelKey: String,
    val sourceId: String,
    val sourceName: String,
    val tvgId: String,
    val name: String,
    val logoUrl: String?,
    val streamUrl: String,
    val category: IptvChannelCategory,
    val rawGroupTitle: String,
    val language: String,
    val country: String,
    val userAgent: String?,
    val isFavorite: Boolean,
    val lastWatchedAtEpochMs: Long,
    val epgNowTitle: String?,
    val epgNowWindow: String?
)

data class EpgProgram(
    val channelTvgId: String,
    val title: String,
    val description: String,
    val startEpochMs: Long,
    val endEpochMs: Long
) {
    fun formatWindow(): String {
        val formatter = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
        return "${formatter.format(java.util.Date(startEpochMs))} - ${formatter.format(java.util.Date(endEpochMs))}"
    }
}

data class LiveChannelQueueItem(
    val channelKey: String,
    val name: String,
    val categoryLabel: String,
    val language: String,
    val country: String,
    val streamUrl: String,
    val userAgent: String?,
    val epgSummary: String?
)

fun IptvChannel.toQueueItem(): LiveChannelQueueItem {
    val epg = listOfNotNull(
        epgNowTitle?.takeIf { it.isNotBlank() },
        epgNowWindow?.takeIf { it.isNotBlank() }
    ).joinToString(" · ").takeIf { it.isNotBlank() }
    return LiveChannelQueueItem(
        channelKey = channelKey,
        name = name,
        categoryLabel = category.label,
        language = language,
        country = country,
        streamUrl = streamUrl,
        userAgent = userAgent,
        epgSummary = epg
    )
}
