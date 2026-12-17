package com.novatv.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface NovaDao {

    @Query("SELECT * FROM favorites ORDER BY addedAtEpochMs DESC")
    fun observeFavorites(): Flow<List<FavoriteEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE mediaKey = :mediaKey)")
    fun observeIsFavorite(mediaKey: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE mediaKey = :mediaKey)")
    suspend fun isFavorite(mediaKey: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavorite(entity: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE mediaKey = :mediaKey")
    suspend fun deleteFavorite(mediaKey: String)

    @Query("SELECT * FROM recently_viewed ORDER BY viewedAtEpochMs DESC LIMIT 20")
    fun observeRecentlyViewed(): Flow<List<RecentlyViewedEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecentlyViewed(entity: RecentlyViewedEntity)

    @Query(
        "DELETE FROM recently_viewed WHERE mediaKey NOT IN " +
            "(SELECT mediaKey FROM recently_viewed ORDER BY viewedAtEpochMs DESC LIMIT 20)"
    )
    suspend fun trimRecentlyViewed()

    @Query("SELECT * FROM cached_catalog WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getCacheEntry(cacheKey: String): CachedCatalogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCacheEntry(entity: CachedCatalogEntity)

    @Query("DELETE FROM cached_catalog WHERE cachedAtEpochMs < :thresholdEpochMs")
    suspend fun pruneExpiredCache(thresholdEpochMs: Long)

    @Query("SELECT * FROM watch_progress WHERE positionMs > 0 ORDER BY updatedAtEpochMs DESC LIMIT 20")
    fun observeContinueWatching(): Flow<List<WatchProgressEntity>>

    @Query("SELECT * FROM watch_progress WHERE mediaKey = :mediaKey LIMIT 1")
    suspend fun getWatchProgress(mediaKey: String): WatchProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatchProgress(entity: WatchProgressEntity)

    @Query("DELETE FROM watch_progress WHERE mediaKey = :mediaKey")
    suspend fun deleteWatchProgress(mediaKey: String)

    // --- Phase 4: IPTV Playlists & Channels ---

    @Query("SELECT * FROM iptv_playlists ORDER BY isBuiltInCatalog ASC, name ASC")
    fun observePlaylists(): Flow<List<IptvPlaylistEntity>>

    @Query("SELECT * FROM iptv_playlists")
    suspend fun getAllPlaylists(): List<IptvPlaylistEntity>

    @Query("SELECT * FROM iptv_playlists WHERE sourceId = :sourceId LIMIT 1")
    suspend fun getPlaylist(sourceId: String): IptvPlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(entity: IptvPlaylistEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistsIgnore(entities: List<IptvPlaylistEntity>)

    @Query("UPDATE iptv_playlists SET isEnabled = :enabled WHERE sourceId = :sourceId")
    suspend fun setPlaylistEnabled(sourceId: String, enabled: Boolean)

    @Query("DELETE FROM iptv_playlists WHERE sourceId = :sourceId")
    suspend fun deletePlaylist(sourceId: String)

    @Query(
        "SELECT c.* FROM iptv_channels c " +
            "INNER JOIN iptv_playlists p ON c.sourceId = p.sourceId " +
            "WHERE p.isEnabled = 1 " +
            "ORDER BY c.sortOrder ASC, c.name ASC"
    )
    fun observeEnabledChannels(): Flow<List<IptvChannelEntity>>

    @Query("SELECT streamFingerprint FROM iptv_channels WHERE isFavorite = 1")
    suspend fun getFavoriteChannelFingerprints(): List<String>

    @Query("SELECT * FROM iptv_channels WHERE lastWatchedAtEpochMs > 0")
    suspend fun getWatchedChannelHistory(): List<IptvChannelEntity>

    @Query("DELETE FROM iptv_channels WHERE sourceId = :sourceId")
    suspend fun deleteChannelsForSource(sourceId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannels(entities: List<IptvChannelEntity>)

    @Transaction
    suspend fun replaceChannelsForSource(sourceId: String, entities: List<IptvChannelEntity>) {
        deleteChannelsForSource(sourceId)
        if (entities.isNotEmpty()) {
            entities.chunked(500).forEach { batch ->
                insertChannels(batch)
            }
        }
    }

    @Query("UPDATE iptv_channels SET isFavorite = :favorite WHERE streamFingerprint = :streamFingerprint")
    suspend fun setChannelFavoriteByFingerprint(streamFingerprint: String, favorite: Boolean)

    @Query("SELECT isFavorite FROM iptv_channels WHERE channelKey = :channelKey LIMIT 1")
    suspend fun getChannelFavoriteStatus(channelKey: String): Boolean?

    @Query("SELECT streamFingerprint FROM iptv_channels WHERE channelKey = :channelKey LIMIT 1")
    suspend fun getChannelFingerprint(channelKey: String): String?

    @Query("UPDATE iptv_channels SET lastWatchedAtEpochMs = :watchedAt WHERE streamFingerprint = :streamFingerprint")
    suspend fun markChannelWatchedByFingerprint(streamFingerprint: String, watchedAt: Long)

    @Transaction
    suspend fun removePlaylistAndChannels(sourceId: String) {
        deleteChannelsForSource(sourceId)
        deletePlaylist(sourceId)
    }

    // --- Phase 5: Stremio Addons & Cache Controls ---

    @Query("SELECT * FROM stremio_addons ORDER BY name ASC")
    fun observeAddons(): Flow<List<StremioAddonEntity>>

    @Query("SELECT * FROM stremio_addons WHERE isEnabled = 1 ORDER BY name ASC")
    suspend fun getEnabledAddons(): List<StremioAddonEntity>

    @Query("SELECT * FROM stremio_addons WHERE addonUrl = :addonUrl LIMIT 1")
    suspend fun getAddon(addonUrl: String): StremioAddonEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAddon(entity: StremioAddonEntity)

    @Query("UPDATE stremio_addons SET isEnabled = :enabled WHERE addonUrl = :addonUrl")
    suspend fun setAddonEnabled(addonUrl: String, enabled: Boolean)

    @Query("DELETE FROM stremio_addons WHERE addonUrl = :addonUrl")
    suspend fun deleteAddon(addonUrl: String)

    @Query("SELECT COUNT(*) FROM cached_catalog")
    suspend fun getCachedCatalogCount(): Int

    @Query("DELETE FROM cached_catalog")
    suspend fun clearAllCatalogCache()

    @Query("SELECT COUNT(*) FROM watch_progress")
    suspend fun getWatchProgressCount(): Int

    @Query("DELETE FROM watch_progress")
    suspend fun clearAllWatchProgress()

    @Query("SELECT COUNT(*) FROM recently_viewed")
    suspend fun getRecentlyViewedCount(): Int

    @Query("DELETE FROM recently_viewed")
    suspend fun clearAllRecentlyViewed()
}

