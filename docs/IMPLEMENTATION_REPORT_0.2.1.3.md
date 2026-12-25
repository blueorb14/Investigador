# Informe de implementación — Research Hub `0.2.1.3`

- **Versión pública:** `0.2.1.3`
- **Versión interna:** `0.2.1.3.0.2026`
- **`versionCode`:** `9`
- **Rama:** correctiva `0.2.1.x` (NO se inicia `0.2.2` ni se modifica el roadmap)
- **APK generado:** `dist/ResearchHub-v0.2.1.3-debug.apk`
- **Tamaño APK:** `22,494,206` bytes
- **SHA-256 APK:** `71fccf3da34baf6a77fd691c0117c6e04e76a1677f179f00500436c2d2e88e87`
- **Certificado V2 SHA-256:** `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`
- **Respaldo base intacto:** `backups/research_hub_0.2.1.1_baseline_backup.zip`

## Objetivo
Reparar de extremo a extremo la extracción, persistencia estructurada y renderizado visual en Compose de tablas HTML (sin migración de Room y sin dependencias nuevas).

## Causa raíz corregida
1. La rama `"figure"` en `StructuredContentParser` solo procesaba imágenes y omitía tablas y bloques `<pre>` anidados (como `Technical summary` en MDN `<img>`).
2. `appendStandardTable` recortaba silenciosamente tablas de más de 8 columnas (`coerceAtMost(8)`) y usaba `table.select("tr")`, lo cual mezclaba filas de tablas anidadas dentro de la tabla padre y perdía `<thead>`, `<tbody>`, `<tfoot>`, `<caption>`, `rowspan`, `colspan` y alineación.
3. `ResearchDetailScreen` mostraba texto plano monoespaciado separado por `|` en lugar de una rejilla visual real.

## Archivos creados / modificados
- `app/build.gradle.kts` (`versionCode = 9`, `0.2.1.3` / `0.2.1.3.0.2026`).
- `app/src/main/java/com/example/model/ExtractionDiagnostics.kt` (`TableSection`, `TableCellAlign`, `TableCellData`, `TableRowData`, `StructuredTable`, campo por defecto `extractedTables`).
- `app/src/main/java/com/example/engine/StructuredContentParser.kt` (parseo directo de `thead`/`tbody`/`tfoot`/`caption`/`th`/`td`, `rowspan`, `colspan`, alineación, tablas sin cabecera, tablas anidadas sin contaminación, eliminación del recorte silencioso de 8 columnas, límite seguro explícito `MAX_TABLE_ROWS = 200`, extracción de tablas y `<pre>` dentro de `<figure>`).
- `app/src/main/java/com/example/ui/components/StructuredTableView.kt` (nuevo componente Compose con `layoutTableGrid()`, `parseMarkdownTable()` de respaldo para registros antiguos, cabeceras/pies diferenciados, bordes, texto envuelto, alineación, desplazamiento horizontal, celdas combinadas y paginación para tablas >30 filas).
- `app/src/main/java/com/example/ui/screens/ResearchDetailScreen.kt` (sustitución del texto plano `|` por `StructuredTableView`).
- `app/src/test/java/com/example/TableExtraction0213Test.kt` (4 pruebas nuevas).

## Verificación automatizada
- `./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain` → **`BUILD SUCCESSFUL`**.
- **53/53 pruebas JVM aprobadas** (0 fallos, 0 errores), incluyendo:
  - Snapshot real `regressions/owasp_pqc.html`: **5/5 tablas** con dimensiones exactas `(6×3, 4×4, 7×4, 5×2, 5×2)` y cabecera `<thead>`.
  - Snapshot real `regressions/mdn_img.html`: **2/2 tablas recuperadas** (incluyendo `Technical summary` dentro de `<figure class="table-container">`).
  - Tabla compleja con `rowspan`, `colspan`, `thead`/`tbody`/`tfoot`, `<caption>`, alineación, tabla anidada sin mezcla de filas, tabla sin cabecera y tabla de **12 columnas sin recorte**.
  - Validación de `layoutTableGrid()`, respaldo `parseMarkdownTable()`, roundtrip `.rhub` y retrocompatibilidad JSON.
- **No verificado en dispositivo físico Moto G52** (sin emulador/ADB en este entorno).
