package com.novatv.app.data.model

import kotlinx.serialization.Serializable

data class StremioResourceDef(
    val name: String,
    val types: List<String> = emptyList(),
    val idPrefixes: List<String> = emptyList()
)

data class StremioCatalogDef(
    val type: String,
    val id: String,
    val name: String,
    val genres: List<String> = emptyList(),
    val supportsSearch: Boolean = false
)

data class StremioManifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String = "",
    val logoUrl: String? = null,
    val types: List<String> = emptyList(),
    val resources: List<StremioResourceDef> = emptyList(),
    val catalogs: List<StremioCatalogDef> = emptyList(),
    val idPrefixes: List<String> = emptyList()
) {
    fun supportsResource(resourceName: String, mediaType: String? = null): Boolean {
        return resources.any { res ->
            res.name.equals(resourceName, ignoreCase = true) &&
                (mediaType == null ||
                    res.types.isEmpty() ||
                    res.types.any { it.equals(mediaType, ignoreCase = true) } ||
                    (res.types.isEmpty() && types.any { it.equals(mediaType, ignoreCase = true) }))
        }
    }
}

data class StremioMetaItem(
    val id: String,
    val type: String,
    val name: String,
    val posterUrl: String? = null,
    val backgroundUrl: String? = null,
    val description: String = "",
    val releaseInfo: String = "",
    val rating: String = "",
    val genres: List<String> = emptyList()
)

data class StremioStreamOption(
    val addonId: String,
    val addonName: String,
    val title: String,
    val subtitle: String,
    val streamUrl: String,
    val format: StreamFormat,
    val userAgent: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<ExternalSubtitleTrack> = emptyList()
)

data class InstalledAddon(
    val addonUrl: String,
    val manifestId: String,
    val name: String,
    val version: String,
    val description: String,
    val logoUrl: String?,
    val isEnabled: Boolean,
    val resources: List<StremioResourceDef>,
    val types: List<String>,
    val catalogs: List<StremioCatalogDef>,
    val idPrefixes: List<String>,
    val lastCheckedEpochMs: Long,
    val lastError: String?
) {
    fun supportsResource(resourceName: String, mediaType: String? = null): Boolean {
        return resources.any { res ->
            res.name.equals(resourceName, ignoreCase = true) &&
                (mediaType == null ||
                    res.types.isEmpty() ||
                    res.types.any { it.equals(mediaType, ignoreCase = true) } ||
                    types.any { it.equals(mediaType, ignoreCase = true) })
        }
    }
}

@Serializable
internal data class PersistedAddonDescriptor(
    val resources: List<PersistedResourceDto> = emptyList(),
    val types: List<String> = emptyList(),
    val catalogs: List<PersistedCatalogDto> = emptyList(),
    val idPrefixes: List<String> = emptyList()
)

@Serializable
internal data class PersistedResourceDto(
    val name: String,
    val types: List<String> = emptyList(),
    val idPrefixes: List<String> = emptyList()
)

@Serializable
internal data class PersistedCatalogDto(
    val type: String,
    val id: String,
    val name: String,
    val genres: List<String> = emptyList(),
    val supportsSearch: Boolean = false
)
