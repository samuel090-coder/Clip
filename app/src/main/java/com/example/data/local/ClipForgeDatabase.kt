package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [VideoProjectEntity::class, GeneratedClipEntity::class],
    version = 2,
    exportSchema = false
)
abstract class ClipForgeDatabase : RoomDatabase() {
    abstract fun clipForgeDao(): ClipForgeDao

    companion object {
        @Volatile
        private var INSTANCE: ClipForgeDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE generated_clips ADD COLUMN fitMode TEXT NOT NULL DEFAULT 'FILL_CROP'"
                )
                db.execSQL(
                    "ALTER TABLE generated_clips ADD COLUMN exportQuality TEXT NOT NULL DEFAULT 'QUALITY_4K'"
                )
            }
        }

        fun getInstance(context: Context): ClipForgeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ClipForgeDatabase::class.java,
                    "clipforge.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
