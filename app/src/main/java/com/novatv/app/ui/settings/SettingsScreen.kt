package com.novatv.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Text
import com.novatv.app.core.theme.NovaColors
import com.novatv.app.core.ui.NovaAccentTag
import com.novatv.app.core.ui.NovaBrandMark
import com.novatv.app.core.ui.NovaPrimaryButton
import com.novatv.app.core.ui.NovaSecondaryButton
import com.novatv.app.data.model.InstalledAddon
import com.novatv.app.data.model.IptvOrgCatalog
import com.novatv.app.data.playback.OpenStreamCatalog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    initialFocusRequester: FocusRequester,
    shouldRequestInitialFocus: Boolean,
    onOpenLiveTv: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var showSubtitleAddonDialog by remember { mutableStateOf(false) }
    var showAddStremioAddonDialog by remember { mutableStateOf(false) }
    var inspectedAddon by remember { mutableStateOf<InstalledAddon?>(null) }
    var showAddPlaylistDialog by remember { mutableStateOf(false) }
    var showXtreamDialog by remember { mutableStateOf(false) }

    LaunchedEffect(shouldRequestInitialFocus) {
        if (shouldRequestInitialFocus) {
            runCatching { initialFocusRequester.requestFocus() }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NovaColors.Obsidian)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 36.dp, vertical = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp)
        ) {
            // Left Category Rail
            Column(
                modifier = Modifier
                    .width(276.dp)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "الإعدادات",
                        style = MaterialTheme.typography.displayMedium,
                        color = NovaColors.TextPrimary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NovaAccentTag(
                            label = if (uiState.isNetworkConnected) "متصل" else "غير متصل",
                            highlighted = uiState.isNetworkConnected
                        )
                        Text(
                            text = "${uiState.addons.count { it.isEnabled }} إضافات",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaColors.TextSecondary
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .focusRestorer { initialFocusRequester },
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(SettingsSection.entries, key = { it.name }) { section ->
                        val isSelected = uiState.selectedSection == section
                        Surface(
                            onClick = { viewModel.selectSection(section) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (section == SettingsSection.METADATA) {
                                        Modifier.focusRequester(initialFocusRequester)
                                    } else {
                                        Modifier
                                    }
                                ),
                            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(12.dp)),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = if (isSelected) NovaColors.PurpleDeep else NovaColors.IndigoSurface,
                                focusedContainerColor = NovaColors.PurplePrimary
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) NovaColors.VioletSoft else NovaColors.IndigoBorder
                                    ),
                                    shape = RoundedCornerShape(12.dp)
                                ),
                                focusedBorder = Border(
                                    border = BorderStroke(2.dp, NovaColors.TextPrimary),
                                    shape = RoundedCornerShape(12.dp)
                                )
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 13.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = sectionIcon(section),
                                    contentDescription = null,
                                    tint = if (isSelected) NovaColors.VioletTint else NovaColors.TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = section.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = NovaColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Right Content Panel
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentPadding = PaddingValues(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item(key = "section_header") {
                    Column(
                        modifier = Modifier.padding(bottom = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = uiState.selectedSection.label,
                            style = MaterialTheme.typography.headlineLarge,
                            color = NovaColors.TextPrimary
                        )
                        Text(
                            text = sectionDescription(uiState.selectedSection),
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaColors.TextSecondary
                        )
                    }
                }

                when (uiState.selectedSection) {
                    SettingsSection.METADATA -> {
                        item(key = "meta_tmdb") {
                            SettingsActionRow(
                                title = "مزود معلومات الأفلام والمسلسلات (TMDB)",
                                subtitle = "جلب صور البوستر والملخصات وتقييمات الأفلام والحلقات",
                                valueText = if (uiState.hasTmdbCredentials) "مفعّل" else "غير مفعّل",
                                onClick = {}
                            )
                        }
                        item(key = "meta_addon_toggle") {
                            SettingsToggleRow(
                                title = "استخدام معلومات الإضافات",
                                subtitle = "السماح للإضافات المفعّلة بإثراء تفاصيل الأفلام والمسلسلات عند التوفر",
                                checked = uiState.preferences.useAddonMetadata,
                                onToggle = viewModel::toggleUseAddonMetadata
                            )
                        }
                        item(key = "meta_lang") {
                            SettingsActionRow(
                                title = "لغة المعلومات المفضلة",
                                subtitle = "اللغة المستخدمة لأسماء العناوين والأوصاف",
                                valueText = "${uiState.preferences.metadataLanguage.label} (${uiState.preferences.metadataLanguage.code})",
                                onClick = viewModel::cycleMetadataLanguage
                            )
                        }
                    }

                    SettingsSection.PLAYLISTS -> {
                        item(key = "playlist_actions") {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                NovaPrimaryButton(
                                    text = "إضافة رابط M3U",
                                    leadingIcon = Icons.Rounded.Add,
                                    onClick = { showAddPlaylistDialog = true }
                                )
                                if (onOpenLiveTv != null) {
                                    NovaSecondaryButton(
                                        text = "فتح البث المباشر",
                                        leadingIcon = Icons.Rounded.Tv,
                                        onClick = onOpenLiveTv
                                    )
                                }
                            }
                        }
                        uiState.playlistFeedback?.let { msg ->
                            item(key = "playlist_feedback") {
                                FeedbackBanner(message = msg)
                            }
                        }
                        if (uiState.playlists.isEmpty()) {
                            item(key = "playlist_presets_quick") {
                                SettingsActionRow(
                                    title = "تفعيل القنوات العربية",
                                    subtitle = "قائمة القنوات العربية المجانية عبر البث المباشر",
                                    valueText = if (uiState.isPlaylistBusy) "جاري المزامنة..." else "تفعيل",
                                    onClick = {
                                        val arabicPreset = IptvOrgCatalog.presets.firstOrNull { it.sourceId == "iptv_org_arabic" }
                                        if (arabicPreset != null) viewModel.enablePresetPlaylist(arabicPreset)
                                    }
                                )
                            }
                        } else {
                            items(uiState.playlists, key = { it.sourceId }) { playlist ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                                    border = Border(
                                        border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                                        shape = RoundedCornerShape(14.dp)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp, vertical = 16.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = playlist.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = NovaColors.TextPrimary
                                            )
                                            Text(
                                                text = listOfNotNull(
                                                    "${playlist.channelCount} قناة",
                                                    if (playlist.isBuiltInCatalog) "قائمة مدمجة" else "رابط مخصص",
                                                    playlist.lastError
                                                ).joinToString(" · "),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (playlist.lastError != null) NovaColors.VioletSoft else NovaColors.TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            NovaSecondaryButton(
                                                text = if (playlist.isEnabled) "تعطيل" else "تفعيل",
                                                onClick = { viewModel.togglePlaylistEnabled(playlist.sourceId, !playlist.isEnabled) }
                                            )
                                            NovaSecondaryButton(
                                                text = "تحديث",
                                                onClick = { viewModel.refreshPlaylist(playlist.sourceId) }
                                            )
                                            if (!playlist.isBuiltInCatalog) {
                                                NovaSecondaryButton(
                                                    text = "حذف",
                                                    onClick = { viewModel.removePlaylist(playlist.sourceId) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SettingsSection.ADDONS -> {
                        item(key = "addon_top_actions") {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                NovaPrimaryButton(
                                    text = if (uiState.isAddonBusy) "جاري التحقق..." else "إضافة رابط إضافة Stremio",
                                    leadingIcon = Icons.Rounded.Add,
                                    onClick = { showAddStremioAddonDialog = true }
                                )
                            }
                        }
                        item(key = "openstream_presets_section") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                                border = Border(
                                    border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                                    shape = RoundedCornerShape(14.dp)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "مصادر OpenStream الموصى بها (مثبتة تلقائياً في البحث وتتوفر للإدارة)",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = NovaColors.TextPrimary
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OpenStreamCatalog.stremioPresets.forEach { preset ->
                                            val normalized = preset.manifestUrl.removeSuffix("/manifest.json").trimEnd('/')
                                            val isInstalled = uiState.addons.any {
                                                it.addonUrl.trimEnd('/') == normalized
                                            }
                                            NovaSecondaryButton(
                                                text = if (isInstalled) "${preset.name} (مثبتة)" else "تثبيت ${preset.name}",
                                                onClick = {
                                                    if (!isInstalled && !uiState.isAddonBusy) {
                                                        viewModel.addStremioAddon(preset.manifestUrl)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        uiState.addonFeedback?.let { msg ->
                            item(key = "addon_feedback") {
                                FeedbackBanner(message = msg)
                            }
                        }
                        if (uiState.addons.isEmpty()) {
                            item(key = "addons_empty") {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                                    border = Border(
                                        border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                                        shape = RoundedCornerShape(14.dp)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(24.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "لا توجد إضافات مثبتة",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = NovaColors.TextPrimary
                                        )
                                        Text(
                                            text = "أضف إضافات Stremio المتوافقة لتوفير مصادر بث للأفلام والمسلسلات والترجمة تلقائياً.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = NovaColors.TextSecondary
                                        )
                                    }
                                }
                            }
                        } else {
                            items(uiState.addons, key = { it.addonUrl }) { addon ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                                    border = Border(
                                        border = BorderStroke(
                                            1.dp,
                                            if (addon.isEnabled) NovaColors.VioletSoft.copy(alpha = 0.5f) else NovaColors.IndigoBorder
                                        ),
                                        shape = RoundedCornerShape(14.dp)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp, vertical = 16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(
                                                    text = "${addon.name} · v${addon.version}",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = NovaColors.TextPrimary
                                                )
                                                Text(
                                                    text = addon.resources.joinToString(", ") { it.name }.ifBlank { "بدون موارد" } +
                                                        if (addon.catalogs.isNotEmpty()) " · ${addon.catalogs.size} كتالوجات" else "",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = NovaColors.VioletTint
                                                )
                                                if (addon.lastError != null) {
                                                    Text(
                                                        text = addon.lastError,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = NovaColors.VioletSoft
                                                    )
                                                }
                                            }
                                            NovaAccentTag(
                                                label = if (addon.isEnabled) "مفعّل" else "معطّل",
                                                highlighted = addon.isEnabled
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            NovaSecondaryButton(
                                                text = if (addon.isEnabled) "تعطيل" else "تفعيل",
                                                onClick = { viewModel.toggleAddonEnabled(addon.addonUrl, !addon.isEnabled) }
                                            )
                                            NovaSecondaryButton(
                                                text = "تفاصيل",
                                                leadingIcon = Icons.Rounded.Info,
                                                onClick = { inspectedAddon = addon }
                                            )
                                            NovaSecondaryButton(
                                                text = "تحديث",
                                                leadingIcon = Icons.Rounded.Refresh,
                                                onClick = { viewModel.refreshAddon(addon.addonUrl) }
                                            )
                                            NovaSecondaryButton(
                                                text = "حذف",
                                                leadingIcon = Icons.Rounded.Delete,
                                                onClick = { viewModel.removeAddon(addon.addonUrl) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SettingsSection.XTREAM -> {
                        item(key = "xtream_status_card") {
                            val xs = uiState.xtreamState
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                                border = Border(
                                    border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                                    shape = RoundedCornerShape(14.dp)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(22.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (xs.isConfigured) "${xs.username} @ ${xs.serverUrl}" else "لا يوجد حساب Xtream مسجل",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = NovaColors.TextPrimary
                                        )
                                        NovaAccentTag(
                                            label = when {
                                                xs.isConnecting -> "جاري الاتصال..."
                                                xs.isConfigured && xs.isEnabled -> "نشط"
                                                xs.isConfigured -> "معطّل"
                                                else -> "غير مسجل"
                                            },
                                            highlighted = xs.isConfigured && xs.isEnabled
                                        )
                                    }
                                    xs.accountInfo?.let { info ->
                                        val exp = info.expirationEpochSec?.let { epoch ->
                                            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(epoch * 1000L))
                                        } ?: "غير محدد"
                                        Text(
                                            text = "الحالة: ${info.status} · الاتصالات: ${info.activeConnections}/${info.maxConnections} · الانتهاء: $exp",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = NovaColors.TextSecondary
                                        )
                                    }
                                    Text(
                                        text = "يتم حفظ البيانات مشفّرة بأمان. القنوات المتزامنة: ${xs.syncedLiveCount}.",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = NovaColors.VioletTint
                                    )
                                }
                            }
                        }
                        item(key = "xtream_actions") {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                NovaPrimaryButton(
                                    text = if (uiState.xtreamState.isConfigured) "تحديث بيانات Xtream" else "إعداد حساب Xtream",
                                    leadingIcon = Icons.Rounded.Security,
                                    onClick = { showXtreamDialog = true }
                                )
                                if (uiState.xtreamState.isConfigured) {
                                    NovaSecondaryButton(
                                        text = "اختبار الاتصال",
                                        onClick = viewModel::testXtreamConnection
                                    )
                                    NovaSecondaryButton(
                                        text = "مزامنة المباشر",
                                        onClick = viewModel::syncXtreamLive
                                    )
                                    NovaSecondaryButton(
                                        text = "مسح",
                                        onClick = viewModel::clearXtreamCredentials
                                    )
                                }
                            }
                        }
                        if (uiState.xtreamState.isConfigured) {
                            item(key = "xtream_enable_toggle") {
                                SettingsToggleRow(
                                    title = "تفعيل قنوات ومكتبة Xtream",
                                    subtitle = "عرض قنوات Xtream في البث المباشر والأفلام والمسلسلات ضمن المكتبة",
                                    checked = uiState.xtreamState.isEnabled,
                                    onToggle = { viewModel.toggleXtreamEnabled(!uiState.xtreamState.isEnabled) }
                                )
                            }
                        }
                        (uiState.xtreamFeedback ?: uiState.xtreamState.lastError)?.let { msg ->
                            item(key = "xtream_feedback") {
                                FeedbackBanner(message = msg)
                            }
                        }
                    }

                    SettingsSection.SUBTITLES -> {
                        item(key = "sub_arabic") {
                            SettingsToggleRow(
                                title = "تفضيل الترجمة العربية",
                                subtitle = "إعطاء الأولوية لمسارات الترجمة العربية (SRT/VTT) والعرض من اليمين لليسار",
                                checked = uiState.preferences.preferArabicSubtitles,
                                onToggle = viewModel::togglePreferArabicSubtitles
                            )
                        }
                        item(key = "sub_size") {
                            SettingsActionRow(
                                title = "حجم خط الترجمة",
                                subtitle = "ضبط حجم النص على شاشات التلفاز",
                                valueText = uiState.preferences.subtitleFontSize.label,
                                onClick = viewModel::cycleSubtitleFontSize
                            )
                        }
                        item(key = "sub_color") {
                            SettingsActionRow(
                                title = "لون نص الترجمة",
                                subtitle = "اختر لون الخط المناسب للمشاهدة السينمائية",
                                valueText = uiState.preferences.subtitleColor.label,
                                onClick = viewModel::cycleSubtitleColor
                            )
                        }
                        item(key = "sub_sync") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                                border = Border(
                                    border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                                    shape = RoundedCornerShape(14.dp)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 18.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "مزامنة توقيت الترجمة الافتراضي",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = NovaColors.TextPrimary
                                        )
                                        Text(
                                            text = "الإزاحة الحالية: ${uiState.preferences.subtitleSyncOffsetMs} مللي ثانية",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = NovaColors.TextSecondary
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        NovaSecondaryButton(
                                            text = "-250ms",
                                            onClick = { viewModel.adjustSubtitleSyncOffset(-250L) }
                                        )
                                        NovaSecondaryButton(
                                            text = "إعادة ضبط",
                                            onClick = viewModel::resetSubtitleSyncOffset
                                        )
                                        NovaSecondaryButton(
                                            text = "+250ms",
                                            onClick = { viewModel.adjustSubtitleSyncOffset(250L) }
                                        )
                                    }
                                }
                            }
                        }
                        item(key = "sub_opensubtitles") {
                            SettingsActionRow(
                                title = "مزود ترجمة OpenSubtitles",
                                subtitle = "جلب ملفات الترجمة العربية التلقائية للأفلام والحلقات",
                                valueText = if (uiState.hasOpenSubtitlesCredentials) "مفعّل" else "غير مفعّل",
                                onClick = {}
                            )
                        }
                        item(key = "sub_addon_override") {
                            SettingsActionRow(
                                title = "رابط إضافة الترجمة المباشر",
                                subtitle = "مصدر إضافي اختياري بجانب إضافات الترجمة المثبتة",
                                valueText = uiState.preferences.subtitleAddonUrl.ifBlank { "غير محدد" },
                                onClick = { showSubtitleAddonDialog = true }
                            )
                        }
                    }

                    SettingsSection.PLAYER -> {
                        item(key = "player_resolution") {
                            SettingsActionRow(
                                title = "دقة العرض المفضلة",
                                subtitle = "تحديد أولوية الجودة المطلوبة عند اختيار مصدر البث تلقائياً",
                                valueText = uiState.preferences.preferredResolution.label,
                                onClick = viewModel::cycleResolution
                            )
                        }
                        item(key = "player_audio") {
                            SettingsActionRow(
                                title = "وضع إخراج الصوت",
                                subtitle = "تهيئة تمرير الصوت المحيطي أو الصوت الثنائي ستيريو",
                                valueText = uiState.preferences.audioMode.label,
                                onClick = viewModel::cycleAudioMode
                            )
                        }
                        item(key = "player_rail_focus") {
                            SettingsToggleRow(
                                title = "التركيز على القائمة الجانبية عند التشغيل",
                                subtitle = "بدء التنقل من شريط القائمة الجانبية عند فتح التطبيق",
                                checked = uiState.preferences.autoFocusNavRail,
                                onToggle = viewModel::toggleAutoFocusNavRail
                            )
                        }
                        item(key = "player_reduced_motion") {
                            SettingsToggleRow(
                                title = "تقليل تأثيرات الحركة",
                                subtitle = "تقليل حركات التكبير والانتقالات لتحسين سرعة الاستجابة",
                                checked = uiState.preferences.reducedMotion,
                                onToggle = viewModel::toggleReducedMotion
                            )
                        }
                    }

                    SettingsSection.CACHE -> {
                        uiState.cacheFeedback?.let { msg ->
                            item(key = "cache_feedback") {
                                FeedbackBanner(message = msg)
                            }
                        }
                        item(key = "cache_catalog") {
                            SettingsActionRow(
                                title = "مسح الذاكرة المؤقتة للدليل",
                                subtitle = "العناصر المحفوظة مؤقتاً: ${uiState.cacheSnapshot.cachedCatalogCount}",
                                valueText = "مسح",
                                onClick = viewModel::clearCatalogCache
                            )
                        }
                        item(key = "cache_history") {
                            SettingsActionRow(
                                title = "مسح متابعة المشاهدة والسجل",
                                subtitle = "الجلسات المحفوظة: ${uiState.cacheSnapshot.watchProgressCount} · السجل: ${uiState.cacheSnapshot.recentlyViewedCount}",
                                valueText = "مسح السجل",
                                onClick = viewModel::clearWatchHistory
                            )
                        }
                        item(key = "cache_all") {
                            SettingsActionRow(
                                title = "مسح جميع البيانات المؤقتة",
                                subtitle = "الاحتفاظ بالمفضلة والقوائم والإضافات وحساب Xtream مع مسح الملفات المؤقتة",
                                valueText = "مسح الكل",
                                onClick = viewModel::clearAllCaches
                            )
                        }
                    }

                    SettingsSection.LANGUAGE -> {
                        item(key = "lang_meta") {
                            SettingsActionRow(
                                title = "لغة الدليل والمعلومات",
                                subtitle = "التحكم في لغة عناوين الأفلام والمسلسلات والأوصاف",
                                valueText = uiState.preferences.metadataLanguage.label,
                                onClick = viewModel::cycleMetadataLanguage
                            )
                        }
                        item(key = "lang_arabic_sub") {
                            SettingsToggleRow(
                                title = "إعطاء الأولوية للترجمة العربية",
                                subtitle = "تحديد مسار الترجمة العربية تلقائياً في الأفلام والمسلسلات",
                                checked = uiState.preferences.preferArabicSubtitles,
                                onToggle = viewModel::togglePreferArabicSubtitles
                            )
                        }
                    }

                    SettingsSection.ABOUT -> {
                        item(key = "about_card") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                                border = Border(
                                    border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                                    shape = RoundedCornerShape(16.dp)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(28.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    NovaBrandMark()
                                    Text(
                                        text = "نوفا TV · تجربة سينما وبث تلفزيوني",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = NovaColors.TextPrimary
                                    )
                                    Text(
                                        text = "الإصدار ${uiState.versionName} · يتطلب Android 12 أو أحدث",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = NovaColors.VioletTint
                                    )
                                    Text(
                                        text = "منصة مشاهدة متكاملة للأفلام والمسلسلات والقنوات المباشرة مع محرك اختيار تلقائي لأعلى جودة متوافقة وتبديل ذكي للمصادر ودعم كامل للغة العربية.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = NovaColors.TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showSubtitleAddonDialog) {
            SingleInputDialog(
                title = "رابط إضافة الترجمة المباشر",
                helper = "أدخل رابط الأساس لإضافة الترجمة المتوافقة (مثل https://...)",
                placeholder = "https://...",
                initialValue = uiState.preferences.subtitleAddonUrl,
                onConfirm = { url ->
                    viewModel.updateSubtitleAddonUrl(url)
                    showSubtitleAddonDialog = false
                },
                onClear = {
                    viewModel.updateSubtitleAddonUrl("")
                    showSubtitleAddonDialog = false
                },
                onDismiss = { showSubtitleAddonDialog = false }
            )
        }

        if (showAddStremioAddonDialog) {
            SingleInputDialog(
                title = "إضافة إضافة Stremio",
                helper = "أدخل رابط الإضافة أو رابط manifest.json للتحقق منه وحفظه تلقائياً.",
                placeholder = "https://example-addon.org/manifest.json",
                initialValue = "",
                onConfirm = { url ->
                    viewModel.addStremioAddon(url)
                    showAddStremioAddonDialog = false
                },
                onClear = null,
                onDismiss = { showAddStremioAddonDialog = false }
            )
        }

        inspectedAddon?.let { addon ->
            AddonManifestInspectorDialog(
                addon = addon,
                onDismiss = { inspectedAddon = null }
            )
        }

        if (showAddPlaylistDialog) {
            AddPlaylistDialog(
                onSave = { name, url ->
                    viewModel.addCustomPlaylist(name, url)
                    showAddPlaylistDialog = false
                },
                onDismiss = { showAddPlaylistDialog = false }
            )
        }

        if (showXtreamDialog) {
            XtreamConfigDialog(
                initialServer = uiState.xtreamState.serverUrl,
                initialUsername = uiState.xtreamState.username,
                onSave = { server, user, pass ->
                    viewModel.configureXtreamAccount(server, user, pass)
                    showXtreamDialog = false
                },
                onDismiss = { showXtreamDialog = false }
            )
        }
    }
}

private fun sectionIcon(section: SettingsSection): ImageVector = when (section) {
    SettingsSection.METADATA -> Icons.Rounded.Movie
    SettingsSection.PLAYLISTS -> Icons.Rounded.Tv
    SettingsSection.ADDONS -> Icons.Rounded.Extension
    SettingsSection.XTREAM -> Icons.Rounded.Security
    SettingsSection.SUBTITLES -> Icons.Rounded.Subtitles
    SettingsSection.PLAYER -> Icons.Rounded.PlayArrow
    SettingsSection.CACHE -> Icons.Rounded.Cached
    SettingsSection.LANGUAGE -> Icons.Rounded.Language
    SettingsSection.ABOUT -> Icons.Rounded.Info
}

private fun sectionDescription(section: SettingsSection): String = when (section) {
    SettingsSection.METADATA -> "إعدادات مزود المعلومات وإثراء تفاصيل الأفلام والمسلسلات"
    SettingsSection.PLAYLISTS -> "إدارة قوائم M3U/M3U8 والقنوات العربية والعالمية"
    SettingsSection.ADDONS -> "تثبيت وتفعيل وإزالة إضافات البث والترجمة"
    SettingsSection.XTREAM -> "ربط حساب Xtream Codes للبث المباشر والأفلام والمسلسلات"
    SettingsSection.SUBTITLES -> "تفضيلات الترجمة العربية وحجم الخط والألوان والمزامنة"
    SettingsSection.PLAYER -> "دقة العرض المفضلة وإخراج الصوت وخيارات التنقل"
    SettingsSection.CACHE -> "عرض ومسح الملفات المؤقتة وسجل المشاهدة"
    SettingsSection.LANGUAGE -> "تحديد لغة الدليل وأولوية الترجمة العربية"
    SettingsSection.ABOUT -> "معلومات التطبيق وإصدار التشغيل"
}

@Composable
private fun FeedbackBanner(message: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        colors = SurfaceDefaults.colors(containerColor = NovaColors.PurpleDeep.copy(alpha = 0.5f)),
        border = Border(
            border = BorderStroke(1.dp, NovaColors.VioletSoft),
            shape = RoundedCornerShape(12.dp)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = NovaColors.TextPrimary,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
        )
    }
}

@Composable
private fun SingleInputDialog(
    title: String,
    helper: String,
    placeholder: String,
    initialValue: String,
    onConfirm: (String) -> Unit,
    onClear: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var draft by remember(initialValue) { mutableStateOf(initialValue) }
    val confirmRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { confirmRequester.requestFocus() } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NovaColors.ScrimDark),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
            border = Border(
                border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                shape = RoundedCornerShape(20.dp)
            ),
            modifier = Modifier.widthIn(min = 500.dp, max = 640.dp)
        ) {
            Column(
                modifier = Modifier.padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(text = title, style = MaterialTheme.typography.headlineMedium, color = NovaColors.TextPrimary)
                Text(text = helper, style = MaterialTheme.typography.bodyMedium, color = NovaColors.TextSecondary)
                TvInputBox(value = draft, placeholder = placeholder, onValueChange = { draft = it })
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NovaPrimaryButton(
                        text = "حفظ",
                        onClick = { onConfirm(draft) },
                        modifier = Modifier.focusRequester(confirmRequester)
                    )
                    if (onClear != null) {
                        NovaSecondaryButton(text = "مسح", onClick = onClear)
                    }
                    NovaSecondaryButton(text = "إلغاء", onClick = onDismiss)
                }
            }
        }
    }
}

@Composable
private fun AddonManifestInspectorDialog(
    addon: InstalledAddon,
    onDismiss: () -> Unit
) {
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { closeFocus.requestFocus() } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NovaColors.ScrimDark),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
            border = Border(
                border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                shape = RoundedCornerShape(20.dp)
            ),
            modifier = Modifier.widthIn(min = 540.dp, max = 680.dp)
        ) {
            Column(
                modifier = Modifier.padding(30.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${addon.name} (v${addon.version})",
                    style = MaterialTheme.typography.headlineMedium,
                    color = NovaColors.TextPrimary
                )
                Text(
                    text = "المعرّف: ${addon.manifestId}",
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaColors.VioletTint
                )
                Text(
                    text = "الرابط: ${addon.addonUrl}",
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaColors.TextSecondary
                )
                if (addon.description.isNotBlank()) {
                    Text(
                        text = addon.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NovaColors.TextSecondary
                    )
                }
                Text(
                    text = "الموارد: ${addon.resources.joinToString(", ") { it.name }}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaColors.TextPrimary
                )
                Text(
                    text = "الأنواع: ${addon.types.joinToString(", ").ifBlank { "غير محدد" }}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaColors.TextPrimary
                )
                Text(
                    text = "الكتالوجات (${addon.catalogs.size}): ${addon.catalogs.take(6).joinToString(", ") { "${it.name} [${it.type}]" }.ifBlank { "لا يوجد" }}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaColors.TextSecondary
                )
                Spacer(modifier = Modifier.height(6.dp))
                NovaPrimaryButton(
                    text = "إغلاق",
                    onClick = onDismiss,
                    modifier = Modifier.focusRequester(closeFocus)
                )
            }
        }
    }
}

@Composable
private fun AddPlaylistDialog(
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val saveFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { saveFocus.requestFocus() } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NovaColors.ScrimDark),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
            border = Border(
                border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                shape = RoundedCornerShape(20.dp)
            ),
            modifier = Modifier.widthIn(min = 520.dp, max = 640.dp)
        ) {
            Column(
                modifier = Modifier.padding(30.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "إضافة قائمة M3U / M3U8",
                    style = MaterialTheme.typography.headlineMedium,
                    color = NovaColors.TextPrimary
                )
                TvInputBox(value = name, placeholder = "اسم القائمة (اختياري)", onValueChange = { name = it })
                TvInputBox(value = url, placeholder = "https://example.com/playlist.m3u", onValueChange = { url = it })
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NovaPrimaryButton(
                        text = "حفظ ومزامنة",
                        onClick = { onSave(name, url) },
                        modifier = Modifier.focusRequester(saveFocus)
                    )
                    NovaSecondaryButton(text = "إلغاء", onClick = onDismiss)
                }
            }
        }
    }
}

@Composable
private fun XtreamConfigDialog(
    initialServer: String,
    initialUsername: String,
    onSave: (String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var serverUrl by remember(initialServer) { mutableStateOf(initialServer) }
    var username by remember(initialUsername) { mutableStateOf(initialUsername) }
    var password by remember { mutableStateOf("") }
    val saveFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { saveFocus.requestFocus() } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NovaColors.ScrimDark),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
            border = Border(
                border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                shape = RoundedCornerShape(20.dp)
            ),
            modifier = Modifier.widthIn(min = 520.dp, max = 650.dp)
        ) {
            Column(
                modifier = Modifier.padding(30.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "إعداد حساب Xtream Codes",
                    style = MaterialTheme.typography.headlineMedium,
                    color = NovaColors.TextPrimary
                )
                Text(
                    text = "أدخل بيانات اشتراكك الصالحة؛ تُحفظ البيانات مشفّرة محلياً بأمان.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaColors.TextSecondary
                )
                TvInputBox(
                    value = serverUrl,
                    placeholder = "رابط الخادم (مثل https://tv.example.com)",
                    onValueChange = { serverUrl = it }
                )
                TvInputBox(
                    value = username,
                    placeholder = "اسم المستخدم",
                    onValueChange = { username = it }
                )
                TvInputBox(
                    value = password,
                    placeholder = "كلمة المرور",
                    isPassword = true,
                    onValueChange = { password = it }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NovaPrimaryButton(
                        text = "تحقق واتصال",
                        onClick = { onSave(serverUrl, username, password) },
                        modifier = Modifier.focusRequester(saveFocus)
                    )
                    NovaSecondaryButton(text = "إلغاء", onClick = onDismiss)
                }
            }
        }
    }
}

@Composable
private fun TvInputBox(
    value: String,
    placeholder: String,
    isPassword: Boolean = false,
    onValueChange: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoBase),
        border = Border(
            border = BorderStroke(1.dp, NovaColors.IndigoBorder),
            shape = RoundedCornerShape(10.dp)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaColors.TextMuted
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = NovaColors.TextPrimary),
                cursorBrush = SolidColor(NovaColors.VioletSoft),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    subtitle: String,
    valueText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(14.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = NovaColors.IndigoSurface,
            focusedContainerColor = NovaColors.IndigoElevated,
            pressedContainerColor = NovaColors.IndigoBase
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                shape = RoundedCornerShape(14.dp)
            ),
            focusedBorder = Border(
                border = BorderStroke(2.dp, NovaColors.FocusBorder),
                shape = RoundedCornerShape(14.dp)
            )
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = NovaColors.TextPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaColors.TextSecondary
                )
            }
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                color = NovaColors.VioletTint
            )
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onToggle,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(14.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = NovaColors.IndigoSurface,
            focusedContainerColor = NovaColors.IndigoElevated,
            pressedContainerColor = NovaColors.IndigoBase
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                shape = RoundedCornerShape(14.dp)
            ),
            focusedBorder = Border(
                border = BorderStroke(2.dp, NovaColors.FocusBorder),
                shape = RoundedCornerShape(14.dp)
            )
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = NovaColors.TextPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaColors.TextSecondary
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = NovaColors.TextPrimary,
                    checkedTrackColor = NovaColors.PurplePrimary,
                    uncheckedThumbColor = NovaColors.TextSecondary,
                    uncheckedTrackColor = NovaColors.IndigoBase
                )
            )
        }
    }
}
