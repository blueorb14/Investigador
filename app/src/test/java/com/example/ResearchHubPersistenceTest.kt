package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ResearchDatabase
import com.example.data.ResearchRepository
import com.example.model.ExtractedImage
import com.example.model.ExtractedLink
import com.example.model.ExtractionDiagnostics
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.VerificationStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ResearchHubPersistenceTest {

    private lateinit var db: ResearchDatabase
    private lateinit var repository: ResearchRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ResearchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ResearchRepository(db.researchDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `room saves reloads updates and deletes research with sources`() = runTest {
        val created = repository.createInitialRecord(
            queryDescription = "Persistencia local con Room",
            expectedResults = "Sobrevivir al reinicio",
            url = "https://example.org/room"
        )

        val fetched = repository.getById(created.id)
        assertNotNull(fetched)
        assertEquals(ResearchStatus.PENDING, fetched!!.status)
        assertEquals(1, fetched.sources.size)
        assertEquals("https://example.org/room", fetched.sources.first().originalUrl)

        repository.updateMetadata(
            id = created.id,
            title = "Título editado",
            queryDescription = fetched.queryDescription,
            expectedResults = fetched.expectedResults,
            summary = "Resumen editado",
            development = "Desarrollo editado",
            supplementaryMaterial = "Extra",
            provisionalSynthesis = "Síntesis provisional editada"
        )
        repository.updateTaskState(created.id, ResearchStatus.COMPLETED, 100, null)

        val all = repository.observeAll().first()
        assertEquals(1, all.size)
        assertEquals("Título editado", all.first().title)
        assertEquals(ResearchStatus.COMPLETED, all.first().status)

        repository.deleteById(created.id)
        assertNull(repository.getById(created.id))
        assertTrue(repository.observeAll().first().isEmpty())
    }

    @Test
    fun `room migration 1 to 2 preserves existing data and stores new diagnostics`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile: File = context.getDatabasePath("migration_test_v1_v2.db")
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

        // Create authentic v1 schema without extraction_diagnostics_json
        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `researches` (
                `id` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `query_description` TEXT NOT NULL,
                `expected_results` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `status` TEXT NOT NULL,
                `progress_percent` INTEGER NOT NULL,
                `summary` TEXT NOT NULL,
                `development` TEXT NOT NULL,
                `supplementary_material` TEXT NOT NULL,
                `provisional_synthesis` TEXT NOT NULL,
                `error_message` TEXT,
                `imported_from` TEXT,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `sources` (
                `id` TEXT NOT NULL,
                `research_id` TEXT NOT NULL,
                `input_type` TEXT NOT NULL,
                `original_url` TEXT NOT NULL,
                `final_url` TEXT,
                `title` TEXT NOT NULL,
                `consulted_at` INTEGER,
                `http_status_code` INTEGER,
                `extracted_content` TEXT NOT NULL,
                `extraction_status` TEXT NOT NULL,
                `verification_status` TEXT NOT NULL,
                `error_detail` TEXT,
                `local_attachment_path` TEXT,
                `content_mime_type` TEXT,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`research_id`) REFERENCES `researches`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_sources_research_id` ON `sources` (`research_id`)")
        rawDb.execSQL(
            """
            INSERT INTO `researches` VALUES (
                'legacy-res-1', 'Bucle while v0.1', 'Consulta original', 'Ejemplos',
                1700000000000, 1700000001000, 'COMPLETED', 100,
                'Resumen v0.1', 'Desarrollo v0.1', '', 'Síntesis v0.1', NULL, NULL
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            INSERT INTO `sources` VALUES (
                'legacy-src-1', 'legacy-res-1', 'URL', 'https://en.cppreference.com/w/cpp/language/while',
                'https://en.cppreference.com/w/cpp/language/while', 'while loop - cppreference.com',
                1700000000500, 200, 'Contenido v0.1', 'EXTRACTED', 'EXTRACTED_ONLY', NULL, NULL, 'text/html'
            )
            """.trimIndent()
        )
        rawDb.version = 1
        rawDb.close()

        // Reopen with Room v2 applying real MIGRATION_1_2
        val migratedDb = Room.databaseBuilder(context, ResearchDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*ResearchDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val migratedRepo = ResearchRepository(migratedDb.researchDao())
            val preserved = migratedRepo.getById("legacy-res-1")
            assertNotNull(preserved)
            assertEquals("Bucle while v0.1", preserved!!.title)
            assertEquals("Resumen v0.1", preserved.summary)
            assertEquals(1, preserved.sources.size)
            assertEquals("while loop - cppreference.com", preserved.sources.first().title)
            assertNull(preserved.sources.first().diagnostics)

            // Now update the preserved source with v0.1.1 ExtractionDiagnostics and verify round-trip
            val diagnostics = ExtractionDiagnostics(
                contentSourceKind = "MediaWiki / Documentación",
                selectedContainer = "#mw-content-text .mw-parser-output",
                headingsCount = 3,
                paragraphsCount = 5,
                codeBlocksCount = 2,
                tablesCount = 1,
                relevantLinksCount = 1,
                imagesWithAltCount = 1,
                discardedElementsCount = 4,
                extractedChars = 1234,
                extractedLinks = listOf(ExtractedLink("for loop", "https://en.cppreference.com/w/cpp/language/for")),
                extractedImages = listOf(ExtractedImage("Diagrama de flujo", "https://example.org/flow.png"))
            )
            migratedRepo.save(
                preserved.copy(
                    summary = "Resumen actualizado",
                    development = "Desarrollo actualizado",
                    supplementaryMaterial = "Enlaces",
                    provisionalSynthesis = "Síntesis final provisional",
                    updatedAt = 1700000002000,
                    sources = listOf(
                        preserved.sources.first().copy(
                            extractedContent = "```cpp\nwhile (cond) { }\n```",
                            consultedAt = 1700000002000,
                            extractionStatus = SourceExtractionStatus.EXTRACTED,
                            verificationStatus = VerificationStatus.EXTRACTED_ONLY,
                            diagnostics = diagnostics
                        )
                    )
                )
            )

            val reloaded = migratedRepo.getById("legacy-res-1")
            assertNotNull(reloaded)
            val savedDiag = reloaded!!.sources.first().diagnostics
            assertNotNull(savedDiag)
            assertEquals("MediaWiki / Documentación", savedDiag!!.contentSourceKind)
            assertEquals(2, savedDiag.codeBlocksCount)
            assertEquals(1, savedDiag.tablesCount)
            assertEquals(1, savedDiag.extractedLinks.size)
            assertEquals(1, savedDiag.extractedImages.size)
            assertEquals(VerificationStatus.EXTRACTED_ONLY, reloaded.sources.first().verificationStatus)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }
}
