package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface KurdStbDao {

    // Portals
    @Query("SELECT * FROM portals ORDER BY id ASC")
    fun observePortals(): Flow<List<PortalEntity>>

    @Query("SELECT * FROM portals WHERE id = :id LIMIT 1")
    suspend fun getPortalById(id: Long): PortalEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPortal(portal: PortalEntity): Long

    @Update
    suspend fun updatePortal(portal: PortalEntity)

    @Delete
    suspend fun deletePortal(portal: PortalEntity)

    // Categories
    @Query("SELECT * FROM categories WHERE portalId = :portalId AND contentType = :type ORDER BY name ASC")
    fun observeCategories(portalId: Long, type: ContentType): Flow<List<CategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(categories: List<CategoryEntity>)

    @Query("DELETE FROM categories WHERE portalId = :portalId")
    suspend fun deleteCategoriesForPortal(portalId: Long)

    @Query("DELETE FROM categories WHERE portalId = :portalId AND contentType = :type")
    suspend fun deleteCategoriesForPortalAndType(portalId: Long, type: ContentType)

    @Query("SELECT remoteId FROM categories WHERE portalId = :portalId AND contentType = :type AND isLocked = 1")
    suspend fun getLockedCategoryRemoteIds(portalId: Long, type: ContentType): List<String>

    @Query("UPDATE categories SET isLocked = :locked WHERE id = :categoryId")
    suspend fun setCategoryLocked(categoryId: Long, locked: Boolean)

    // Stream Items
    @Query("SELECT * FROM stream_items WHERE portalId = :portalId AND contentType = :type ORDER BY channelNumber ASC, title ASC")
    fun observeStreams(portalId: Long, type: ContentType): Flow<List<StreamItemEntity>>

    @Query("SELECT * FROM stream_items WHERE portalId = :portalId AND isFavorite = 1 ORDER BY contentType ASC, channelNumber ASC, title ASC")
    fun observeFavorites(portalId: Long): Flow<List<StreamItemEntity>>

    @Query("SELECT * FROM stream_items WHERE portalId = :portalId AND contentType = :type AND isFavorite = 1 ORDER BY channelNumber ASC, title ASC")
    fun observeFavoritesByType(portalId: Long, type: ContentType): Flow<List<StreamItemEntity>>

    @Query("SELECT * FROM stream_items WHERE id = :id LIMIT 1")
    suspend fun getStreamById(id: Long): StreamItemEntity?

    @Query("SELECT remoteId FROM stream_items WHERE portalId = :portalId AND contentType = :type AND isFavorite = 1")
    suspend fun getFavoriteRemoteIds(portalId: Long, type: ContentType): List<String>

    @Query("SELECT COUNT(*) FROM stream_items WHERE portalId = :portalId AND contentType = :type AND categoryId = :categoryId")
    suspend fun countStreamsForCategory(portalId: Long, type: ContentType, categoryId: String): Int

    @Query("SELECT COUNT(*) FROM stream_items WHERE portalId = :portalId AND contentType = :type")
    suspend fun countStreamsForType(portalId: Long, type: ContentType): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStreams(items: List<StreamItemEntity>)

    @Query("DELETE FROM stream_items WHERE portalId = :portalId")
    suspend fun deleteStreamsForPortal(portalId: Long)

    @Query("DELETE FROM stream_items WHERE portalId = :portalId AND contentType = :type")
    suspend fun deleteStreamsForPortalAndType(portalId: Long, type: ContentType)

    @Query("UPDATE stream_items SET isFavorite = :favorite WHERE id = :itemId")
    suspend fun setFavorite(itemId: Long, favorite: Boolean)

    @Query("UPDATE stream_items SET plot = :plot, genre = :genre, cast = :cast, director = :director, duration = :duration, year = :year, rating = :rating WHERE id = :itemId")
    suspend fun updateVodMetadata(
        itemId: Long,
        plot: String,
        genre: String,
        cast: String,
        director: String,
        duration: String,
        year: String,
        rating: Float,
    )

    @Transaction
    suspend fun replacePortalCategories(
        portalId: Long,
        categories: List<CategoryEntity>,
    ) {
        deleteCategoriesForPortal(portalId)
        if (categories.isNotEmpty()) {
            categories.chunked(500).forEach { chunk ->
                insertCategories(chunk)
            }
        }
    }

    @Transaction
    suspend fun replacePortalCategoriesForType(
        portalId: Long,
        type: ContentType,
        categories: List<CategoryEntity>,
    ) {
        deleteCategoriesForPortalAndType(portalId, type)
        if (categories.isNotEmpty()) {
            categories.chunked(500).forEach { chunk ->
                insertCategories(chunk)
            }
        }
    }

    @Transaction
    suspend fun replacePortalStreamsForType(
        portalId: Long,
        type: ContentType,
        streams: List<StreamItemEntity>,
    ) {
        deleteStreamsForPortalAndType(portalId, type)
        streams.chunked(1000).forEach { chunk ->
            insertStreams(chunk)
        }
    }

    @Transaction
    suspend fun insertStreamsChunked(streams: List<StreamItemEntity>) {
        if (streams.isEmpty()) return
        streams.chunked(1000).forEach { chunk ->
            insertStreams(chunk)
        }
    }

    @Transaction
    suspend fun replacePortalCatalog(
        portalId: Long,
        categories: List<CategoryEntity>,
        streams: List<StreamItemEntity>,
    ) {
        deleteCategoriesForPortal(portalId)
        deleteStreamsForPortal(portalId)
        if (categories.isNotEmpty()) {
            categories.chunked(500).forEach { chunk ->
                insertCategories(chunk)
            }
        }
        streams.chunked(1000).forEach { chunk ->
            insertStreams(chunk)
        }
    }

    // EPG
    @Query("SELECT * FROM epg_programs WHERE portalId = :portalId AND endTimeMs >= :fromMs AND startTimeMs <= :toMs ORDER BY startTimeMs ASC")
    fun observeEpgInRange(portalId: Long, fromMs: Long, toMs: Long): Flow<List<EpgProgramEntity>>

    @Query("SELECT * FROM epg_programs WHERE portalId = :portalId AND channelEpgId = :channelId ORDER BY startTimeMs ASC")
    suspend fun getEpgForChannel(portalId: Long, channelId: String): List<EpgProgramEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEpgPrograms(programs: List<EpgProgramEntity>)

    @Query("DELETE FROM epg_programs WHERE portalId = :portalId")
    suspend fun deleteEpgForPortal(portalId: Long)

    @Query("DELETE FROM epg_programs WHERE portalId = :portalId AND channelEpgId = :channelId")
    suspend fun deleteEpgForChannel(portalId: Long, channelId: String)

    @Transaction
    suspend fun replacePortalEpg(portalId: Long, programs: List<EpgProgramEntity>) {
        deleteEpgForPortal(portalId)
        programs.chunked(500).forEach { chunk ->
            insertEpgPrograms(chunk)
        }
    }

    // Watch History
    @Query("SELECT * FROM watch_history WHERE portalId = :portalId ORDER BY lastWatchedAt DESC LIMIT 40")
    fun observeWatchHistory(portalId: Long): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history WHERE portalId = :portalId AND streamKey = :streamKey LIMIT 1")
    suspend fun getWatchHistoryEntry(portalId: Long, streamKey: String): WatchHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatchHistory(entry: WatchHistoryEntity)

    @Query("DELETE FROM watch_history WHERE portalId = :portalId")
    suspend fun clearHistoryForPortal(portalId: Long)
}
