package com.example

import com.example.engine.ImageAssetManager
import com.example.engine.UrlExtractionTestHelper
import com.example.io.DocumentFormatter
import com.example.io.RhubFormatManager
import com.example.model.ExtractedImage
import com.example.model.ExtractionDiagnostics
import com.example.model.ImageDownloadStatus
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.VerificationStatus
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageExtraction0212Test {

    // PNG válido de 1x1 píxel (bytes reales)
    private val validPngBytes: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
    )

    @Test
    fun `extracts img picture source srcset data-src lazy empty-alt svg table-img and inline tokens`() {
        val html = """
            <!doctype html>
            <html>
            <head><title>Prueba integral de imágenes</title></head>
            <body>
              <article>
                <h1>Galería técnica</h1>
                <p>Párrafo introductorio antes de la primera figura.</p>
                <figure>
                  <picture>
                    <source type="image/webp" srcset="img/diagram-400.webp 400w, img/diagram-1200.webp 1200w" sizes="(max-width: 600px) 100vw, 1200px"/>
                    <img src="img/diagram-fallback.png" alt="Diagrama principal" loading="lazy" style="width: 640px; height: 320px;"/>
                  </picture>
                  <figcaption>Arquitectura del protocolo</figcaption>
                </figure>
                <p>Texto intermedio con imagen diferida.</p>
                <p><img data-src="assets/lazy-chart.jpg" data-srcset="assets/lazy-chart-800.jpg 800w, assets/lazy-chart-1600.jpg 1600w" alt="Gráfico diferido" loading="lazy"/></p>
                <p><img src="/icons/no-alt-sample.png" alt=""/></p>
                <p><img src="vectors/logo.svg" alt="Logotipo vectorial"/></p>
                <img src="pixel.gif" width="1" height="1" alt="tracker"/>
                <img src="data:image/png;base64,iVBORw0KGgo=" alt="inline data uri"/>
                <table>
                  <thead><tr><th>Recurso</th><th>Vista</th></tr></thead>
                  <tbody><tr><td>Tabla</td><td><img src="table/cell-thumb.png" alt="Miniatura en tabla"/></td></tr></tbody>
                </table>
              </article>
            </body>
            </html>
        """.trimIndent()

        // URL final tras redirección con subcarpeta
        val finalUrl = "https://docs.example.org/guides/v2/index.html"
        val result = UrlExtractionTestHelper.parseHtml(html, finalUrl)
        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        val diag = requireNotNull(result.diagnostics)

        // Debe conservar las 5 imágenes válidas (picture, lazy, sin alt, svg, tabla) y omitir tracker y data:
        assertEquals(5, diag.extractedImages.size)

        val picImg = diag.extractedImages[0]
        assertEquals("img_1", picImg.id)
        assertEquals("https://docs.example.org/guides/v2/img/diagram-fallback.png", picImg.url)
        assertEquals("picture", picImg.sourceType)
        assertEquals("Arquitectura del protocolo", picImg.caption)
        assertEquals(640, picImg.width)
        assertEquals(320, picImg.height)
        assertTrue(picImg.isLazyLoaded)
        assertEquals("(max-width: 600px) 100vw, 1200px", picImg.sizes)

        val lazyImg = diag.extractedImages[1]
        assertEquals("img_2", lazyImg.id)
        assertEquals("https://docs.example.org/guides/v2/assets/lazy-chart.jpg", lazyImg.url)
        assertTrue(lazyImg.isLazyLoaded)
        assertTrue(lazyImg.srcset?.contains("https://docs.example.org/guides/v2/assets/lazy-chart-1600.jpg 1600w") == true)

        val emptyAltImg = diag.extractedImages[2]
        assertEquals("img_3", emptyAltImg.id)
        assertEquals("https://docs.example.org/icons/no-alt-sample.png", emptyAltImg.url)
        assertFalse(emptyAltImg.hasAltText)
        assertEquals(ImageDownloadStatus.DETECTED, emptyAltImg.downloadStatus)
        assertTrue(diag.auditEntries.any { it.ruleId == "images.keep_metadata" && it.integrityStatus == "SIN_ALT" })

        val svgImg = diag.extractedImages[3]
        assertEquals("img_4", svgImg.id)
        assertTrue(svgImg.isSvg)
        assertEquals(ImageDownloadStatus.UNSUPPORTED_FORMAT, svgImg.downloadStatus)

        val tableImg = diag.extractedImages[4]
        assertEquals("img_5", tableImg.id)
        assertEquals("https://docs.example.org/guides/v2/table/cell-thumb.png", tableImg.url)

        // Tracking pixel descartado y data URI registrado como no procesable
        assertTrue(diag.auditEntries.any { it.ruleId == "images.tracking_pixel" })
        assertTrue(diag.auditEntries.any { it.ruleId == "images.invalid_src" })

        // imagesWithAltCount cuenta solo las que tienen alt o caption (4 de 5)
        assertEquals(4, diag.imagesWithAltCount)

        // Tokens inline emitidos en orden de lectura; imagen de tabla NO rompe el bloque Markdown de tabla
        val text = result.extractedText
        val idx1 = text.indexOf("![Diagrama principal](rhub-img:img_1)")
        val idx2 = text.indexOf("![Gráfico diferido](rhub-img:img_2)")
        val idx3 = text.indexOf("![](rhub-img:img_3)")
        val idx4 = text.indexOf("![Logotipo vectorial](rhub-img:img_4)")
        assertTrue(idx1 in 0 until idx2 && idx2 < idx3 && idx3 < idx4)
        assertFalse(text.contains("rhub-img:img_5"))

        // Exportación Markdown resuelve rhub-img:<id> a URLs HTTP/HTTPS reales
        val record = ResearchRecord(
            id = "r-img",
            title = "Prueba imágenes",
            queryDescription = "Verificar resolución",
            expectedResults = "",
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_000_000L,
            status = ResearchStatus.COMPLETED,
            progressPercent = 100,
            development = text,
            sources = listOf(
                ResearchSource(
                    id = "s-img",
                    researchId = "r-img",
                    originalUrl = finalUrl,
                    finalUrl = finalUrl,
                    title = result.title,
                    consultedAt = 1_700_000_000_000L,
                    httpStatusCode = 200,
                    extractedContent = text,
                    extractionStatus = result.status,
                    verificationStatus = VerificationStatus.EXTRACTED_ONLY,
                    diagnostics = diag
                )
            )
        )
        val md = DocumentFormatter.toMarkdown(record)
        assertTrue(md.contains("![Diagrama principal](https://docs.example.org/guides/v2/img/diagram-fallback.png)"))
        assertFalse(md.contains("rhub-img:img_1"))
    }

    @Test
    fun `image asset manager validates magic bytes svg size limit dedup and cleanup over real local http`() = runBlocking {
        val hitCounter = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/ok.png") { exchange ->
            hitCounter.incrementAndGet()
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, validPngBytes.size.toLong())
            exchange.responseBody.use { it.write(validPngBytes) }
        }
        server.createContext("/fake.png") { exchange ->
            val htmlBody = "<html><body>Not an image</body></html>".toByteArray()
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, htmlBody.size.toLong())
            exchange.responseBody.use { it.write(htmlBody) }
        }
        server.createContext("/big.png") { exchange ->
            val big = validPngBytes + ByteArray(2048)
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, big.size.toLong())
            exchange.responseBody.use { it.write(big) }
        }
        server.createContext("/vector.svg") { exchange ->
            val svg = "<svg xmlns='http://www.w3.org/2000/svg'></svg>".toByteArray()
            exchange.responseHeaders.add("Content-Type", "image/svg+xml")
            exchange.sendResponseHeaders(200, svg.size.toLong())
            exchange.responseBody.use { it.write(svg) }
        }
        server.createContext("/missing.png") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.start()

        val tempRoot = Files.createTempDirectory("rhub_img_test").toFile()
        try {
            val manager = ImageAssetManager(
                imagesRootDir = tempRoot,
                allowLocalAddressesForTesting = true,
                maxImageBytes = 1024L,
                maxTotalBytesPerResearch = 4096L
            )
            val base = "http://127.0.0.1:$port"
            val inputs = listOf(
                ExtractedImage(id = "img_1", alt = "Real PNG", url = "$base/ok.png"),
                ExtractedImage(id = "img_2", alt = "Real PNG Dup", url = "$base/ok.png"),
                ExtractedImage(id = "img_3", alt = "HTML disfrazado", url = "$base/fake.png"),
                ExtractedImage(id = "img_4", alt = "Grande", url = "$base/big.png"),
                ExtractedImage(id = "img_5", alt = "SVG", url = "$base/vector.svg"),
                ExtractedImage(id = "img_6", alt = "404", url = "$base/missing.png"),
                ExtractedImage(id = "img_7", alt = "Esquema file", url = "file:///etc/passwd")
            )

            val out = manager.downloadImagesForResearch("res_test", inputs, refererUrl = "$base/")
            assertEquals(7, out.size)

            // Deduplicación: solo 1 descarga HTTP real para /ok.png
            assertEquals(1, hitCounter.get())
            assertEquals(ImageDownloadStatus.DOWNLOADED, out[0].downloadStatus)
            assertEquals("image/png", out[0].mimeType)
            assertEquals(validPngBytes.size.toLong(), out[0].byteSize)
            assertNotNull(out[0].localPath)
            assertTrue(File(out[0].localPath!!).isFile)
            assertEquals(out[0].localPath, out[1].localPath)

            // HTML disfrazado rechazado por magic bytes
            assertEquals(ImageDownloadStatus.FAILED, out[2].downloadStatus)
            assertNull(out[2].localPath)

            // Límite de tamaño
            assertEquals(ImageDownloadStatus.SKIPPED_LIMIT, out[3].downloadStatus)

            // SVG rechazado como formato no compatible
            assertEquals(ImageDownloadStatus.UNSUPPORTED_FORMAT, out[4].downloadStatus)
            assertTrue(out[4].isSvg)

            // HTTP 404 y file://
            assertEquals(ImageDownloadStatus.FAILED, out[5].downloadStatus)
            assertEquals(ImageDownloadStatus.FAILED, out[6].downloadStatus)

            // Limpieza de archivos temporales y de investigación
            val orphanTmp = File(tempRoot, "res_test/orphan.png.tmp").apply { writeText("partial") }
            assertTrue(orphanTmp.exists())
            manager.cleanupTempFiles()
            assertFalse(orphanTmp.exists())

            manager.cleanupResearchImages("res_test")
            assertFalse(File(out[0].localPath!!).exists())
        } finally {
            server.stop(0)
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `nist pqc real snapshot detects all 3 fips png images with style dimensions and absolute urls`() {
        val stream = javaClass.classLoader?.getResourceAsStream("regressions/nist_pqc.html")
            ?: throw AssertionError("Falta fixture regressions/nist_pqc.html")
        val html = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val url = "https://csrc.nist.gov/projects/post-quantum-cryptography"
        val result = UrlExtractionTestHelper.parseHtml(html, url)

        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        val diag = requireNotNull(result.diagnostics)
        assertEquals(3, diag.extractedImages.size)
        assertEquals(3, diag.imagesWithAltCount)

        val urls = diag.extractedImages.map { it.url }
        assertTrue(urls.any { it.endsWith("fips203_title_page.png") && it.startsWith("https://csrc.nist.gov/") })
        assertTrue(urls.any { it.endsWith("fips204_title_page.png") && it.startsWith("https://csrc.nist.gov/") })
        assertTrue(urls.any { it.endsWith("fips205_title_page.png") && it.startsWith("https://csrc.nist.gov/") })

        // Dimensiones leídas de style="height:258px; width:200px"
        assertTrue(diag.extractedImages.all { it.width == 200 && it.height in listOf(258, 259) })

        // Tokens inline emitidos en orden
        assertTrue(result.extractedText.contains("](rhub-img:img_1)"))
        assertTrue(result.extractedText.contains("](rhub-img:img_2)"))
        assertTrue(result.extractedText.contains("](rhub-img:img_3)"))
    }

    @Test
    fun `rhub archive bundles local image under images dir without leaking device path and restores on import`() {
        val tempSrcDir = Files.createTempDirectory("rhub_export_src").toFile()
        val tempImportDir = Files.createTempDirectory("rhub_import_dst").toFile()
        try {
            val localPng = File(tempSrcDir, "fips203.png").apply { writeBytes(validPngBytes) }
            val record = ResearchRecord(
                id = "r-rhub-img",
                title = "NIST PQC con imágenes",
                queryDescription = "Probar empaquetado",
                expectedResults = "",
                createdAt = 1_700_000_000_000L,
                updatedAt = 1_700_000_000_000L,
                status = ResearchStatus.COMPLETED,
                progressPercent = 100,
                development = "![FIPS 203](rhub-img:img_1)",
                sources = listOf(
                    ResearchSource(
                        id = "s1",
                        researchId = "r-rhub-img",
                        originalUrl = "https://csrc.nist.gov/projects/post-quantum-cryptography",
                        title = "NIST PQC",
                        consultedAt = 1_700_000_000_000L,
                        httpStatusCode = 200,
                        extractedContent = "![FIPS 203](rhub-img:img_1)",
                        extractionStatus = SourceExtractionStatus.EXTRACTED,
                        verificationStatus = VerificationStatus.EXTRACTED_ONLY,
                        diagnostics = ExtractionDiagnostics(
                            imagesWithAltCount = 1,
                            imagesDownloadedCount = 1,
                            extractedImages = listOf(
                                ExtractedImage(
                                    id = "img_1",
                                    alt = "FIPS 203",
                                    url = "https://csrc.nist.gov/fips203.png",
                                    mimeType = "image/png",
                                    byteSize = validPngBytes.size.toLong(),
                                    localPath = localPng.absolutePath,
                                    downloadStatus = ImageDownloadStatus.DOWNLOADED
                                )
                            )
                        )
                    )
                )
            )

            val manager = RhubFormatManager()
            val out = ByteArrayOutputStream()
            manager.exportToStream(record, out)
            val archiveBytes = out.toByteArray()

            // Inspeccionar ZIP: debe tener entrada bajo images/ y sources.json NO debe filtrar ruta absoluta del dispositivo
            val zipEntries = mutableListOf<String>()
            var sourcesJson = ""
            ZipInputStream(ByteArrayInputStream(archiveBytes)).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    zipEntries.add(e.name)
                    if (e.name == "sources.json") {
                        sourcesJson = zis.readBytes().toString(Charsets.UTF_8)
                    }
                    zis.closeEntry()
                    e = zis.nextEntry
                }
            }
            assertTrue(zipEntries.any { it.startsWith("images/") && it.endsWith(".png") })
            assertFalse(sourcesJson.contains(tempSrcDir.absolutePath))
            assertTrue(sourcesJson.contains(RhubFormatManager.RHUB_ZIP_PREFIX))

            // Importar restaurando en tempImportDir
            val imported = manager.importFromStream(
                inputStream = ByteArrayInputStream(archiveBytes),
                sourceFileName = "nist.rhub",
                targetImagesDir = tempImportDir
            )
            assertTrue(imported.exceptionOrNull()?.message ?: "ok", imported.isSuccess)
            val restoredImg = imported.getOrThrow().sources.first().diagnostics!!.extractedImages.first()
            assertEquals(ImageDownloadStatus.DOWNLOADED, restoredImg.downloadStatus)
            assertNotNull(restoredImg.localPath)
            val restoredFile = File(restoredImg.localPath!!)
            assertTrue(restoredFile.isFile)
            assertTrue(restoredFile.absolutePath.startsWith(tempImportDir.absolutePath))
            assertTrue(restoredFile.readBytes().contentEquals(validPngBytes))
        } finally {
            tempSrcDir.deleteRecursively()
            tempImportDir.deleteRecursively()
        }
    }

    @Test
    fun `rhub export marks missing local image as FAILED instead of DOWNLOADED and keeps metadata consistent on import`() {
        val tempImportDir = Files.createTempDirectory("rhub_missing_img_dst").toFile()
        try {
            val missingFile = File(tempImportDir, "does-not-exist.png")
            val record = singleImageRecord(
                ExtractedImage(
                    id = "img_missing",
                    alt = "Imagen ausente",
                    url = "https://example.org/missing.png",
                    mimeType = "image/png",
                    byteSize = 1024L,
                    localPath = missingFile.absolutePath,
                    downloadStatus = ImageDownloadStatus.DOWNLOADED
                )
            )
            val manager = RhubFormatManager()
            val archiveBytes = manager.exportToBytes(record)

            val sourcesJson = readSourcesJsonFromZip(archiveBytes)
            assertFalse(sourcesJson.contains(missingFile.absolutePath))
            assertTrue(sourcesJson.contains("\"FAILED\""))

            val imported = manager.importFromStream(
                inputStream = ByteArrayInputStream(archiveBytes),
                sourceFileName = "missing.rhub",
                targetImagesDir = tempImportDir
            ).getOrThrow()
            val diag = imported.sources.first().diagnostics!!
            val img = diag.extractedImages.first()
            assertEquals(ImageDownloadStatus.FAILED, img.downloadStatus)
            assertNull(img.localPath)
            assertNull(img.byteSize)
            assertNotNull(img.errorReason)
            assertEquals(0, diag.imagesDownloadedCount)
            assertEquals(1, diag.imagesFailedCount)
            assertEquals("https://example.org/missing.png", img.url)
            assertEquals("Imagen ausente", img.alt)
        } finally {
            tempImportDir.deleteRecursively()
        }
    }

    @Test
    fun `rhub export enforces 12 MB total image budget marking overflow images as SKIPPED_LIMIT`() {
        val tempSrcDir = Files.createTempDirectory("rhub_budget_src").toFile()
        val tempImportDir = Files.createTempDirectory("rhub_budget_dst").toFile()
        try {
            val chunkSize = 2_600_000 // ~2.48 MiB each: fits 3 MB individual limit; 5th exceeds 12 MB total
            val images = (1..5).map { idx ->
                val payload = ByteArray(chunkSize)
                validPngBytes.copyInto(payload)
                // Make each file distinct in content and path
                payload[payload.size - 1] = idx.toByte()
                val f = File(tempSrcDir, "img_$idx.png").apply { writeBytes(payload) }
                ExtractedImage(
                    id = "img_$idx",
                    alt = "Imagen $idx",
                    url = "https://example.org/img_$idx.png",
                    mimeType = "image/png",
                    byteSize = f.length(),
                    localPath = f.absolutePath,
                    downloadStatus = ImageDownloadStatus.DOWNLOADED
                )
            }
            val record = ResearchRecord(
                id = "r-budget",
                title = "Presupuesto 12 MB",
                queryDescription = "Probar límite total de imágenes en RHUB",
                expectedResults = "",
                createdAt = 1_700_000_000_000L,
                updatedAt = 1_700_000_000_000L,
                status = ResearchStatus.COMPLETED,
                progressPercent = 100,
                sources = listOf(
                    ResearchSource(
                        id = "s1",
                        researchId = "r-budget",
                        originalUrl = "https://example.org/",
                        title = "Presupuesto",
                        consultedAt = 1_700_000_000_000L,
                        httpStatusCode = 200,
                        extractedContent = "",
                        extractionStatus = SourceExtractionStatus.EXTRACTED,
                        verificationStatus = VerificationStatus.EXTRACTED_ONLY,
                        diagnostics = ExtractionDiagnostics(
                            imagesWithAltCount = 5,
                            imagesDownloadedCount = 5,
                            extractedImages = images
                        )
                    )
                )
            )
            val manager = RhubFormatManager()
            val archiveBytes = manager.exportToBytes(record)

            val imageZipEntries = mutableListOf<String>()
            ZipInputStream(ByteArrayInputStream(archiveBytes)).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    if (e.name.startsWith("images/")) imageZipEntries.add(e.name)
                    zis.closeEntry()
                    e = zis.nextEntry
                }
            }
            assertEquals(4, imageZipEntries.size)

            val imported = manager.importFromStream(
                inputStream = ByteArrayInputStream(archiveBytes),
                sourceFileName = "budget.rhub",
                targetImagesDir = tempImportDir
            ).getOrThrow()
            val diag = imported.sources.first().diagnostics!!
            assertEquals(4, diag.imagesDownloadedCount)
            assertEquals(0, diag.imagesFailedCount)
            assertEquals(4, diag.extractedImages.count { it.downloadStatus == ImageDownloadStatus.DOWNLOADED && it.localPath != null })
            val fifth = diag.extractedImages.last()
            assertEquals(ImageDownloadStatus.SKIPPED_LIMIT, fifth.downloadStatus)
            assertNull(fifth.localPath)
            assertNotNull(fifth.errorReason)
        } finally {
            tempSrcDir.deleteRecursively()
            tempImportDir.deleteRecursively()
        }
    }

    @Test
    fun `rhub export marks oversized individual image and invalid binary consistently`() {
        val tempSrcDir = Files.createTempDirectory("rhub_invalid_src").toFile()
        val tempImportDir = Files.createTempDirectory("rhub_invalid_dst").toFile()
        try {
            val oversized = ByteArray((ImageAssetManager.MAX_IMAGE_BYTES + 1024L).toInt())
            validPngBytes.copyInto(oversized)
            val oversizedFile = File(tempSrcDir, "huge.png").apply { writeBytes(oversized) }
            val fakeFile = File(tempSrcDir, "fake.png").apply { writeText("<html>not an image</html>") }

            val record = ResearchRecord(
                id = "r-invalid-img",
                title = "Imágenes inválidas",
                queryDescription = "Probar límites y magic bytes al exportar",
                expectedResults = "",
                createdAt = 1_700_000_000_000L,
                updatedAt = 1_700_000_000_000L,
                status = ResearchStatus.COMPLETED,
                progressPercent = 100,
                sources = listOf(
                    ResearchSource(
                        id = "s1",
                        researchId = "r-invalid-img",
                        originalUrl = "https://example.org/",
                        title = "Inválidas",
                        consultedAt = 1_700_000_000_000L,
                        httpStatusCode = 200,
                        extractedContent = "",
                        extractionStatus = SourceExtractionStatus.EXTRACTED,
                        verificationStatus = VerificationStatus.EXTRACTED_ONLY,
                        diagnostics = ExtractionDiagnostics(
                            imagesWithAltCount = 2,
                            imagesDownloadedCount = 2,
                            extractedImages = listOf(
                                ExtractedImage(
                                    id = "img_huge",
                                    alt = "Enorme",
                                    url = "https://example.org/huge.png",
                                    localPath = oversizedFile.absolutePath,
                                    downloadStatus = ImageDownloadStatus.DOWNLOADED
                                ),
                                ExtractedImage(
                                    id = "img_fake",
                                    alt = "Falsa",
                                    url = "https://example.org/fake.png",
                                    localPath = fakeFile.absolutePath,
                                    downloadStatus = ImageDownloadStatus.DOWNLOADED
                                )
                            )
                        )
                    )
                )
            )
            val manager = RhubFormatManager()
            val archiveBytes = manager.exportToBytes(record)
            val imported = manager.importFromStream(
                inputStream = ByteArrayInputStream(archiveBytes),
                sourceFileName = "invalid.rhub",
                targetImagesDir = tempImportDir
            ).getOrThrow()
            val diag = imported.sources.first().diagnostics!!
            assertEquals(0, diag.imagesDownloadedCount)
            assertEquals(ImageDownloadStatus.SKIPPED_LIMIT, diag.extractedImages[0].downloadStatus)
            assertNull(diag.extractedImages[0].localPath)
            assertEquals(ImageDownloadStatus.UNSUPPORTED_FORMAT, diag.extractedImages[1].downloadStatus)
            assertNull(diag.extractedImages[1].localPath)
        } finally {
            tempSrcDir.deleteRecursively()
            tempImportDir.deleteRecursively()
        }
    }

    @Test
    fun `rhub export deduplicates shared local image file and restores both metadata entries as DOWNLOADED`() {
        val tempSrcDir = Files.createTempDirectory("rhub_dedup_src").toFile()
        val tempImportDir = Files.createTempDirectory("rhub_dedup_dst").toFile()
        try {
            val sharedPng = File(tempSrcDir, "shared.png").apply { writeBytes(validPngBytes) }
            val record = ResearchRecord(
                id = "r-dedup",
                title = "Imagen compartida",
                queryDescription = "Deduplicación",
                expectedResults = "",
                createdAt = 1_700_000_000_000L,
                updatedAt = 1_700_000_000_000L,
                status = ResearchStatus.COMPLETED,
                progressPercent = 100,
                sources = listOf(
                    ResearchSource(
                        id = "s1",
                        researchId = "r-dedup",
                        originalUrl = "https://example.org/",
                        title = "Dedup",
                        consultedAt = 1_700_000_000_000L,
                        httpStatusCode = 200,
                        extractedContent = "",
                        extractionStatus = SourceExtractionStatus.EXTRACTED,
                        verificationStatus = VerificationStatus.EXTRACTED_ONLY,
                        diagnostics = ExtractionDiagnostics(
                            imagesWithAltCount = 2,
                            imagesDownloadedCount = 2,
                            extractedImages = listOf(
                                ExtractedImage(
                                    id = "img_a",
                                    alt = "A",
                                    url = "https://example.org/a.png",
                                    localPath = sharedPng.absolutePath,
                                    downloadStatus = ImageDownloadStatus.DOWNLOADED
                                ),
                                ExtractedImage(
                                    id = "img_b",
                                    alt = "B",
                                    url = "https://example.org/a.png",
                                    localPath = sharedPng.absolutePath,
                                    downloadStatus = ImageDownloadStatus.DETECTED
                                )
                            )
                        )
                    )
                )
            )
            val manager = RhubFormatManager()
            val archiveBytes = manager.exportToBytes(record)
            var imageCountInZip = 0
            ZipInputStream(ByteArrayInputStream(archiveBytes)).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    if (e.name.startsWith("images/")) imageCountInZip++
                    zis.closeEntry()
                    e = zis.nextEntry
                }
            }
            assertEquals(1, imageCountInZip)

            val imported = manager.importFromStream(
                inputStream = ByteArrayInputStream(archiveBytes),
                sourceFileName = "dedup.rhub",
                targetImagesDir = tempImportDir
            ).getOrThrow()
            val diag = imported.sources.first().diagnostics!!
            assertEquals(2, diag.imagesDownloadedCount)
            assertTrue(diag.extractedImages.all {
                it.downloadStatus == ImageDownloadStatus.DOWNLOADED && it.localPath != null && File(it.localPath).isFile
            })
        } finally {
            tempSrcDir.deleteRecursively()
            tempImportDir.deleteRecursively()
        }
    }

    @Test
    fun `rhub import normalizes legacy DOWNLOADED image with null localPath to DETECTED`() {
        val tempImportDir = Files.createTempDirectory("rhub_legacy_dst").toFile()
        try {
            val legacyZipBytes = ByteArrayOutputStream().apply {
                java.util.zip.ZipOutputStream(this).use { zip ->
                    zip.putNextEntry(java.util.zip.ZipEntry("manifest.json"))
                    zip.write(
                        """{
                          "format":"RHUB","formatVersion":"1.0",
                          "appVersion":"0.2.1.2.0.2026","appPublicVersion":"0.2.1.2",
                          "researchId":"r-legacy","title":"Legacy","queryDescription":"Test",
                          "expectedResults":"","status":"COMPLETED","progressPercent":100,
                          "createdAt":1700000000000,"updatedAt":1700000000000,"exportedAt":1700000000000,
                          "summary":"","development":"","supplementaryMaterial":"","provisionalSynthesis":"",
                          "sourceCount":1
                        }""".toByteArray(Charsets.UTF_8)
                    )
                    zip.closeEntry()
                    zip.putNextEntry(java.util.zip.ZipEntry("sources.json"))
                    zip.write(
                        """{
                          "formatVersion":"1.0",
                          "sources":[{
                            "id":"s1","inputType":"URL","originalUrl":"https://example.org/",
                            "extractionStatus":"EXTRACTED","verificationStatus":"EXTRACTED_ONLY",
                            "diagnostics":{
                              "imagesDownloadedCount":1,
                              "extractedImages":[{
                                "id":"img_1","alt":"Legacy","url":"https://example.org/legacy.png",
                                "localPath":null,"downloadStatus":"DOWNLOADED"
                              }]
                            }
                          }]
                        }""".toByteArray(Charsets.UTF_8)
                    )
                    zip.closeEntry()
                }
            }.toByteArray()

            val imported = RhubFormatManager().importFromStream(
                inputStream = ByteArrayInputStream(legacyZipBytes),
                sourceFileName = "legacy.rhub",
                targetImagesDir = tempImportDir
            ).getOrThrow()
            val diag = imported.sources.first().diagnostics!!
            assertEquals(0, diag.imagesDownloadedCount)
            assertEquals(ImageDownloadStatus.DETECTED, diag.extractedImages.first().downloadStatus)
            assertNull(diag.extractedImages.first().localPath)
            assertNotNull(diag.extractedImages.first().errorReason)
        } finally {
            tempImportDir.deleteRecursively()
        }
    }

    private fun singleImageRecord(image: ExtractedImage): ResearchRecord = ResearchRecord(
        id = "r-single",
        title = "Prueba única imagen",
        queryDescription = "Consistencia RHUB",
        expectedResults = "",
        createdAt = 1_700_000_000_000L,
        updatedAt = 1_700_000_000_000L,
        status = ResearchStatus.COMPLETED,
        progressPercent = 100,
        sources = listOf(
            ResearchSource(
                id = "s1",
                researchId = "r-single",
                originalUrl = "https://example.org/",
                title = "Fuente única",
                consultedAt = 1_700_000_000_000L,
                httpStatusCode = 200,
                extractedContent = "",
                extractionStatus = SourceExtractionStatus.EXTRACTED,
                verificationStatus = VerificationStatus.EXTRACTED_ONLY,
                diagnostics = ExtractionDiagnostics(
                    imagesWithAltCount = 1,
                    imagesDownloadedCount = if (image.downloadStatus == ImageDownloadStatus.DOWNLOADED) 1 else 0,
                    extractedImages = listOf(image)
                )
            )
        )
    )

    private fun readSourcesJsonFromZip(archiveBytes: ByteArray): String {
        ZipInputStream(ByteArrayInputStream(archiveBytes)).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                if (e.name == "sources.json") {
                    return zis.readBytes().toString(Charsets.UTF_8)
                }
                zis.closeEntry()
                e = zis.nextEntry
            }
        }
        return ""
    }
}
