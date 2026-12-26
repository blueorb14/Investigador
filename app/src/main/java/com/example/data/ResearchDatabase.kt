package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ResearchEntity::class, SourceEntity::class, AcademicCandidateEntity::class],
    version = 3,
    exportSchema = false
)
abstract class ResearchDatabase : RoomDatabase() {
    abstract fun researchDao(): ResearchDao
    abstract fun academicCandidateDao(): AcademicCandidateDao

    companion object {
        const val DATABASE_NAME = "research_hub.db"

        @Volatile
        private var instance: ResearchDatabase? = null

        /**
         * Migración explícita no destructiva v1 -> v2:
         * añade la columna opcional extraction_diagnostics_json en la tabla sources
         * conservando todas las investigaciones y fuentes existentes del usuario.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE sources ADD COLUMN extraction_diagnostics_json TEXT DEFAULT NULL"
                )
            }
        }

        /**
         * Migración explícita no destructiva v2 -> v3 (DEC-07):
         * crea la tabla independiente academic_candidates con clave foránea
         * en cascada hacia researches y sin alterar investigaciones ni fuentes previas.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `academic_candidates` (
                        `id` TEXT NOT NULL,
                        `research_id` TEXT NOT NULL,
                        `providers_json` TEXT NOT NULL,
                        `query_origin` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `authors_json` TEXT NOT NULL,
                        `publication_year` INTEGER,
                        `venue_or_journal` TEXT,
                        `doi_raw` TEXT,
                        `doi_normalized` TEXT,
                        `candidate_url` TEXT,
                        `canonical_url` TEXT,
                        `abstract_snippet` TEXT,
                        `relevance_score` REAL NOT NULL,
                        `relevance_factors_json` TEXT NOT NULL,
                        `candidate_state` TEXT NOT NULL,
                        `possible_duplicate_of` TEXT,
                        `promoted_source_id` TEXT,
                        `discovered_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`research_id`) REFERENCES `researches`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_academic_candidates_research_id` " +
                        "ON `academic_candidates` (`research_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_academic_candidates_research_id_doi_normalized` " +
                        "ON `academic_candidates` (`research_id`, `doi_normalized`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_academic_candidates_research_id_canonical_url` " +
                        "ON `academic_candidates` (`research_id`, `canonical_url`)"
                )
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)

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
