package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ResearchDatabase
import com.example.data.ResearchRepository
import com.example.model.AcademicCandidate
import com.example.model.AcademicProviderId
import com.example.model.CandidateState
import com.example.model.RelevanceFactor
import com.example.model.SourceExtractionStatus
import com.example.model.VerificationStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AcademicDiscoveryMigrationTest {

    @Test
    fun `room migration 2 to 3 preserves existing researches sources and diagnostics`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile: File = context.getDatabasePath("migration_test_v2_v3.db")
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        createV2SchemaAndSeed(rawDb)
        rawDb.version = 2
        rawDb.close()

        val migratedDb = Room.databaseBuilder(context, ResearchDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*ResearchDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = ResearchRepository(migratedDb.researchDao(), migratedDb.academicCandidateDao())
            val record = repo.getById("res-v2-1")
            assertNotNull(record)
            assertEquals("Revisión sistemática v2", record!!.title)
            assertEquals("Resumen v2 intacto", record.summary)
            assertEquals(1, record.sources.size)
            assertEquals("https://example.org/v2-paper", record.sources.first().originalUrl)
            assertEquals(VerificationStatus.EXTRACTED_ONLY, record.sources.first().verificationStatus)
            assertNotNull(record.sources.first().diagnostics)

            // Store discovered candidates in the new independent table
            val c1 = AcademicCandidate(
                id = "cand-1",
                researchId = "res-v2-1",
                providers = listOf(AcademicProviderId.CROSSREF, AcademicProviderId.OPENALEX),
                queryOrigin = "systematic review",
                title = "Systematic Review Methodology in Software Engineering",
                authors = listOf("Ada Lovelace"),
                publicationYear = 2024,
                venueOrJournal = "Empirical SE",
                doiRaw = "10.1234/sr.2024",
                doiNormalized = "10.1234/sr.2024",
                candidateUrl = "https://doi.org/10.1234/sr.2024",
                canonicalUrl = "https://doi.org/10.1234/sr.2024",
                abstractSnippet = "Resumen candidato muy extenso que no debe cargarse en observeSummaries.",
                relevanceScore = 85.0,
                relevanceFactors = listOf(RelevanceFactor("has_doi", "DOI", 10.0, "ok")),
                state = CandidateState.DISCOVERED
            )
            repo.saveDiscoveredCandidates("res-v2-1", listOf(c1))

            val loadedCandidates = repo.getCandidates("res-v2-1")
            assertEquals(1, loadedCandidates.size)
            assertEquals(CandidateState.DISCOVERED, loadedCandidates.first().state)
            assertEquals(2, loadedCandidates.first().providers.size)

            // observeSummaryRows must remain untouched and show only promoted sources (still 1)
            val summaries = repo.observeSummaries().first()
            assertEquals(1, summaries.size)
            assertEquals(1, summaries.first().sourceCount)

            // Transactional promotion creates UNVERIFIED source (never USER_REVIEWED)
            val promotedSource = repo.promoteCandidateToSource("cand-1")
            assertNotNull(promotedSource)
            assertEquals(VerificationStatus.UNVERIFIED, promotedSource!!.verificationStatus)
            assertEquals(SourceExtractionStatus.PENDING, promotedSource.extractionStatus)
            assertNull(repo.promoteCandidateToSource("cand-1")) // Cannot double-promote

            val afterPromoteRecord = repo.getById("res-v2-1")!!
            assertEquals(2, afterPromoteRecord.sources.size)
            val afterPromoteCandidate = repo.getCandidates("res-v2-1").first()
            assertEquals(CandidateState.PROMOTED_TO_SOURCE, afterPromoteCandidate.state)
            assertEquals(promotedSource.id, afterPromoteCandidate.promotedSourceId)

            // Saving new candidates must preserve already promoted records
            val c2 = c1.copy(id = "cand-2", title = "Another Paper", doiNormalized = "10.5678/other", canonicalUrl = "https://doi.org/10.5678/other")
            repo.saveDiscoveredCandidates("res-v2-1", listOf(c1.copy(id = "cand-dup"), c2))
            val preservedAfterSave = repo.getCandidates("res-v2-1")
            assertEquals(2, preservedAfterSave.size)
            assertTrue(preservedAfterSave.any { it.id == "cand-1" && it.state == CandidateState.PROMOTED_TO_SOURCE })
            assertTrue(preservedAfterSave.any { it.id == "cand-2" && it.state == CandidateState.DISCOVERED })

            // Deleting research cascades cleanly to both sources and academic_candidates
            repo.deleteById("res-v2-1")
            assertNull(repo.getById("res-v2-1"))
            assertTrue(repo.getCandidates("res-v2-1").isEmpty())
            assertEquals(0, migratedDb.academicCandidateDao().countByResearchId("res-v2-1"))
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun `room chained migration 1 to 2 to 3 preserves legacy records`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile: File = context.getDatabasePath("migration_test_v1_v3.db")
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `researches` (
                `id` TEXT NOT NULL, `title` TEXT NOT NULL, `query_description` TEXT NOT NULL,
                `expected_results` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL,
                `status` TEXT NOT NULL, `progress_percent` INTEGER NOT NULL, `summary` TEXT NOT NULL,
                `development` TEXT NOT NULL, `supplementary_material` TEXT NOT NULL,
                `provisional_synthesis` TEXT NOT NULL, `error_message` TEXT, `imported_from` TEXT,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `sources` (
                `id` TEXT NOT NULL, `research_id` TEXT NOT NULL, `input_type` TEXT NOT NULL,
                `original_url` TEXT NOT NULL, `final_url` TEXT, `title` TEXT NOT NULL,
                `consulted_at` INTEGER, `http_status_code` INTEGER, `extracted_content` TEXT NOT NULL,
                `extraction_status` TEXT NOT NULL, `verification_status` TEXT NOT NULL,
                `error_detail` TEXT, `local_attachment_path` TEXT, `content_mime_type` TEXT,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`research_id`) REFERENCES `researches`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_sources_research_id` ON `sources` (`research_id`)")
        rawDb.execSQL(
            """
            INSERT INTO `researches` VALUES (
                'res-v1', 'Legado v1', 'Consulta', 'Notas', 1700000000000, 1700000000000,
                'COMPLETED', 100, 'Resumen v1', 'Dev v1', '', 'Síntesis v1', NULL, NULL
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            INSERT INTO `sources` VALUES (
                'src-v1', 'res-v1', 'URL', 'https://example.org/v1', 'https://example.org/v1',
                'Fuente v1', 1700000000000, 200, 'Texto v1', 'EXTRACTED', 'EXTRACTED_ONLY', NULL, NULL, 'text/html'
            )
            """.trimIndent()
        )
        rawDb.version = 1
        rawDb.close()

        val migratedDb = Room.databaseBuilder(context, ResearchDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*ResearchDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = ResearchRepository(migratedDb.researchDao(), migratedDb.academicCandidateDao())
            val record = repo.getById("res-v1")
            assertNotNull(record)
            assertEquals("Legado v1", record!!.title)
            assertEquals(1, record.sources.size)
            assertEquals("Texto v1", record.sources.first().extractedContent)
            assertNull(record.sources.first().diagnostics)
            assertFalse(VerificationStatus.entries.any { it.name == "DISCOVERED" })
            assertTrue(CandidateState.entries.any { it.name == "DISCOVERED" })
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    private fun createV2SchemaAndSeed(rawDb: SQLiteDatabase) {
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `researches` (
                `id` TEXT NOT NULL, `title` TEXT NOT NULL, `query_description` TEXT NOT NULL,
                `expected_results` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL,
                `status` TEXT NOT NULL, `progress_percent` INTEGER NOT NULL, `summary` TEXT NOT NULL,
                `development` TEXT NOT NULL, `supplementary_material` TEXT NOT NULL,
                `provisional_synthesis` TEXT NOT NULL, `error_message` TEXT, `imported_from` TEXT,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `sources` (
                `id` TEXT NOT NULL, `research_id` TEXT NOT NULL, `input_type` TEXT NOT NULL,
                `original_url` TEXT NOT NULL, `final_url` TEXT, `title` TEXT NOT NULL,
                `consulted_at` INTEGER, `http_status_code` INTEGER, `extracted_content` TEXT NOT NULL,
                `extraction_status` TEXT NOT NULL, `verification_status` TEXT NOT NULL,
                `error_detail` TEXT, `local_attachment_path` TEXT, `content_mime_type` TEXT,
                `extraction_diagnostics_json` TEXT,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`research_id`) REFERENCES `researches`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_sources_research_id` ON `sources` (`research_id`)")
        rawDb.execSQL(
            """
            INSERT INTO `researches` VALUES (
                'res-v2-1', 'Revisión sistemática v2', 'systematic review', 'Evidencia',
                1710000000000, 1710000005000, 'COMPLETED', 100,
                'Resumen v2 intacto', 'Desarrollo v2', 'Extra', 'Síntesis v2', NULL, NULL
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            INSERT INTO `sources` VALUES (
                'src-v2-1', 'res-v2-1', 'URL', 'https://example.org/v2-paper', 'https://example.org/v2-paper',
                'Paper v2', 1710000001000, 200, 'Contenido extraído v2', 'EXTRACTED', 'EXTRACTED_ONLY',
                NULL, NULL, 'text/html', '{"contentSourceKind":"HTML","extractedChars":19}'
            )
            """.trimIndent()
        )
    }
}
