package com.novatv.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.novatv.app.core.navigation.NovaDestination
import com.novatv.app.data.model.AudioMode
import com.novatv.app.data.model.EmptyShelfSlot
import com.novatv.app.data.model.FeaturedShowcaseState
import com.novatv.app.data.model.MetadataLanguage
import com.novatv.app.data.model.ResolutionOption
import com.novatv.app.data.model.ShelfSection
import com.novatv.app.data.model.SubtitleColor
import com.novatv.app.data.model.SubtitleFontSize
import com.novatv.app.data.model.UserPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

interface FoundationRepository {
    val preferences: StateFlow<UserPreferences>
    fun getFeaturedShowcase(): FeaturedShowcaseState
    fun getHomeEmptyShelves(): List<ShelfSection>
    fun updateResolution(option: ResolutionOption)
    fun updateAudioMode(mode: AudioMode)
    fun setAutoFocusNavRail(enabled: Boolean)
    fun setReducedMotion(enabled: Boolean)
    fun setPreferArabicSubtitles(enabled: Boolean)
    fun updateSubtitleFontSize(size: SubtitleFontSize)
    fun updateSubtitleColor(color: SubtitleColor)
    fun updateSubtitleSyncOffsetMs(offsetMs: Long)
    fun updateSubtitleAddonUrl(url: String)
    fun updateMetadataLanguage(language: MetadataLanguage)
    fun setUseAddonMetadata(enabled: Boolean)
    fun setEnableXtreamIntegration(enabled: Boolean)
}

class LocalFoundationRepository(
    context: Context
) : FoundationRepository {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _preferences = MutableStateFlow(loadInitialPreferences())
    override val preferences: StateFlow<UserPreferences> = _preferences.asStateFlow()

    override fun getFeaturedShowcase(): FeaturedShowcaseState {
        return FeaturedShowcaseState(
            eyebrow = "NOVA TV · PHASE 1 FOUNDATION",
            title = "Cinema & Live Television, Built for the Big Screen",
            description = "Your NOVA TV workspace is ready. Connect media catalogs and live channel sources in upcoming phases or tailor playback and remote navigation preferences now.",
            primaryActionLabel = "Open Live TV",
            primaryTarget = NovaDestination.LIVE_TV,
            secondaryActionLabel = "Configure Settings",
            secondaryTarget = NovaDestination.SETTINGS
        )
    }

    override fun getHomeEmptyShelves(): List<ShelfSection> {
        return listOf(
            ShelfSection(
                id = "continue_watching",
                title = "Continue Watching",
                subtitle = "Resume playback from where you left off across devices",
                stateLabel = "Empty",
                slots = listOf(
                    EmptyShelfSlot(
                        id = "cw_slot_1",
                        slotLabel = "Playback Queue",
                        title = "No active sessions",
                        helperText = "Movies and shows you start watching will appear here.",
                        targetDestination = NovaDestination.MOVIES
                    )
                )
            )
        )
    }

    override fun updateResolution(option: ResolutionOption) {
        prefs.edit().putString(KEY_RESOLUTION, option.name).apply()
        _preferences.update { it.copy(preferredResolution = option) }
    }

    override fun updateAudioMode(mode: AudioMode) {
        prefs.edit().putString(KEY_AUDIO_MODE, mode.name).apply()
        _preferences.update { it.copy(audioMode = mode) }
    }

    override fun setAutoFocusNavRail(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_FOCUS_RAIL, enabled).apply()
        _preferences.update { it.copy(autoFocusNavRail = enabled) }
    }

    override fun setReducedMotion(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REDUCED_MOTION, enabled).apply()
        _preferences.update { it.copy(reducedMotion = enabled) }
    }

    override fun setPreferArabicSubtitles(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PREFER_ARABIC, enabled).apply()
        _preferences.update { it.copy(preferArabicSubtitles = enabled) }
    }

    override fun updateSubtitleFontSize(size: SubtitleFontSize) {
        prefs.edit().putString(KEY_SUB_FONT_SIZE, size.name).apply()
        _preferences.update { it.copy(subtitleFontSize = size) }
    }

    override fun updateSubtitleColor(color: SubtitleColor) {
        prefs.edit().putString(KEY_SUB_COLOR, color.name).apply()
        _preferences.update { it.copy(subtitleColor = color) }
    }

    override fun updateSubtitleSyncOffsetMs(offsetMs: Long) {
        val clamped = offsetMs.coerceIn(-10_000L, 10_000L)
        prefs.edit().putLong(KEY_SUB_OFFSET_MS, clamped).apply()
        _preferences.update { it.copy(subtitleSyncOffsetMs = clamped) }
    }

    override fun updateSubtitleAddonUrl(url: String) {
        val cleaned = url.trim().removeSuffix("/")
        prefs.edit().putString(KEY_SUB_ADDON_URL, cleaned).apply()
        _preferences.update { it.copy(subtitleAddonUrl = cleaned) }
    }

    override fun updateMetadataLanguage(language: MetadataLanguage) {
        prefs.edit().putString(KEY_METADATA_LANG, language.name).apply()
        _preferences.update { it.copy(metadataLanguage = language) }
    }

    override fun setUseAddonMetadata(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_USE_ADDON_META, enabled).apply()
        _preferences.update { it.copy(useAddonMetadata = enabled) }
    }

    override fun setEnableXtreamIntegration(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLE_XTREAM, enabled).apply()
        _preferences.update { it.copy(enableXtreamIntegration = enabled) }
    }

    private fun loadInitialPreferences(): UserPreferences {
        val resolutionName = prefs.getString(KEY_RESOLUTION, ResolutionOption.AUTO.name)
        val audioName = prefs.getString(KEY_AUDIO_MODE, AudioMode.AUTO.name)
        val fontSizeName = prefs.getString(KEY_SUB_FONT_SIZE, SubtitleFontSize.MEDIUM.name)
        val colorName = prefs.getString(KEY_SUB_COLOR, SubtitleColor.WHITE.name)
        val langName = prefs.getString(KEY_METADATA_LANG, MetadataLanguage.EN_US.name)
        return UserPreferences(
            preferredResolution = runCatching {
                ResolutionOption.valueOf(resolutionName ?: ResolutionOption.AUTO.name)
            }.getOrDefault(ResolutionOption.AUTO),
            audioMode = runCatching {
                AudioMode.valueOf(audioName ?: AudioMode.AUTO.name)
            }.getOrDefault(AudioMode.AUTO),
            autoFocusNavRail = prefs.getBoolean(KEY_AUTO_FOCUS_RAIL, false),
            reducedMotion = prefs.getBoolean(KEY_REDUCED_MOTION, false),
            preferArabicSubtitles = prefs.getBoolean(KEY_PREFER_ARABIC, true),
            subtitleFontSize = runCatching {
                SubtitleFontSize.valueOf(fontSizeName ?: SubtitleFontSize.MEDIUM.name)
            }.getOrDefault(SubtitleFontSize.MEDIUM),
            subtitleColor = runCatching {
                SubtitleColor.valueOf(colorName ?: SubtitleColor.WHITE.name)
            }.getOrDefault(SubtitleColor.WHITE),
            subtitleSyncOffsetMs = prefs.getLong(KEY_SUB_OFFSET_MS, 0L),
            subtitleAddonUrl = prefs.getString(KEY_SUB_ADDON_URL, "") ?: "",
            metadataLanguage = runCatching {
                MetadataLanguage.valueOf(langName ?: MetadataLanguage.EN_US.name)
            }.getOrDefault(MetadataLanguage.EN_US),
            useAddonMetadata = prefs.getBoolean(KEY_USE_ADDON_META, true),
            enableXtreamIntegration = prefs.getBoolean(KEY_ENABLE_XTREAM, true)
        )
    }

    private companion object {
        const val PREFS_NAME = "nova_tv_preferences"
        const val KEY_RESOLUTION = "preferred_resolution"
        const val KEY_AUDIO_MODE = "audio_mode"
        const val KEY_AUTO_FOCUS_RAIL = "auto_focus_rail"
        const val KEY_REDUCED_MOTION = "reduced_motion"
        const val KEY_PREFER_ARABIC = "prefer_arabic_subtitles"
        const val KEY_SUB_FONT_SIZE = "subtitle_font_size"
        const val KEY_SUB_COLOR = "subtitle_color"
        const val KEY_SUB_OFFSET_MS = "subtitle_sync_offset_ms"
        const val KEY_SUB_ADDON_URL = "subtitle_addon_url"
        const val KEY_METADATA_LANG = "metadata_language"
        const val KEY_USE_ADDON_META = "use_addon_metadata"
        const val KEY_ENABLE_XTREAM = "enable_xtream_integration"
    }
}
