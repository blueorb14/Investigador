package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ResearchDatabase
import com.example.data.ResearchRepository
import com.example.engine.DocumentContentBlock
import com.example.engine.DocumentImageLoader
import com.example.engine.DocumentImageSupport
import com.example.engine.ImageAssetManager
import com.example.engine.ImageLoadResult
import com.example.engine.UrlExtractionTestHelper
import com.example.model.ExtractedImage
import com.example.model.ExtractionDiagnostics
import com.example.model.ImageDownloadStatus
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.VerificationStatus
import com.example.ui.components.DocumentImageBlock
import com.example.ui.components.decodeSampledImageBitmapFromBytes
import com.example.ui.theme.ResearchHubTheme
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ImageVisualization0312Test {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: ResearchDatabase
    private lateinit var repository: ResearchRepository
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ResearchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ResearchRepository(db.researchDao())
        tempDir = Files.createTempDirectory("rhub_img_vis_0312").toFile()
    }

    @After
    fun tearDown() {
        db.close()
        tempDir.deleteRecursively()
    }

    private fun createValidPngBytes(width: Int = 24, height: Int = 16, color: Int = Color.BLUE): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    @Test
    fun `valid image decodes with preserved aspect ratio and bounds`() {
        val wideBytes = createValidPngBytes(width = 320, height = 160)
        val decoded = decodeSampledImageBitmapFromBytes(wideBytes, maxDimensionPx = 1280)
        assertNotNull(decoded)
        assertEquals(320, decoded!!.width)
        assertEquals(160, decoded.height)

        val sampled = decodeSampledImageBitmapFromBytes(wideBytes, maxDimensionPx = 100)
        assertNotNull(sampled)
        assertTrue(sampled!!.width <= 160 && sampled.height <= 100)
    }

    @Test
    fun `local image loads even with stale DETECTED status and hits cache on repeat`() = runBlocking {
        val pngBytes = createValidPngBytes(32, 24)
        val localFile = File(tempDir, "diagram_cached.png").apply { writeBytes(pngBytes) }
        val loader = DocumentImageLoader(allowLocalAddressesForTesting = true)

        val image = ExtractedImage(
            id = "img_1",
            alt = "Diagrama local",
            url = "https://example.org/diagram.png",
            localPath = localFile.absolutePath,
            downloadStatus = ImageDownloadStatus.DETECTED // estado desactualizado heredado
        )

        val first = loader.load(image, "rhub-img:img_1")
        assertTrue(first is ImageLoadResult.Loaded)
        first as ImageLoadResult.Loaded
        assertTrue(first.isLocal)
        assertFalse(first.fromCache)
        assertEquals("image/png", first.mimeType)

        val second = loader.load(image, "rhub-img:img_1")
        assertTrue(second is ImageLoadResult.Loaded)
        second as ImageLoadResult.Loaded
        assertTrue(second.fromCache)
        assertEquals(1, loader.stats().localReads)
        assertEquals(1, loader.stats().cacheHits)
    }

    @Test
    fun `remote image loads over http validates magic bytes and caches without duplicate requests`() = runBlocking {
        val pngBytes = createValidPngBytes(20, 20, Color.GREEN)
        val hits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/photo.png") { exchange ->
            hits.incrementAndGet()
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, pngBytes.size.toLong())
            exchange.responseBody.use { it.write(pngBytes) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val loader = DocumentImageLoader(allowLocalAddressesForTesting = true)

            val first = loader.load(null, "$base/photo.png")
            assertTrue(first is ImageLoadResult.Loaded)
            first as ImageLoadResult.Loaded
            assertFalse(first.isLocal)
            assertFalse(first.fromCache)
            assertEquals("image/png", first.mimeType)

            val second = loader.load(null, "$base/photo.png")
            assertTrue(second is ImageLoadResult.Loaded)
            assertTrue((second as ImageLoadResult.Loaded).fromCache)
            assertEquals(1, hits.get())
            assertEquals(1, loader.stats().networkFetches)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `relative URLs resolve against base URL including spaces parent segments and protocol-relative`() {
        val base = "https://docs.example.org/guides/v2/index.html"
        assertEquals(
            "https://docs.example.org/guides/v2/img/chart.png",
            DocumentImageSupport.resolveUrl(base, "img/chart.png")
        )
        assertEquals(
            "https://docs.example.org/guides/assets/logo.png",
            DocumentImageSupport.resolveUrl(base, "../assets/logo.png")
        )
        assertEquals(
            "https://docs.example.org/static/banner.png",
            DocumentImageSupport.resolveUrl(base, "/static/banner.png")
        )
        assertEquals(
            "https://cdn.example.org/pic.webp",
            DocumentImageSupport.resolveUrl(base, "//cdn.example.org/pic.webp")
        )
        assertEquals(
            "https://docs.example.org/guides/v2/images/my%20chart.png",
            DocumentImageSupport.resolveUrl(base, "images/my chart.png")
        )
        assertEquals(
            "rhub-img:img_3",
            DocumentImageSupport.resolveUrl(base, "rhub-img:img_3")
        )

        // También verificar resolución en el extractor HTML real con ruta con espacio en data-src
        val html = """
            <html><body><article>
              <p>Introducción técnica con figura relativa.</p>
              <img data-src="images/my chart.png" alt="Gráfico relativo"/>
            </article></body></html>
        """.trimIndent()
        val parsed = UrlExtractionTestHelper.parseHtml(html, base)
        val diag = requireNotNull(parsed.diagnostics)
        assertEquals(1, diag.extractedImages.size)
        assertEquals(
            "https://docs.example.org/guides/v2/images/my%20chart.png",
            diag.extractedImages.first().url
        )
    }

    @Test
    fun `invalid blank dangerous and unresolved relative URLs fail safely`() = runBlocking {
        assertEquals("", DocumentImageSupport.resolveUrl(null, ""))
        assertEquals("", DocumentImageSupport.resolveUrl("https://example.org/", "javascript:alert(1)"))
        assertEquals("", DocumentImageSupport.resolveUrl("https://example.org/", "data:image/png;base64,AAAA"))
        assertEquals("", DocumentImageSupport.resolveUrl("https://example.org/", "file:///etc/passwd"))
        assertEquals("", DocumentImageSupport.resolveUrl(null, "relative/path.png"))

        val loader = DocumentImageLoader(allowLocalAddressesForTesting = false)
        assertTrue(loader.load(null, "") is ImageLoadResult.Failed)
        assertTrue(loader.load(null, "file:///etc/passwd") is ImageLoadResult.Failed)
        assertTrue(loader.load(null, "data:image/png;base64,AAAA") is ImageLoadResult.Failed)
        assertTrue(loader.load(null, "http://127.0.0.1:8080/secret.png") is ImageLoadResult.Failed)
        assertTrue(loader.load(null, "rhub-img:img_99") is ImageLoadResult.Failed)
    }

    @Test
    fun `http errors html disguise and svg return honest failure or unsupported states`() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/notfound.png") { ex ->
            ex.sendResponseHeaders(404, -1)
            ex.close()
        }
        server.createContext("/servererror.png") { ex ->
            ex.sendResponseHeaders(500, -1)
            ex.close()
        }
        server.createContext("/fake.png") { ex ->
            val html = "<html><body>Error</body></html>".toByteArray()
            ex.responseHeaders.add("Content-Type", "image/png")
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }
        server.createContext("/diagram.svg") { ex ->
            val svg = "<svg xmlns='http://www.w3.org/2000/svg'></svg>".toByteArray()
            ex.responseHeaders.add("Content-Type", "image/svg+xml")
            ex.sendResponseHeaders(200, svg.size.toLong())
            ex.responseBody.use { it.write(svg) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val loader = DocumentImageLoader(allowLocalAddressesForTesting = true)

            val r404 = loader.load(null, "$base/notfound.png") as ImageLoadResult.Failed
            assertTrue(r404.reason.contains("404"))
            assertFalse(r404.canRetry)

            val r500 = loader.load(null, "$base/servererror.png") as ImageLoadResult.Failed
            assertTrue(r500.reason.contains("500"))
            assertTrue(r500.canRetry)

            val rFake = loader.load(null, "$base/fake.png") as ImageLoadResult.Failed
            assertFalse(rFake.canRetry)

            val rSvg = loader.load(null, "$base/diagram.svg")
            assertTrue(rSvg is ImageLoadResult.UnsupportedFormat)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `missing or corrupt local resource falls back to valid remote image and ImageAssetManager redownloads corrupt cache`() = runBlocking {
        val validBytes = createValidPngBytes(18, 18, Color.RED)
        val hits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/recover.png") { ex ->
            hits.incrementAndGet()
            ex.responseHeaders.add("Content-Type", "image/png")
            ex.sendResponseHeaders(200, validBytes.size.toLong())
            ex.responseBody.use { it.write(validBytes) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val loader = DocumentImageLoader(allowLocalAddressesForTesting = true)

            // 1. Archivo local ausente sin URL remota -> error limpio
            val missingOnly = ExtractedImage(
                id = "img_missing",
                alt = "Perdida",
                url = "",
                localPath = File(tempDir, "gone.png").absolutePath,
                downloadStatus = ImageDownloadStatus.DOWNLOADED
            )
            assertTrue(loader.load(missingOnly, "rhub-img:img_missing") is ImageLoadResult.Failed)

            // 2. Archivo local corrupto CON URL remota válida -> respaldo remoto automático
            val researchDir = File(tempDir, "res_corrupt").apply { mkdirs() }
            val corruptFile = File(researchDir, "corrupt.png").apply { writeText("not-a-png") }
            val corruptWithRemote = ExtractedImage(
                id = "img_recover",
                alt = "Recuperable",
                url = "$base/recover.png",
                localPath = corruptFile.absolutePath,
                downloadStatus = ImageDownloadStatus.DOWNLOADED
            )
            val fallbackResult = loader.load(corruptWithRemote, "rhub-img:img_recover")
            assertTrue(fallbackResult is ImageLoadResult.Loaded)
            fallbackResult as ImageLoadResult.Loaded
            assertFalse(fallbackResult.isLocal)
            assertEquals("image/png", fallbackResult.mimeType)
            assertEquals(1, hits.get())

            // 3. ImageAssetManager tampoco confía en archivo local corrupto y lo vuelve a descargar
            val manager = ImageAssetManager(
                imagesRootDir = tempDir,
                allowLocalAddressesForTesting = true
            )
            val refreshed = manager.downloadImagesForResearch(
                researchId = "res_corrupt",
                images = listOf(corruptWithRemote)
            )
            assertEquals(ImageDownloadStatus.DOWNLOADED, refreshed.first().downloadStatus)
            assertEquals("image/png", refreshed.first().mimeType)
            assertEquals(2, hits.get())
            assertTrue(File(refreshed.first().localPath!!).readBytes().contentEquals(validBytes))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `markdown parser supports inline linked titled angle-bracket and nested-bracket images without breaking tables or code`() {
        val md = """
            ## Sección con imágenes
            Texto previo ![Figura [1]](img/diagram.png "Arquitectura") y texto posterior.
            [![Logotipo](https://example.org/logo.png)](https://example.org)
            ![Espacios](<https://example.org/my chart.png>)
            - ![Icono](rhub-img:img_1)

            ```kotlin
            val literal = "![no es imagen](https://example.org/code.png)"
            ```

            | Columna A | Columna B |
            | --- | --- |
            | Valor 1 | Valor 2 |
        """.trimIndent()

        val blocks = DocumentImageSupport.splitStructuredBlocks(md)

        assertTrue(blocks[0] is DocumentContentBlock.Heading)
        val images = blocks.filterIsInstance<DocumentContentBlock.ImageBlock>()
        assertEquals(4, images.size)
        assertEquals("Figura [1]", images[0].alt)
        assertEquals("img/diagram.png", images[0].reference)
        assertEquals("Arquitectura", images[0].title)
        assertEquals("Logotipo", images[1].alt)
        assertEquals("https://example.org/logo.png", images[1].reference)
        assertEquals("Espacios", images[2].alt)
        assertEquals("https://example.org/my chart.png", images[2].reference)
        assertEquals("Icono", images[3].alt)
        assertEquals("rhub-img:img_1", images[3].reference)

        // El bloque de código conserva literalmente ![no es imagen]
        val codeBlocks = blocks.filterIsInstance<DocumentContentBlock.Code>()
        assertEquals(1, codeBlocks.size)
        assertTrue(codeBlocks.first().code.contains("![no es imagen]"))

        // La tabla permanece intacta
        val tables = blocks.filterIsInstance<DocumentContentBlock.TableBlock>()
        assertEquals(1, tables.size)
        assertEquals(3, tables.first().lines.size)

        // El texto antes y después de la imagen inline se conserva
        val paragraphs = blocks.filterIsInstance<DocumentContentBlock.Paragraph>()
        assertTrue(paragraphs.any { it.text.contains("Texto previo") })
        assertTrue(paragraphs.any { it.text.contains("y texto posterior.") })

        // Descripción accesible usa alt
        assertEquals("Figura [1]", DocumentImageSupport.accessibleImageDescription(null, "Figura [1]"))
        assertEquals("Imagen del documento", DocumentImageSupport.accessibleImageDescription(null, ""))
    }

    @Test
    fun `multiple images resolve across relative references avoid multi-source id collision and obey lru cache cap`() = runBlocking {
        val src1Img = ExtractedImage(id = "img_1", alt = "Fuente 1", url = "https://a.example.org/one.png")
        val src2Img = ExtractedImage(id = "img_1", alt = "Fuente 2", url = "https://b.example.org/two.png")
        assertNotEquals(
            DocumentImageSupport.imageDedupKey(src1Img),
            DocumentImageSupport.imageDedupKey(src2Img)
        )

        val relResolved = DocumentImageSupport.resolveImageForBlock(
            reference = "assets/chart.png",
            sourceImages = listOf(
                ExtractedImage(id = "img_rel", alt = "Chart", url = "https://docs.example.org/v1/assets/chart.png")
            ),
            baseUrl = "https://docs.example.org/v1/page.html"
        )
        assertNotNull(relResolved)
        assertEquals("img_rel", relResolved!!.id)

        // Caché LRU acotada expulsa la entrada más antigua al superar el límite
        val b1 = createValidPngBytes(12, 12, Color.BLUE)
        val b2 = createValidPngBytes(12, 12, Color.GREEN)
        val f1 = File(tempDir, "i1.png").apply { writeBytes(b1) }
        val f2 = File(tempDir, "i2.png").apply { writeBytes(b2) }
        val maxCap = maxOf(b1.size, b2.size).toLong() + 4L
        val loader = DocumentImageLoader(maxCacheBytes = maxCap)

        loader.load(ExtractedImage("1", "1", "", localPath = f1.absolutePath), "rhub-img:1")
        loader.load(ExtractedImage("2", "2", "", localPath = f2.absolutePath), "rhub-img:2")
        assertEquals(1, loader.stats().cachedEntries)
        assertTrue(loader.stats().cachedBytes <= maxCap)
    }

    @Test
    fun `saved research recovered from Room restores image metadata and supplementary lines hide raw url`() = runBlocking {
        val localPng = File(tempDir, "persisted.png").apply { writeBytes(createValidPngBytes(30, 20)) }
        val savedRecord = ResearchRecord(
            id = "rec-saved-img",
            title = "Investigación guardada",
            queryDescription = "Recuperación de imágenes",
            expectedResults = "",
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_000_000L,
            status = ResearchStatus.COMPLETED,
            progressPercent = 100,
            development = "Párrafo inicial\n\n![Diagrama persistido](rhub-img:img_1)\n\nPárrafo final",
            supplementaryMaterial = "- Diagrama persistido — https://example.org/persisted.png [Descargada localmente]",
            sources = listOf(
                ResearchSource(
                    id = "src-1",
                    researchId = "rec-saved-img",
                    originalUrl = "https://example.org/article",
                    title = "Artículo",
                    consultedAt = 1_700_000_000_000L,
                    httpStatusCode = 200,
                    extractedContent = "![Diagrama persistido](rhub-img:img_1)",
                    extractionStatus = SourceExtractionStatus.EXTRACTED,
                    verificationStatus = VerificationStatus.EXTRACTED_ONLY,
                    diagnostics = ExtractionDiagnostics(
                        imagesWithAltCount = 1,
                        imagesDownloadedCount = 1,
                        extractedImages = listOf(
                            ExtractedImage(
                                id = "img_1",
                                alt = "Diagrama persistido",
                                url = "https://example.org/persisted.png",
                                localPath = localPng.absolutePath,
                                downloadStatus = ImageDownloadStatus.DOWNLOADED
                            )
                        )
                    )
                )
            )
        )

        repository.save(savedRecord)
        val restored = repository.getById("rec-saved-img")
        assertNotNull(restored)
        val blocks = DocumentImageSupport.splitStructuredBlocks(restored!!.development)
        val imgBlock = blocks.filterIsInstance<DocumentContentBlock.ImageBlock>().single()
        val matched = DocumentImageSupport.resolveImageForBlock(
            reference = imgBlock.reference,
            sourceImages = restored.sources.flatMap { it.diagnostics?.extractedImages.orEmpty() }
        )
        assertNotNull(matched)

        val loader = DocumentImageLoader()
        val loaded = loader.load(matched, imgBlock.reference)
        assertTrue(loaded is ImageLoadResult.Loaded)
        assertTrue((loaded as ImageLoadResult.Loaded).isLocal)

        val suppRow = DocumentImageSupport.parseSupplementaryImageLine(restored.supplementaryMaterial)
        assertNotNull(suppRow)
        assertEquals("Diagrama persistido", suppRow!!.description)
        assertEquals("Descargada localmente", suppRow.statusLabel)
        assertEquals("https://example.org/persisted.png", suppRow.url)
    }

    @Test
    fun `compose DocumentImageBlock renders bitmap with alt as contentDescription and hides filename or path`() {
        val localPng = File(tempDir, "secret_internal_name_42.png").apply {
            writeBytes(createValidPngBytes(48, 32, Color.CYAN))
        }
        val loader = DocumentImageLoader()
        val image = ExtractedImage(
            id = "img_ui",
            alt = "Arquitectura del sistema",
            url = "https://example.org/secret_internal_name_42.png",
            localPath = localPng.absolutePath,
            downloadStatus = ImageDownloadStatus.DOWNLOADED
        )

        composeRule.setContent {
            ResearchHubTheme {
                DocumentImageBlock(
                    image = image,
                    fallbackAlt = "Arquitectura del sistema",
                    fallbackRef = "rhub-img:img_ui",
                    onOpenUrl = {},
                    imageLoader = loader
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Cargando").fetchSemanticsNodes().isEmpty() &&
                runCatching {
                    composeRule.onNodeWithTag("document_image_rendered").assertExists()
                }.isSuccess
        }

        composeRule.onNodeWithTag("document_image_rendered").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Arquitectura del sistema").assertExists()
        // El nombre de archivo, la ruta local y la URL NO deben mostrarse como texto principal
        assertTrue(composeRule.onAllNodesWithText("secret_internal_name_42.png", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText(localPng.absolutePath, substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `compose DocumentImageBlock shows clear visual fallback on missing local image without leaking path`() {
        val missingFile = File(tempDir, "missing_file_xyz.png")
        val loader = DocumentImageLoader()
        val image = ExtractedImage(
            id = "img_err",
            alt = "Imagen perdida",
            url = "",
            localPath = missingFile.absolutePath,
            downloadStatus = ImageDownloadStatus.DOWNLOADED
        )

        composeRule.setContent {
            ResearchHubTheme {
                DocumentImageBlock(
                    image = image,
                    fallbackAlt = "Imagen perdida",
                    fallbackRef = "rhub-img:img_err",
                    onOpenUrl = {},
                    imageLoader = loader
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("document_image_error").assertExists()
            }.isSuccess
        }

        composeRule.onNodeWithText("No se pudo mostrar la imagen").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("missing_file_xyz.png", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText(missingFile.absolutePath, substring = true).fetchSemanticsNodes().isEmpty())
    }
}
