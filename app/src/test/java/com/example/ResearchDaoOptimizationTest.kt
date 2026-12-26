package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ResearchDatabase
import com.example.data.ResearchRepository
import com.example.data.toEntity
import com.example.io.DocumentFormatter
import com.example.io.RhubFormatManager
import com.example.model.ExtractedImage
import com.example.model.ExtractedLink
import com.example.model.ExtractionDiagnostics
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.SourceInputType
import com.example.model.VerificationStatus
import java.io.ByteArrayInputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ResearchDaoOptimizationTest {

    private lateinit var db: ResearchDatabase
    private lateinit var repository: ResearchRepository
    private val capturedQueries = CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        capturedQueries.clear()
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ResearchDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryCallback(
                { sqlQuery, _ -> capturedQueries.add(sqlQuery) },
                Executor { command -> command.run() }
            )
            .build()
        repository = ResearchRepository(db.researchDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun richDiagnostics(): ExtractionDiagnostics = ExtractionDiagnostics(
        contentSourceKind = "Artículo técnico",
        selectedContainer = "article.main",
        headingsCount = 5,
        paragraphsCount = 24,
        listItemsCount = 10,
        codeBlocksCount = 3,
        tablesCount = 2,
        relevantLinksCount = 2,
        imagesWithAltCount = 1,
        discardedElementsCount = 8,
        extractedChars = 50_000,
        extractedLinks = listOf(
            ExtractedLink("Referencia A", "https://example.org/ref-a"),
            ExtractedLink("Referencia B", "https://example.org/ref-b")
        ),
        extractedImages = listOf(
            ExtractedImage(alt = "Diagrama", url = "https://example.org/diag.png")
        )
    )

    private fun buildSource(
        id: String,
        researchId: String,
        url: String,
        content: String = "Contenido corto",
        diagnostics: ExtractionDiagnostics? = null
    ): ResearchSource = ResearchSource(
        id = id,
        researchId = researchId,
        inputType = SourceInputType.URL,
        originalUrl = url,
        finalUrl = url,
        title = "Fuente $id",
        consultedAt = 1_700_000_000_000L,
        httpStatusCode = 200,
        extractedContent = content,
        extractionStatus = SourceExtractionStatus.EXTRACTED,
        verificationStatus = VerificationStatus.EXTRACTED_ONLY,
        diagnostics = diagnostics
    )

    private fun buildRecord(
        id: String,
        title: String,
        queryDescription: String,
        summary: String,
        updatedAt: Long,
        status: ResearchStatus = ResearchStatus.COMPLETED,
        progressPercent: Int = 100,
        importedFrom: String? = null,
        development: String = "Desarrollo completo",
        sources: List<ResearchSource> = emptyList()
    ): ResearchRecord = ResearchRecord(
        id = id,
        title = title,
        queryDescription = queryDescription,
        expectedResults = "Resultados esperados",
        createdAt = updatedAt - 1_000L,
        updatedAt = updatedAt,
        status = status,
        progressPercent = progressPercent,
        summary = summary,
        development = development,
        supplementaryMaterial = "Material complementario",
        provisionalSynthesis = "Síntesis provisional",
        importedFrom = importedFrom,
        sources = sources
    )

    @Test
    fun `lightweight query omits extracted_content diagnostics and relation select star`() = runTest {
        val largeContent = "A".repeat(AppInfo.MAX_EXTRACTED_TEXT_CHARS)
        val record = buildRecord(
            id = "res-heavy",
            title = "Investigación pesada",
            queryDescription = "Prueba de proyección SQL",
            summary = "Resumen breve",
            updatedAt = 2_000L,
            sources = listOf(
                buildSource(
                    id = "src-1",
                    researchId = "res-heavy",
                    url = "https://example.org/heavy",
                    content = largeContent,
                    diagnostics = richDiagnostics()
                )
            )
        )
        repository.save(record)

        capturedQueries.clear()
        val summaries = repository.observeSummaries().first()
        val dataSelectQueries = capturedQueries.filter { query ->
            val lower = query.trimStart().lowercase()
            lower.startsWith("select") &&
                (lower.contains("researches") || lower.contains("sources"))
        }

        assertEquals(1, summaries.size)
        assertEquals(
            "Se esperaba una única consulta SELECT sobre researches/sources sin @Relation. Ejecutadas: $dataSelectQueries",
            1,
            dataSelectQueries.size
        )
        val sql = dataSelectQueries.single().lowercase()
        assertTrue("Debe consultar FROM researches", sql.contains("from researches"))
        assertTrue("Debe usar LEFT JOIN sources", sql.contains("left join sources"))
        assertFalse("No debe seleccionar extracted_content", sql.contains("extracted_content"))
        assertFalse("No debe seleccionar extraction_diagnostics_json", sql.contains("extraction_diagnostics_json"))
        assertFalse("No debe seleccionar development", sql.contains("development"))
        assertFalse("No debe seleccionar supplementary_material", sql.contains("supplementary_material"))
        assertFalse("No debe seleccionar provisional_synthesis", sql.contains("provisional_synthesis"))
        assertFalse("No debe usar SELECT *", sql.contains("select *"))

        // Contraste con observeAll(): mantiene @Relation y SELECT *
        capturedQueries.clear()
        val full = repository.observeAll().first()
        val fullDataQueries = capturedQueries.filter { query ->
            val lower = query.trimStart().lowercase()
            lower.startsWith("select") &&
                (lower.contains("researches") || lower.contains("sources"))
        }
        assertEquals(1, full.size)
        assertTrue(
            "observeAll() debe ejecutar al menos 2 consultas (@Relation). Ejecutadas: $fullDataQueries",
            fullDataQueries.size >= 2
        )
        assertTrue(
            "observeAll() consulta extracted_content y extraction_diagnostics_json de sources",
            fullDataQueries.any { query ->
                val lower = query.lowercase()
                lower.contains("sources") &&
                    lower.contains("extracted_content") &&
                    lower.contains("extraction_diagnostics_json")
            }
        )
    }

    @Test
    fun `summaries handle zero one and multiple sources without duplication`() = runTest {
        val noSource = buildRecord(
            id = "r-0",
            title = "Sin fuentes",
            queryDescription = "Nota local",
            summary = "Solo texto",
            updatedAt = 1_000L,
            sources = emptyList()
        )
        val oneSource = buildRecord(
            id = "r-1",
            title = "Una fuente",
            queryDescription = "Estudio puntual",
            summary = "Resumen 1",
            updatedAt = 2_000L,
            sources = listOf(buildSource("s-1", "r-1", "https://example.org/uno"))
        )
        val multiSource = buildRecord(
            id = "r-3",
            title = "Varias fuentes",
            queryDescription = "Contraste",
            summary = "Resumen 3",
            updatedAt = 3_000L,
            importedFrom = "Markdown: notas.md",
            sources = listOf(
                buildSource("s-b", "r-3", "https://example.org/b"),
                buildSource("s-a", "r-3", "https://example.org/a"),
                buildSource("s-c", "r-3", "")
            )
        )
        repository.save(noSource)
        repository.save(oneSource)
        repository.save(multiSource)

        val summaries = repository.observeSummaries().first()
        assertEquals(3, summaries.size)

        // Orden descendente por updated_at
        assertEquals(listOf("r-3", "r-1", "r-0"), summaries.map { it.id })

        val s0 = summaries.first { it.id == "r-0" }
        assertEquals(0, s0.sourceCount)
        assertNull(s0.primarySourceUrl)
        assertTrue(s0.sourceUrls.isEmpty())

        val s1 = summaries.first { it.id == "r-1" }
        assertEquals(1, s1.sourceCount)
        assertEquals("https://example.org/uno", s1.primarySourceUrl)
        assertEquals(listOf("https://example.org/uno"), s1.sourceUrls)

        val s3 = summaries.first { it.id == "r-3" }
        assertEquals(3, s3.sourceCount)
        assertEquals("Markdown: notas.md", s3.importedFrom)
        // ORDER BY s.id ASC -> s-a, s-b, s-c (la fuente con URL vacía también se cuenta)
        assertEquals("https://example.org/a", s3.primarySourceUrl)
        assertEquals(
            listOf("https://example.org/a", "https://example.org/b", ""),
            s3.sourceUrls
        )
    }

    @Test
    fun `filters work by title description originalUrl and status`() = runTest {
        repository.save(
            buildRecord(
                id = "r-alpha",
                title = "Criptografía poscuántica",
                queryDescription = "Estándares NIST recientes",
                summary = "Resumen alpha",
                updatedAt = 3_000L,
                status = ResearchStatus.COMPLETED,
                sources = listOf(
                    buildSource("s-1", "r-alpha", "https://csrc.nist.gov/pqc"),
                    buildSource("s-2", "r-alpha", "https://owasp.org/pqc-guide")
                )
            )
        )
        repository.save(
            buildRecord(
                id = "r-beta",
                title = "Compiladores modernos",
                queryDescription = "Optimizaciones LLVM en ARM",
                summary = "Resumen beta",
                updatedAt = 2_000L,
                status = ResearchStatus.ERROR,
                sources = listOf(buildSource("s-3", "r-beta", "https://llvm.org/docs"))
            )
        )
        repository.save(
            buildRecord(
                id = "r-gamma",
                title = "Notas locales",
                queryDescription = "Sin enlaces externos",
                summary = "Borrador",
                updatedAt = 1_000L,
                status = ResearchStatus.PENDING,
                sources = emptyList()
            )
        )

        val summaries = repository.observeSummaries().first()

        // Por título
        assertEquals(
            listOf("r-alpha"),
            summaries.filter { it.matchesFilter("poscuántica", null) }.map { it.id }
        )
        // Por descripción
        assertEquals(
            listOf("r-beta"),
            summaries.filter { it.matchesFilter("llvm en arm", null) }.map { it.id }
        )
        // Por URL original de una fuente secundaria
        assertEquals(
            listOf("r-alpha"),
            summaries.filter { it.matchesFilter("owasp.org/pqc-guide", null) }.map { it.id }
        )
        // Por estado
        assertEquals(
            listOf("r-gamma"),
            summaries.filter { it.matchesFilter("", ResearchStatus.PENDING) }.map { it.id }
        )
        // Combinado (texto + estado que no coincide)
        assertTrue(summaries.filter { it.matchesFilter("poscuántica", ResearchStatus.ERROR) }.isEmpty())
    }

    @Test
    fun `ordering uses updated_at descending with deterministic id tiebreaker`() = runTest {
        repository.save(buildRecord("id-z", "Z", "q", "s", updatedAt = 5_000L))
        repository.save(buildRecord("id-a", "A", "q", "s", updatedAt = 5_000L))
        repository.save(buildRecord("id-old", "Old", "q", "s", updatedAt = 1_000L))
        repository.save(buildRecord("id-new", "New", "q", "s", updatedAt = 9_000L))

        val summaries = repository.observeSummaries().first()
        assertEquals(listOf("id-new", "id-a", "id-z", "id-old"), summaries.map { it.id })
    }

    @Test
    fun `observeSummaries emits reactively on insert update source change and delete`() = runBlocking {
        val emissions = Channel<List<com.example.model.ResearchSummary>>(capacity = Channel.UNLIMITED)
        val collectJob = launch(Dispatchers.IO) {
            repository.observeSummaries().collect { emissions.send(it) }
        }
        try {
            suspend fun awaitNext(): List<com.example.model.ResearchSummary> =
                withTimeout(5_000L) { emissions.receive() }

            // Emisión inicial vacía
            assertTrue(awaitNext().isEmpty())

            // Inserción sin fuentes
            val created = buildRecord(
                id = "react-1",
                title = "Inicial",
                queryDescription = "Tema",
                summary = "Resumen inicial",
                updatedAt = 1_000L,
                status = ResearchStatus.PENDING,
                progressPercent = 0
            )
            repository.save(created)
            val afterInsert = awaitNext()
            assertEquals(1, afterInsert.size)
            assertEquals(0, afterInsert.single().sourceCount)

            // Actualización de estado/progreso
            repository.updateTaskState("react-1", ResearchStatus.IN_PROGRESS, 45, null)
            val afterProgress = awaitNext()
            assertEquals(ResearchStatus.IN_PROGRESS, afterProgress.single().status)
            assertEquals(45, afterProgress.single().progressPercent)

            // Adición de fuentes en tabla sources
            repository.save(
                created.copy(
                    status = ResearchStatus.COMPLETED,
                    progressPercent = 100,
                    updatedAt = 2_000L,
                    sources = listOf(
                        buildSource("rs-1", "react-1", "https://example.org/react-1"),
                        buildSource("rs-2", "react-1", "https://example.org/react-2")
                    )
                )
            )
            val afterSources = awaitNext()
            assertEquals(1, afterSources.size)
            assertEquals(2, afterSources.single().sourceCount)
            assertEquals(ResearchStatus.COMPLETED, afterSources.single().status)

            // Actualización directa solo en tabla sources (sin tocar researches)
            db.researchDao().insertSources(
                listOf(buildSource("rs-3", "react-1", "https://example.org/react-3").toEntity())
            )
            val afterSourceOnlyInsert = awaitNext()
            assertEquals(1, afterSourceOnlyInsert.size)
            assertEquals(3, afterSourceOnlyInsert.single().sourceCount)

            // Eliminación
            repository.deleteById("react-1")
            assertTrue(awaitNext().isEmpty())
        } finally {
            collectJob.cancel()
        }
    }

    @Test
    fun `full detail queries and exports preserve 50k content and diagnostics without loss`() = runTest {
        val largeContent = buildString {
            append("# Título principal\n\n")
            repeat(2_000) { idx ->
                append("Bloque $idx: contenido técnico verificable.\n")
            }
        }.take(AppInfo.MAX_EXTRACTED_TEXT_CHARS)
        assertEquals(AppInfo.MAX_EXTRACTED_TEXT_CHARS, largeContent.length)

        val diagnostics = richDiagnostics()
        val original = buildRecord(
            id = "res-export",
            title = "Preservación completa",
            queryDescription = "Verificar 50k chars y diagnósticos",
            summary = "Resumen completo",
            development = largeContent,
            updatedAt = 10_000L,
            sources = listOf(
                buildSource(
                    id = "src-export-1",
                    researchId = "res-export",
                    url = "https://example.org/spec",
                    content = largeContent,
                    diagnostics = diagnostics
                )
            )
        )
        repository.save(original)

        // El listado devuelve resumen ligero sin perder la fila
        val summary = repository.observeSummaries().first().single()
        assertEquals("res-export", summary.id)
        assertEquals(1, summary.sourceCount)
        assertEquals("https://example.org/spec", summary.primarySourceUrl)

        // Consulta por ID (getById y observeById) conserva todo
        val byId = repository.getById("res-export")
        val observedById = repository.observeById("res-export").first()
        assertNotNull(byId)
        assertNotNull(observedById)
        assertEquals(largeContent, byId!!.sources.single().extractedContent)
        assertEquals(largeContent, observedById!!.sources.single().extractedContent)
        assertEquals(diagnostics, byId.sources.single().diagnostics)
        assertEquals(largeContent, byId.development)

        // Exportación Markdown preserva el contenido íntegro
        val markdown = DocumentFormatter.toMarkdown(byId)
        assertTrue(markdown.contains(largeContent.take(200)))
        assertTrue(markdown.contains(largeContent.takeLast(200)))

        // Exportación e importación RHUB preservan los 50.000 caracteres y diagnósticos
        val rhubManager = RhubFormatManager()
        val rhubBytes = rhubManager.exportToBytes(byId)
        val imported = rhubManager.importFromStream(
            inputStream = ByteArrayInputStream(rhubBytes),
            sourceFileName = "preservacion.rhub"
        ).getOrThrow()

        assertEquals(1, imported.sources.size)
        assertEquals(largeContent, imported.sources.single().extractedContent)
        assertEquals(diagnostics, imported.sources.single().diagnostics)
        assertEquals(largeContent, imported.development)
    }
}
