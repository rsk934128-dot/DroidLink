package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.model.CallRecordingEntity
import com.example.data.model.UserAccountEntity

@Database(
    entities = [CallRecordingEntity::class, UserAccountEntity::class],
    version = 2,
    exportSchema = false
)
abstract class DroidLinkDatabase : RoomDatabase() {
    abstract fun callRecordingDao(): CallRecordingDao
    abstract fun userAccountDao(): UserAccountDao

    companion object {
        @Volatile
        private var INSTANCE: DroidLinkDatabase? = null

        fun getInstance(context: Context): DroidLinkDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DroidLinkDatabase::class.java,
                    "droidlink.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
