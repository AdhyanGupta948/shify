package com.shify.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ConversionHistoryEntity::class, ConversionJobEntity::class],
    version = 3,
    exportSchema = false
)
abstract class ShifyDatabase : RoomDatabase() {

    abstract fun conversionHistoryDao(): ConversionHistoryDao
    abstract fun conversionJobDao(): ConversionJobDao

    companion object {
        @Volatile
        private var INSTANCE: ShifyDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversion_history ADD COLUMN sourceUri TEXT")
                db.execSQL("ALTER TABLE conversion_history ADD COLUMN outputFileName TEXT")
                db.execSQL("ALTER TABLE conversion_history ADD COLUMN settingsSummary TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE conversion_history ADD COLUMN optionsPayload TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS conversion_jobs (
                        jobId TEXT NOT NULL PRIMARY KEY,
                        batchId TEXT NOT NULL,
                        fileId TEXT NOT NULL,
                        filename TEXT NOT NULL,
                        sourceUri TEXT,
                        sourceFormat TEXT NOT NULL,
                        targetFormat TEXT NOT NULL,
                        family TEXT NOT NULL,
                        originalSizeBytes INTEGER NOT NULL,
                        optionsPayload TEXT NOT NULL,
                        state TEXT NOT NULL,
                        progress REAL NOT NULL,
                        stepDescription TEXT NOT NULL,
                        outputPath TEXT,
                        outputName TEXT,
                        outputSizeBytes INTEGER NOT NULL,
                        failReason TEXT,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE conversion_jobs ADD COLUMN destinationLabel TEXT NOT NULL DEFAULT 'DCIM/SHIFY Conversations'"
                )
            }
        }

        fun getInstance(context: Context): ShifyDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ShifyDatabase::class.java,
                    "shify_history.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
