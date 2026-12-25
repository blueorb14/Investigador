# Informe de implementación — Research Hub `0.2.1.2`

- **Versión pública:** `0.2.1.2`
- **Versión interna:** `0.2.1.2.0.2026`
- **`versionCode`:** `8`
- **Rama:** correctiva `0.2.1.x` (NO se inicia `0.2.2` ni se modifica el roadmap)
- **APK generado:** `dist/ResearchHub-v0.2.1.2-debug.apk`
- **Tamaño APK:** `22,567,796` bytes
- **SHA-256 APK:** `a10ded8ee9f15535657d44cd5e74017564d96d3f7bdd45cbf77cedb3cd16ed37`
- **Certificado V2 SHA-256:** `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7` (coincide con la firma original)
- **Respaldo base intacto:** `backups/research_hub_0.2.1.1_baseline_backup.zip`

## Objetivo
Reparar de extremo a extremo la extracción, validación, almacenamiento local, empaquetado `.rhub` y visualización real en Jetpack Compose de imágenes web (sin dependencias nuevas y sin migración de Room).

## Causa raíz corregida
1. `StructuredContentParser` descartaba silenciosamente imágenes sin `alt`/`caption`, ignoraba `<picture>`/`<source>`, `srcset`, `data-srcset`, `data-lazy-src`, `data-original`, dimensiones en `style="width:..px; height:..px"`, y no emitía marcadores inline en orden de lectura.
2. No existía gestor de descarga/caché local validada (`ImageAssetManager`).
3. `.rhub` no empaquetaba ni restauraba binarios de imágenes bajo `images/`.
4. `ResearchDetailScreen` no renderizaba bitmaps locales inline ni galería de respaldo para imágenes en celdas de tabla o registros previos.

## Archivos creados / modificados
- `app/build.gradle.kts` (`versionCode = 8`, `0.2.1.2` / `0.2.1.2.0.2026`).
- `app/src/main/java/com/example/model/ExtractionDiagnostics.kt` (`ImageDownloadStatus`, campos con valores por defecto en `ExtractedImage`, contadores `imagesDownloadedCount` / `imagesFailedCount`; `alt` y `url` conservados como primeros parámetros posicionales).
- `app/src/main/java/com/example/engine/ImageAssetManager.kt` (nuevo: HTTP/HTTPS exclusivo, validación MIME + magic bytes PNG/JPEG/GIF/WebP/BMP, rechazo SVG como `UNSUPPORTED_FORMAT`, límites 3 MB/imagen y 12 MB/investigación, escritura atómica `.tmp`, deduplicación por URL y limpieza).
- `app/src/main/java/com/example/engine/StructuredContentParser.kt` (`<img>`, `<picture>`, `<source>`, `srcset`, `data-src*`, `sizes`, `loading`, `style` px, `alt=""` conservado como `SIN_ALT`, SVG como `UNSUPPORTED_FORMAT`, imágenes dentro de `<table>`, marcadores `![alt](rhub-img:<id>)` en orden de lectura).
- `app/src/main/java/com/example/io/DocumentFormatter.kt` (`RHUB_IMAGE_SCHEME`, resolución de `rhub-img:<id>` a URL HTTP/HTTPS real en exportación Markdown, estados de descarga en material complementario y diagnóstico).
- `app/src/main/java/com/example/io/RhubFormatManager.kt` (empaquetado de imágenes verificadas en `images/`, sustitución de rutas locales por `rhub-zip:images/...`, restauración segura con Zip Slip y magic bytes en importación, compatibilidad retroactiva con `.rhub` sin `images/`).
- `app/src/main/java/com/example/io/TextImportManager.kt` (reenvío opcional de `targetImagesDir`).
- `app/src/main/java/com/example/ui/ResearchViewModel.kt` y `app/src/main/java/com/example/engine/ResearchWorker.kt` (descarga/validación tras extracción, actualización de conteos en Room y limpieza en eliminación / inicio).
- `app/src/main/java/com/example/ui/screens/ResearchDetailScreen.kt` (`ContentBlock.ImageBlock`, `ImageDocumentBlock` con decodificación muestreada en `Dispatchers.IO` ≤ 1024 px, tarjetas honestas de error/SVG/sin archivo, galería adicional para imágenes no inline).
- `app/src/test/java/com/example/ImageExtraction0212Test.kt` (4 pruebas nuevas).

## Verificación automatizada
- `./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain` → **`BUILD SUCCESSFUL`**.
- **49/49 pruebas JVM aprobadas** (0 fallos, 0 errores), incluyendo:
  - Extracción integral de `<img>`, `<picture>`, `<source>`, `srcset`, `data-src`, carga diferida, `alt=""`, SVG, tabla con `<img>`, tracker `1×1`, `data:` URI y resolución contra `finalUrl`.
  - Servidor HTTP local real verificando magic bytes, HTML camuflado como `image/png`, límite de tamaño, SVG, HTTP 404, esquema `file://`, deduplicación y limpieza.
  - Snapshot real `regressions/nist_pqc.html`: 3/3 PNG FIPS (203, 204, 205) con dimensiones `width=200`, `height=258/259` leídas de `style=`.
  - Roundtrip `.rhub` con imagen real bajo `images/` sin fuga de ruta local del dispositivo.
- **No verificado en dispositivo físico Moto G52** (sin emulador/ADB en este entorno).
