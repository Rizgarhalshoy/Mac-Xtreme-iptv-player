package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class KurdStbConverters {
    @TypeConverter
    fun fromPortalType(value: PortalType): String = value.name

    @TypeConverter
    fun toPortalType(value: String): PortalType =
        runCatching { PortalType.valueOf(value) }.getOrDefault(PortalType.M3U_URL)

    @TypeConverter
    fun fromContentType(value: ContentType): String = value.name

    @TypeConverter
    fun toContentType(value: String): ContentType =
        runCatching { ContentType.valueOf(value) }.getOrDefault(ContentType.LIVE)
}

@Database(
    entities = [
        PortalEntity::class,
        CategoryEntity::class,
        StreamItemEntity::class,
        EpgProgramEntity::class,
        WatchHistoryEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
@TypeConverters(KurdStbConverters::class)
abstract class KurdStbDatabase : RoomDatabase() {
    abstract fun dao(): KurdStbDao

    companion object {
        @Volatile
        private var INSTANCE: KurdStbDatabase? = null

        fun getInstance(context: Context): KurdStbDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    KurdStbDatabase::class.java,
                    "kurdstb.db",
                )
                    .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
