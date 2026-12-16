package com.clipvault.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class ClipTypeConverters {
    @TypeConverter
    fun fromItemType(value: ClipItemType): String = value.name

    @TypeConverter
    fun toItemType(value: String): ClipItemType = ClipItemType.valueOf(value)

    @TypeConverter
    fun fromCategory(value: ClipCategory): String = value.name

    @TypeConverter
    fun toCategory(value: String): ClipCategory = ClipCategory.valueOf(value)

    @TypeConverter
    fun fromSyncStatus(value: SyncStatus): String = value.name

    @TypeConverter
    fun toSyncStatus(value: String): SyncStatus = SyncStatus.valueOf(value)
}

@Database(
    entities = [ClipItemEntity::class],
    version = 1,
    exportSchema = true
)
@TypeConverters(ClipTypeConverters::class)
abstract class ClipDatabase : RoomDatabase() {
    abstract fun clipDao(): ClipDao

    companion object {
        @Volatile
        private var instance: ClipDatabase? = null

        fun getInstance(context: Context): ClipDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ClipDatabase::class.java,
                    "clipvault.db"
                ).build().also { instance = it }
            }
        }
    }
}
