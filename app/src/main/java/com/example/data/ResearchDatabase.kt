package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ResearchEntity::class, SourceEntity::class],
    version = 1,
    exportSchema = false
)
abstract class ResearchDatabase : RoomDatabase() {
    abstract fun researchDao(): ResearchDao

    companion object {
        const val DATABASE_NAME = "research_hub.db"

        @Volatile
        private var instance: ResearchDatabase? = null

        /**
         * Plantilla de migraciones explícitas.
         * Regla del proyecto: nunca usar fallbackToDestructiveMigration() para
         * evitar la pérdida de investigaciones del usuario al actualizar la app.
         */
        val ALL_MIGRATIONS: Array<Migration> = emptyArray()

        fun getInstance(context: Context): ResearchDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ResearchDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                    .also { instance = it }
            }
        }
    }
}

/**
 * Ejemplo documentado de migración futura no destructiva (referencia v1 -> v2):
 * object Migration1To2 : Migration(1, 2) { override fun migrate(db: SupportSQLiteDatabase) { ... } }
 */
@Suppress("unused")
private fun interface MigrationPlaceholder {
    fun migrate(db: SupportSQLiteDatabase)
}
