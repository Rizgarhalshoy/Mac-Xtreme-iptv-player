package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class PortalType {
    STALKER,
    XTREAM,
    M3U_URL,
    M3U_FILE,
}

enum class ContentType {
    LIVE,
    MOVIE,
    SERIES,
}

@Entity(tableName = "portals")
data class PortalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: PortalType,
    val serverUrl: String,
    val macAddress: String = "",
    val username: String = "",
    val password: String = "",
    val epgUrl: String = "",
    val localFileUri: String = "",
    val status: String = "",
    val expiryDate: String = "",
    val maxConnections: String = "",
    val activeConnections: String = "",
    val lastSyncedAt: Long = 0L,
    val liveCount: Int = 0,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
    val deviceSn: String = "",
    val deviceId: String = "",
    val customEndpointPath: String = "",
)

@Entity(
    tableName = "categories",
    foreignKeys = [
        ForeignKey(
            entity = PortalEntity::class,
            parentColumns = ["id"],
            childColumns = ["portalId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("portalId"), Index(value = ["portalId", "contentType"])],
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val portalId: Long,
    val remoteId: String,
    val name: String,
    val contentType: ContentType,
    val isLocked: Boolean = false,
)

@Entity(
    tableName = "stream_items",
    foreignKeys = [
        ForeignKey(
            entity = PortalEntity::class,
            parentColumns = ["id"],
            childColumns = ["portalId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [
        Index("portalId"),
        Index(value = ["portalId", "contentType"]),
        Index(value = ["portalId", "contentType", "categoryId"]),
        Index(value = ["portalId", "remoteId", "contentType"]),
    ],
)
data class StreamItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val portalId: Long,
    val remoteId: String,
    val contentType: ContentType,
    val title: String,
    val categoryId: String,
    val categoryName: String,
    val logoUrl: String = "",
    val streamUrl: String = "",
    val cmd: String = "", // Used by Stalker create_link
    val epgChannelId: String = "",
    val channelNumber: Int = 0,
    val containerExtension: String = "",
    val rating: Float = 0f,
    val year: String = "",
    val plot: String = "",
    val genre: String = "",
    val cast: String = "",
    val director: String = "",
    val duration: String = "",
    val hasCatchup: Boolean = false,
    val catchupDays: Int = 0,
    val isFavorite: Boolean = false,
    val addedAt: Long = 0L,
)

@Entity(
    tableName = "epg_programs",
    foreignKeys = [
        ForeignKey(
            entity = PortalEntity::class,
            parentColumns = ["id"],
            childColumns = ["portalId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [
        Index("portalId"),
        Index(value = ["portalId", "channelEpgId", "startTimeMs"]),
    ],
)
data class EpgProgramEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val portalId: Long,
    val channelEpgId: String,
    val title: String,
    val description: String = "",
    val startTimeMs: Long,
    val endTimeMs: Long,
    val hasArchive: Boolean = false,
)

@Entity(
    tableName = "watch_history",
    foreignKeys = [
        ForeignKey(
            entity = PortalEntity::class,
            parentColumns = ["id"],
            childColumns = ["portalId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("portalId"), Index(value = ["portalId", "streamKey"], unique = true)],
)
data class WatchHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val portalId: Long,
    val streamKey: String,
    val streamItemId: Long,
    val contentType: ContentType,
    val title: String,
    val subtitle: String = "",
    val logoUrl: String = "",
    val streamUrl: String = "",
    val cmd: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lastWatchedAt: Long = System.currentTimeMillis(),
)
