package com.novatv.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        FavoriteEntity::class,
        RecentlyViewedEntity::class,
        CachedCatalogEntity::class,
        WatchProgressEntity::class,
        IptvPlaylistEntity::class,
        IptvChannelEntity::class,
        StremioAddonEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class NovaDatabase : RoomDatabase() {
    abstract fun novaDao(): NovaDao

    companion object {
        private const val DATABASE_NAME = "nova_tv.db"

        fun build(context: Context): NovaDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                NovaDatabase::class.java,
                DATABASE_NAME
            )
                .fallbackToDestructiveMigration()
                .build()
        }
    }
}
