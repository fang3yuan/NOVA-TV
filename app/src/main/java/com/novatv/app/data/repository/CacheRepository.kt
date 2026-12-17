package com.novatv.app.data.repository

import com.novatv.app.data.local.NovaDao

data class NovaCacheSnapshot(
    val cachedCatalogCount: Int = 0,
    val watchProgressCount: Int = 0,
    val recentlyViewedCount: Int = 0
)

interface CacheRepository {
    suspend fun getSnapshot(): NovaCacheSnapshot
    suspend fun clearCatalogCache()
    suspend fun clearWatchProgress()
    suspend fun clearRecentlyViewed()
    suspend fun clearAll()
}

class RoomCacheRepository(
    private val dao: NovaDao
) : CacheRepository {

    override suspend fun getSnapshot(): NovaCacheSnapshot = NovaCacheSnapshot(
        cachedCatalogCount = dao.getCachedCatalogCount(),
        watchProgressCount = dao.getWatchProgressCount(),
        recentlyViewedCount = dao.getRecentlyViewedCount()
    )

    override suspend fun clearCatalogCache() {
        dao.clearAllCatalogCache()
    }

    override suspend fun clearWatchProgress() {
        dao.clearAllWatchProgress()
    }

    override suspend fun clearRecentlyViewed() {
        dao.clearAllRecentlyViewed()
    }

    override suspend fun clearAll() {
        dao.clearAllCatalogCache()
        dao.clearAllWatchProgress()
        dao.clearAllRecentlyViewed()
    }
}
