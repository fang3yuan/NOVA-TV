package com.novatv.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.novatv.app.BuildConfig
import com.novatv.app.data.model.AudioMode
import com.novatv.app.data.model.InstalledAddon
import com.novatv.app.data.model.IptvOrgPreset
import com.novatv.app.data.model.IptvPlaylistSource
import com.novatv.app.data.model.MetadataLanguage
import com.novatv.app.data.model.ResolutionOption
import com.novatv.app.data.model.SubtitleColor
import com.novatv.app.data.model.SubtitleFontSize
import com.novatv.app.data.model.UserPreferences
import com.novatv.app.data.model.XtreamState
import com.novatv.app.data.repository.AddonRepository
import com.novatv.app.data.repository.CacheRepository
import com.novatv.app.data.repository.FoundationRepository
import com.novatv.app.data.repository.IptvRepository
import com.novatv.app.data.repository.NovaCacheSnapshot
import com.novatv.app.data.repository.XtreamRepository
import com.novatv.app.network.NetworkClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class SettingsSection(val label: String) {
    METADATA("إعدادات الدليل والمعلومات"),
    PLAYLISTS("إدارة قوائم القنوات"),
    ADDONS("إدارة الإضافات"),
    XTREAM("إعدادات Xtream"),
    SUBTITLES("تفضيلات الترجمة"),
    PLAYER("إعدادات المشغل"),
    CACHE("الذاكرة المؤقتة"),
    LANGUAGE("اللغة"),
    ABOUT("حول نوفا TV")
}

data class SettingsUiState(
    val selectedSection: SettingsSection = SettingsSection.METADATA,
    val preferences: UserPreferences = UserPreferences(),
    val isNetworkConnected: Boolean = false,
    val hasTmdbCredentials: Boolean = false,
    val hasOpenSubtitlesCredentials: Boolean = false,
    val addons: List<InstalledAddon> = emptyList(),
    val isAddonBusy: Boolean = false,
    val addonFeedback: String? = null,
    val playlists: List<IptvPlaylistSource> = emptyList(),
    val isPlaylistBusy: Boolean = false,
    val playlistFeedback: String? = null,
    val xtreamState: XtreamState = XtreamState(),
    val xtreamFeedback: String? = null,
    val cacheSnapshot: NovaCacheSnapshot = NovaCacheSnapshot(),
    val cacheFeedback: String? = null,
    val appId: String = BuildConfig.APPLICATION_ID,
    val versionName: String = BuildConfig.VERSION_NAME
)

class SettingsViewModel(
    private val foundationRepository: FoundationRepository,
    private val networkClient: NetworkClient,
    private val addonRepository: AddonRepository? = null,
    private val xtreamRepository: XtreamRepository? = null,
    private val iptvRepository: IptvRepository? = null,
    private val cacheRepository: CacheRepository? = null
) : ViewModel() {

    private data class SettingsActionState(
        val selectedSection: SettingsSection = SettingsSection.METADATA,
        val isAddonBusy: Boolean = false,
        val addonFeedback: String? = null,
        val isPlaylistBusy: Boolean = false,
        val playlistFeedback: String? = null,
        val xtreamFeedback: String? = null,
        val cacheSnapshot: NovaCacheSnapshot = NovaCacheSnapshot(),
        val cacheFeedback: String? = null
    )

    private val actionState = MutableStateFlow(SettingsActionState())

    private val addonsFlow: Flow<List<InstalledAddon>> =
        addonRepository?.observeAddons() ?: flowOf(emptyList())

    private val playlistsFlow: Flow<List<IptvPlaylistSource>> =
        iptvRepository?.observePlaylists() ?: flowOf(emptyList())

    private val xtreamFlow: Flow<XtreamState> =
        xtreamRepository?.state ?: flowOf(XtreamState())

    val uiState: StateFlow<SettingsUiState> = combine(
        foundationRepository.preferences,
        addonsFlow,
        playlistsFlow,
        xtreamFlow,
        actionState
    ) { prefs, addons, playlists, xtream, actions ->
        SettingsUiState(
            selectedSection = actions.selectedSection,
            preferences = prefs,
            isNetworkConnected = networkClient.isNetworkAvailable(),
            hasTmdbCredentials = networkClient.hasTmdbCredentials(),
            hasOpenSubtitlesCredentials = networkClient.hasOpenSubtitlesCredentials(),
            addons = addons,
            isAddonBusy = actions.isAddonBusy,
            addonFeedback = actions.addonFeedback,
            playlists = playlists,
            isPlaylistBusy = actions.isPlaylistBusy,
            playlistFeedback = actions.playlistFeedback,
            xtreamState = xtream,
            xtreamFeedback = actions.xtreamFeedback,
            cacheSnapshot = actions.cacheSnapshot,
            cacheFeedback = actions.cacheFeedback
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(
            preferences = foundationRepository.preferences.value,
            isNetworkConnected = networkClient.isNetworkAvailable(),
            hasTmdbCredentials = networkClient.hasTmdbCredentials(),
            hasOpenSubtitlesCredentials = networkClient.hasOpenSubtitlesCredentials()
        )
    )

    init {
        refreshCacheStats()
        viewModelScope.launch {
            iptvRepository?.ensurePresetsSeeded()
        }
    }

    fun selectSection(section: SettingsSection) {
        actionState.value = actionState.value.copy(selectedSection = section)
        if (section == SettingsSection.CACHE) {
            refreshCacheStats()
        }
    }

    // --- Display & Player ---

    fun cycleResolution() {
        val entries = ResolutionOption.entries
        val currentIndex = entries.indexOf(uiState.value.preferences.preferredResolution)
        foundationRepository.updateResolution(entries[(currentIndex + 1) % entries.size])
    }

    fun cycleAudioMode() {
        val entries = AudioMode.entries
        val currentIndex = entries.indexOf(uiState.value.preferences.audioMode)
        foundationRepository.updateAudioMode(entries[(currentIndex + 1) % entries.size])
    }

    fun toggleAutoFocusNavRail() {
        foundationRepository.setAutoFocusNavRail(!uiState.value.preferences.autoFocusNavRail)
    }

    fun toggleReducedMotion() {
        foundationRepository.setReducedMotion(!uiState.value.preferences.reducedMotion)
    }

    // --- Metadata & Language ---

    fun toggleUseAddonMetadata() {
        foundationRepository.setUseAddonMetadata(!uiState.value.preferences.useAddonMetadata)
    }

    fun cycleMetadataLanguage() {
        val entries = MetadataLanguage.entries
        val currentIndex = entries.indexOf(uiState.value.preferences.metadataLanguage)
        foundationRepository.updateMetadataLanguage(entries[(currentIndex + 1) % entries.size])
    }

    fun togglePreferArabicSubtitles() {
        foundationRepository.setPreferArabicSubtitles(!uiState.value.preferences.preferArabicSubtitles)
    }

    fun cycleSubtitleFontSize() {
        val entries = SubtitleFontSize.entries
        val currentIndex = entries.indexOf(uiState.value.preferences.subtitleFontSize)
        foundationRepository.updateSubtitleFontSize(entries[(currentIndex + 1) % entries.size])
    }

    fun cycleSubtitleColor() {
        val entries = SubtitleColor.entries
        val currentIndex = entries.indexOf(uiState.value.preferences.subtitleColor)
        foundationRepository.updateSubtitleColor(entries[(currentIndex + 1) % entries.size])
    }

    fun adjustSubtitleSyncOffset(deltaMs: Long) {
        foundationRepository.updateSubtitleSyncOffsetMs(
            uiState.value.preferences.subtitleSyncOffsetMs + deltaMs
        )
    }

    fun resetSubtitleSyncOffset() {
        foundationRepository.updateSubtitleSyncOffsetMs(0L)
    }

    fun updateSubtitleAddonUrl(url: String) {
        foundationRepository.updateSubtitleAddonUrl(url)
    }

    // --- Stremio Addon Manager ---

    fun addStremioAddon(rawUrl: String) {
        val repo = addonRepository ?: return
        viewModelScope.launch {
            actionState.value = actionState.value.copy(
                isAddonBusy = true,
                addonFeedback = null
            )
            repo.addAddon(rawUrl).fold(
                onSuccess = { addon ->
                    actionState.value = actionState.value.copy(
                        isAddonBusy = false,
                        addonFeedback = "تمت إضافة ${addon.name} (الإصدار ${addon.version})."
                    )
                },
                onFailure = { err ->
                    actionState.value = actionState.value.copy(
                        isAddonBusy = false,
                        addonFeedback = err.message ?: "تعذر تثبيت الإضافة."
                    )
                }
            )
        }
    }

    fun toggleAddonEnabled(addonUrl: String, enabled: Boolean) {
        val repo = addonRepository ?: return
        viewModelScope.launch {
            repo.setAddonEnabled(addonUrl, enabled)
        }
    }

    fun refreshAddon(addonUrl: String) {
        val repo = addonRepository ?: return
        viewModelScope.launch {
            actionState.value = actionState.value.copy(isAddonBusy = true, addonFeedback = null)
            repo.refreshAddon(addonUrl).fold(
                onSuccess = { addon ->
                    actionState.value = actionState.value.copy(
                        isAddonBusy = false,
                        addonFeedback = "تم التحقق من ${addon.name} (الإصدار ${addon.version})."
                    )
                },
                onFailure = { err ->
                    actionState.value = actionState.value.copy(
                        isAddonBusy = false,
                        addonFeedback = err.message ?: "ملف الإضافة غير متاح."
                    )
                }
            )
        }
    }

    fun removeAddon(addonUrl: String) {
        val repo = addonRepository ?: return
        viewModelScope.launch {
            repo.removeAddon(addonUrl)
            actionState.value = actionState.value.copy(addonFeedback = "تمت إزالة الإضافة.")
        }
    }

    // --- Playlist Manager ---

    fun addCustomPlaylist(name: String, url: String) {
        val repo = iptvRepository ?: return
        viewModelScope.launch {
            actionState.value = actionState.value.copy(isPlaylistBusy = true, playlistFeedback = null)
            repo.addCustomPlaylist(name, url).fold(
                onSuccess = { summary ->
                    actionState.value = actionState.value.copy(
                        isPlaylistBusy = false,
                        playlistFeedback = "تم تحميل ${summary.channelCount} قناة (تم تخطي ${summary.duplicatesRemoved} مكررة)."
                    )
                },
                onFailure = { err ->
                    actionState.value = actionState.value.copy(
                        isPlaylistBusy = false,
                        playlistFeedback = err.message ?: "تعذر إضافة القائمة."
                    )
                }
            )
        }
    }

    fun togglePlaylistEnabled(sourceId: String, enabled: Boolean) {
        val repo = iptvRepository ?: return
        viewModelScope.launch {
            actionState.value = actionState.value.copy(isPlaylistBusy = true, playlistFeedback = null)
            repo.setPlaylistEnabled(sourceId, enabled)
            actionState.value = actionState.value.copy(isPlaylistBusy = false)
        }
    }

    fun enablePresetPlaylist(preset: IptvOrgPreset) {
        val repo = iptvRepository ?: return
        viewModelScope.launch {
            actionState.value = actionState.value.copy(isPlaylistBusy = true, playlistFeedback = null)
            repo.enablePresetPlaylist(preset).fold(
                onSuccess = { summary ->
                    actionState.value = actionState.value.copy(
                        isPlaylistBusy = false,
                        playlistFeedback = "${preset.name}: تمت مزامنة ${summary.channelCount} قناة."
                    )
                },
                onFailure = { err ->
                    actionState.value = actionState.value.copy(
                        isPlaylistBusy = false,
                        playlistFeedback = err.message ?: "تعذر تحميل ${preset.name}."
                    )
                }
            )
        }
    }

    fun refreshPlaylist(sourceId: String) {
        val repo = iptvRepository ?: return
        viewModelScope.launch {
            actionState.value = actionState.value.copy(isPlaylistBusy = true, playlistFeedback = null)
            repo.refreshPlaylist(sourceId).fold(
                onSuccess = { summary ->
                    actionState.value = actionState.value.copy(
                        isPlaylistBusy = false,
                        playlistFeedback = "تم التحديث (${summary.channelCount} قناة)."
                    )
                },
                onFailure = { err ->
                    actionState.value = actionState.value.copy(
                        isPlaylistBusy = false,
                        playlistFeedback = err.message ?: "فشل تحديث القائمة."
                    )
                }
            )
        }
    }

    fun removePlaylist(sourceId: String) {
        val repo = iptvRepository ?: return
        viewModelScope.launch {
            repo.removePlaylist(sourceId)
            actionState.value = actionState.value.copy(playlistFeedback = "تمت إزالة القائمة.")
        }
    }

    // --- Xtream Codes Configuration ---

    fun configureXtreamAccount(serverUrl: String, username: String, password: String) {
        val repo = xtreamRepository ?: return
        viewModelScope.launch {
            actionState.value = actionState.value.copy(xtreamFeedback = null)
            repo.configureAndSyncLive(serverUrl, username, password).fold(
                onSuccess = { info ->
                    foundationRepository.setEnableXtreamIntegration(true)
                    actionState.value = actionState.value.copy(
                        xtreamFeedback = "تم الاتصال باسم ${info.username} (${info.status})."
                    )
                },
                onFailure = { err ->
                    actionState.value = actionState.value.copy(
                        xtreamFeedback = err.message ?: "فشل التحقق من حساب Xtream."
                    )
                }
            )
        }
    }

    fun testXtreamConnection() {
        val repo = xtreamRepository ?: return
        viewModelScope.launch {
            repo.testExistingConnection().fold(
                onSuccess = { info ->
                    actionState.value = actionState.value.copy(
                        xtreamFeedback = "الحساب نشط (${info.activeConnections}/${info.maxConnections} اتصالات)."
                    )
                },
                onFailure = { err ->
                    actionState.value = actionState.value.copy(
                        xtreamFeedback = err.message ?: "فشل اختبار الاتصال."
                    )
                }
            )
        }
    }

    fun syncXtreamLive() {
        val repo = xtreamRepository ?: return
        viewModelScope.launch {
            repo.syncLiveChannels().fold(
                onSuccess = { count ->
                    actionState.value = actionState.value.copy(
                        xtreamFeedback = "تمت مزامنة $count قناة مباشرة."
                    )
                },
                onFailure = { err ->
                    actionState.value = actionState.value.copy(
                        xtreamFeedback = err.message ?: "تعذر مزامنة قنوات Xtream."
                    )
                }
            )
        }
    }

    fun toggleXtreamEnabled(enabled: Boolean) {
        val repo = xtreamRepository ?: return
        viewModelScope.launch {
            repo.setEnabled(enabled)
            foundationRepository.setEnableXtreamIntegration(enabled)
        }
    }

    fun clearXtreamCredentials() {
        val repo = xtreamRepository ?: return
        viewModelScope.launch {
            repo.clearCredentials()
            actionState.value = actionState.value.copy(
                xtreamFeedback = "تم مسح بيانات Xtream بأمان."
            )
        }
    }

    // --- Cache Controls ---

    fun refreshCacheStats() {
        val repo = cacheRepository ?: return
        viewModelScope.launch {
            val snap = repo.getSnapshot()
            actionState.value = actionState.value.copy(cacheSnapshot = snap)
        }
    }

    fun clearCatalogCache() {
        val repo = cacheRepository ?: return
        viewModelScope.launch {
            repo.clearCatalogCache()
            val snap = repo.getSnapshot()
            actionState.value = actionState.value.copy(
                cacheSnapshot = snap,
                cacheFeedback = "تم مسح الذاكرة المؤقتة للدليل."
            )
        }
    }

    fun clearWatchHistory() {
        val repo = cacheRepository ?: return
        viewModelScope.launch {
            repo.clearWatchProgress()
            repo.clearRecentlyViewed()
            val snap = repo.getSnapshot()
            actionState.value = actionState.value.copy(
                cacheSnapshot = snap,
                cacheFeedback = "تم مسح سجل المشاهدة والمحتوى الأخير."
            )
        }
    }

    fun clearAllCaches() {
        val repo = cacheRepository ?: return
        viewModelScope.launch {
            repo.clearAll()
            val snap = repo.getSnapshot()
            actionState.value = actionState.value.copy(
                cacheSnapshot = snap,
                cacheFeedback = "تم مسح جميع الملفات المؤقتة وسجل المشاهدة."
            )
        }
    }
}
