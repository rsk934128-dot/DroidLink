package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.CallRecordingEntity
import com.example.data.model.UserAccountEntity

@Database(
    entities = [CallRecordingEntity::class, UserAccountEntity::class],
    version = 5,
    exportSchema = false
)
abstract class DroidLinkDatabase : RoomDatabase() {
    abstract fun callRecordingDao(): CallRecordingDao
    abstract fun userAccountDao(): UserAccountDao

    companion object {
        @Volatile
        private var INSTANCE: DroidLinkDatabase? = null

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN tags TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN localPhoneNumber TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN gpsLat REAL")
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN gpsLon REAL")
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN gpsAccuracyMeters REAL")
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN gpsProvider TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN locationLabel TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN capturedAtLocationMs INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE call_recordings ADD COLUMN notes TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): DroidLinkDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DroidLinkDatabase::class.java,
                    "droidlink.db"
                ).addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
