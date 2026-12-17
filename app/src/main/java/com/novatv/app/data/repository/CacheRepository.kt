package com.novatv.app.data.repository

import com.novatv.app.data.local.NovaDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

    override suspend fun getSnapshot(): NovaCacheSnapshot = withContext(Dispatchers.IO) {
        NovaCacheSnapshot(
            cachedCatalogCount = dao.getCachedCatalogCount(),
            watchProgressCount = dao.getWatchProgressCount(),
            recentlyViewedCount = dao.getRecentlyViewedCount()
        )
    }

    override suspend fun clearCatalogCache() = withContext(Dispatchers.IO) {
        dao.clearAllCatalogCache()
    }

    override suspend fun clearWatchProgress() = withContext(Dispatchers.IO) {
        dao.clearAllWatchProgress()
    }

    override suspend fun clearRecentlyViewed() = withContext(Dispatchers.IO) {
        dao.clearAllRecentlyViewed()
    }

    override suspend fun clearAll() = withContext(Dispatchers.IO) {
        dao.clearAllCatalogCache()
        dao.clearAllWatchProgress()
        dao.clearAllRecentlyViewed()
    }
}
