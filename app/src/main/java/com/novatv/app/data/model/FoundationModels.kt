package com.novatv.app.data.model

import com.novatv.app.core.navigation.NovaDestination

data class FeaturedShowcaseState(
    val eyebrow: String,
    val title: String,
    val description: String,
    val primaryActionLabel: String,
    val primaryTarget: NovaDestination,
    val secondaryActionLabel: String,
    val secondaryTarget: NovaDestination
)

data class EmptyShelfSlot(
    val id: String,
    val slotLabel: String,
    val title: String,
    val helperText: String,
    val targetDestination: NovaDestination
)

data class ShelfSection(
    val id: String,
    val title: String,
    val subtitle: String,
    val stateLabel: String,
    val slots: List<EmptyShelfSlot>
)

enum class ResolutionOption(val label: String) {
    AUTO("تلقائي (حسب الشاشة)"),
    UHD_4K("4K فائق الدقة"),
    FHD_1080P("1080p دقة عالية")
}

enum class AudioMode(val label: String) {
    AUTO("تلقائي"),
    STEREO("ستيريو PCM"),
    SURROUND("صوت محيطي Dolby Digital Plus")
}

enum class SubtitleFontSize(val label: String, val sizeSp: Float) {
    SMALL("صغير", 20f),
    MEDIUM("متوسط", 26f),
    LARGE("كبير", 32f),
    EXTRA_LARGE("كبير جداً", 38f)
}

enum class SubtitleColor(val label: String, val argbHex: Long) {
    WHITE("أبيض ناصع", 0xFFF4F3FA),
    WARM_GOLD("ذهبي سينمائي", 0xFFFFD86B),
    SOFT_VIOLET("بنفسجي هادئ", 0xFFD8CAFF),
    CYAN("سماوي بارد", 0xFF7CE8FF)
}

enum class MetadataLanguage(val code: String, val label: String) {
    EN_US("en-US", "الإنجليزية (US)"),
    AR_SA("ar-SA", "العربية"),
    FR_FR("fr-FR", "الفرنسية"),
    ES_ES("es-ES", "الإسبانية")
}

data class UserPreferences(
    val preferredResolution: ResolutionOption = ResolutionOption.AUTO,
    val autoFocusNavRail: Boolean = false,
    val reducedMotion: Boolean = false,
    val audioMode: AudioMode = AudioMode.AUTO,
    val preferArabicSubtitles: Boolean = true,
    val subtitleFontSize: SubtitleFontSize = SubtitleFontSize.MEDIUM,
    val subtitleColor: SubtitleColor = SubtitleColor.WHITE,
    val subtitleSyncOffsetMs: Long = 0L,
    val subtitleAddonUrl: String = "",
    val metadataLanguage: MetadataLanguage = MetadataLanguage.EN_US,
    val useAddonMetadata: Boolean = true,
    val enableXtreamIntegration: Boolean = true
)
