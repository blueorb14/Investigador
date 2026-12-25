# Informe de implementación — Research Hub `0.2.1` (`0.2.1.0.0.2026`)

- **Versión pública:** `0.2.1` (`versionCode = 6`)
- **Versión interna completa:** `0.2.1.0.0.2026`
- **Paquete (`applicationId`):** `com.aistudio.researchhub.bhxkrn` (sin cambios)
- **Alcance:** exclusivamente auditoría y reparación estructural del extractor (`0.2.1`). No se añadieron dependencias nuevas ni se aplicaron migraciones destructivas.
- **Estado de repositorio:** el contenedor no contiene `.git` ni CLI `gh`, por lo que no se realizó ningún commit, push ni publicación en GitHub Releases.

---

## 1. Defectos confirmados antes de implementar

1. **Descarte de `<header>` interno con título propio del artículo** (`ContentContainerSelector.kt`): cualquier `<header>` dentro de `<main>`/`article` se eliminaba, borrando el `<h1>` en páginas Quarto/Pandoc como RWTH Aachen (`1 Opening Remarks`).
2. **Ausencia de contenedores institucionales** (`ContentContainerSelector.kt`): portales como NIST CSRC usan `<div id="body-section">`, lo que forzaba el respaldo `body` e introducía iconos USWDS (`us_flag_small.png`, `icon-dot-gov.svg`), menús y pies globales.
3. **Doble conteo al eliminar nodos anidados** (`ContentContainerSelector.kt`): si un nodo hijo ya había sido eliminado junto con su padre, podía contabilizarse de nuevo.
4. **Detección incompleta de secciones vacías y limpieza de encabezados** (`StructuredContentParser.kt`): los encabezados consecutivos sin cuerpo no disparaban advertencia antes de sobrescribir `lastHeadingText`, y permanecían marcadores decorativos `¶`/`#` (observados en los 14 encabezados de OWASP PQC).
5. **Omisión de enlaces bibliográficos y citas internas** (`StructuredContentParser.kt`): se descartaban todas las referencias `#ref-*` y no se inspeccionaban `div` bibliográficos (`#ref-*`, `#bib-*`, `.csl-entry`), `td`, `th`, `figcaption` ni enlaces directos dentro de `div`.
6. **Pérdidas silenciosas de enlaces, imágenes, truncamiento de descarga y falta de auditoría por elemento** (`StructuredContentParser.kt`, `UrlExtractor.kt`, `ExtractionDiagnostics.kt`): no existían banderas `linksTruncated`/`imagesTruncated`/`textTruncated`/`downloadTruncated`, `readLimitedBytes()` no distinguía lectura exacta vs. truncada, las imágenes sin `alt` no dejaban registro y no había auditoría estructurada ni distinción explícita de los 6 niveles de diagnóstico.

---

## 2. Archivos modificados y creados

### Modificados
- `app/build.gradle.kts` (`versionCode = 6`, `versionName = "0.2.1"`, `FULL_VERSION = "0.2.1.0.0.2026"`, `PUBLIC_VERSION = "0.2.1"`).
- `app/src/main/java/com/example/model/ExtractionDiagnostics.kt`
- `app/src/main/java/com/example/engine/ContentContainerSelector.kt`
- `app/src/main/java/com/example/engine/StructuredContentParser.kt`
- `app/src/main/java/com/example/engine/UrlExtractor.kt`
- `app/src/main/java/com/example/io/DocumentFormatter.kt`
- `app/src/main/java/com/example/ui/screens/ResearchDetailScreen.kt` (`DiagnosticsSummaryPanel`)
- `app/src/test/java/com/example/engine/UrlExtractionTestHelper.kt`
- `CHANGELOG.md`, `README.md`, `docs/DISTRIBUCION.md`

### Creados
- `app/src/test/java/com/example/ExtractionAudit021Test.kt`
- `app/src/test/resources/regressions/rwth_intro.html`
- `app/src/test/resources/regressions/nist_pqc.html`
- `app/src/test/resources/regressions/owasp_pqc.html`
- `docs/IMPLEMENTATION_REPORT_0.2.1.md`

---

## 3. Cambios realizados y justificación

- **`ExtractionDiagnostics.kt`:** incorporados `AuditDecision`, `LinkKind`, `ElementAuditEntry`, `TruncationInfo`, campos ampliados en `ExtractedLink` (`kind`, `sectionPath`, `citationTargetId`, `resolvedTargetText`) y `ExtractedImage` (`sectionPath`, `hasAltText`), más los 6 niveles explícitos (`pageAccessible`, `sourceIdentified`, `extractedChars`, conteos/entradas de auditoría con tope `MAX_AUDIT_ENTRIES = 120`, `integrityState`, `factualVerificationState = "NO_VERIFICADA"`), `rawBodyBytes` y banderas de truncamiento. Todos los campos nuevos tienen valores por defecto para preservar compatibilidad con Room v1/v2 y paquetes `.rhub` legados sin migración destructiva.
- **`ContentContainerSelector.kt`:** añadidas reglas `#body-section`, `#main-content` y `.usa-layout-docs__main`; añadida `isArticleHeader()` para proteger cabeceras internas con título propio del artículo frente a barras globales (`role="banner"`, `site-header`, `navbar`, `masthead`); añadido control `if (el.parent() == null) continue` y auditoría por elemento (máx. 40 en selector + `omittedAuditCount`).
- **`StructuredContentParser.kt`:**
  - `cleanHeadingText()` limpia `[edit]`, `¶` y `#` al final de encabezados.
  - `checkEmptyPreviousHeading()` se ejecuta antes de sustituir `lastHeadingText` y al finalizar el recorrido.
  - `collectLinks()` cubre `p`, `li`, `dd`, `dt`, `blockquote`, `div`/`li` bibliográficos, `td`, `th`, `figcaption`, tablas de sintaxis, `.t-example` y enlaces directos en `div`; clasifica enlaces con `LinkKind`, resuelve el texto destino de citas internas (`#ref-*`, `#cite*`, `#bib*`, `#fn*`, `#note*`), permite etiquetas de 1 carácter en citas internas y descarta anclas decorativas (`¶`, `#`, `.headerlink`).
  - `collectImage()` registra imágenes sin `alt` como `UNPROCESSABLE` (`images.missing_alt`) preservando sección/URL.
  - Registro explícito de truncamientos (`LINKS`, `IMAGES`, `TEXT`, `DOWNLOAD_BYTES`) y límite de auditoría (`omittedAuditEntriesCount`).
- **`UrlExtractor.kt`:** `readLimitedBytes()` sondea un byte adicional para detectar truncamiento real de descarga (`downloadTruncated`); las rutas de error (`BLOCKED_OR_PROTECTED`, `REQUIRES_AUTH`, `EMPTY_CONTENT`, `JS_REQUIRED`) y texto plano ahora informan `pageAccessible`, `integrityState` y `factualVerificationState = "NO_VERIFICADA"`.
- **`DocumentFormatter.kt`:** separa enlaces externos de referencias internas (con `resolvedTargetText`) en `buildSupplementaryMaterial()` y muestra los 6 niveles de diagnóstico, truncamientos y resumen de auditoría en Markdown.
- **`ResearchDetailScreen.kt`:** `DiagnosticsSummaryPanel` muestra los 6 niveles, tamaño HTML descargado, truncamientos y un bloque expandible **`Ver auditoría por elemento (N)`** con cada `ElementAuditEntry` y el aviso de `omittedAuditEntriesCount`.

---

## 4. Pruebas ejecutadas y resultados exactos

Comando principal: `./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain` (`BUILD SUCCESSFUL`).

| Suite XML | Pruebas | Fallos | Errores | Omitidas |
|---|---:|---:|---:|---:|
| `ApkUpdateDownloaderTest` | 9 | 0 | 0 | 0 |
| `ExampleRobolectricTest` | 1 | 0 | 0 | 0 |
| `ExampleUnitTest` | 1 | 0 | 0 | 0 |
| `ExtractionAudit021Test` | 9 | 0 | 0 | 0 |
| `ExtractionUpgradeTest` | 8 | 0 | 0 | 0 |
| `ResearchHubCoreTest` | 5 | 0 | 0 | 0 |
| `ResearchHubPersistenceTest` | 2 | 0 | 0 | 0 |
| `UpdaterWorkflowTest` | 3 | 0 | 0 | 0 |
| **Total** | **38** | **0** | **0** | **0** |

Verificación posterior de la ejecución filtrada de `ExtractionAudit021Test` (`--rerun-tasks`): `BUILD SUCCESSFUL`.

---

## 5. Resultado de compilación y artefacto APK

- **Archivo:** `dist/ResearchHub-v0.2.1-debug.apk`
- **Tamaño:** `22395902` bytes (`21.36 MiB`)
- **SHA-256:** `48d28371492296e6d12eeaca1b765f2b49e0a7d5e5f6904c3819565f2c6eeebf`
- **Metadatos `aapt2 dump badging`:** `name='com.aistudio.researchhub.bhxkrn' versionCode='6' versionName='0.2.1' minSdkVersion:'24' targetSdkVersion:'37'`
- **Certificado (`apksigner verify --print-certs`):** `V2 Signer: CN=Android Debug, O=Android, C=US`, SHA-256 `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7` (idéntico a `v0.1`–`v0.1.2`).
- **Advertencias no bloqueantes observadas:** `ContentContainerSelector.kt` (operador `?:` y llamada segura `?.` innecesarios en tipos no nulos de Jsoup 1.18.3), `HomeScreen.kt` (`Icons.Outlined.LibraryBooks` obsoleto), `ApkUpdateDownloaderTest.kt:126` (`!!` innecesario).

---

## 6. Regresiones comprobadas con páginas reales (instantáneas HTML capturadas)

1. **RWTH Aachen (`rwth_intro.html`):** `container=main`, `headings=2` (`<h1>1 Opening Remarks</h1>` preservado gracias a `noise.header_preserved_article_title`), `paragraphs=11`, `listItems=5` (entradas bibliográficas `#ref-*`), `links=8` (`5` referencias internas `#ref-*` con destino resuelto + `3` enlaces externos: `joyofcryptography.com`, `doi.org`, `nist.gov`), `discarded=1` (`<nav>`), `audit=19`, `omittedAudit=0`, `integrity=PARCIAL` (advertencia real: el apartado `1 Opening Remarks` no tiene párrafos antes de `1.1`).
2. **NIST CSRC (`nist_pqc.html`):** `container=#body-section` (antes caía en `body`), `headings=20`, `paragraphs=21`, `listItems=0`, `tables=0`, `links=25`, `omittedLinks=32` (`linksTruncated=true`), `images=3` (portadas FIPS 203/204/205 con `alt`, excluidos iconos USWDS globales), `discarded=1` (`.breadcrumb`), `unprocessed=0`, `audit=57`, `omittedAudit=0`, `integrity=PARCIAL`.
   - *Nota empírica verificada en el HTML fuente de NIST:* las líneas `518–592` (que incluyen `Federal Register Notices`, `<table class="table table-condensed">` y los dos `<ul>`) están envueltas en un comentario HTML (`<!-- ... -->`). Fuera de comentarios, `#body-section` contiene efectivamente `0` tablas y `0` listas.
3. **OWASP PQC (`owasp_pqc.html`):** `container=.md-content__inner`, `headings=14` (sin `¶` al final de ningún encabezado), `paragraphs=35`, `listItems=35`, `tables=5`, `links=25`, `omittedLinks=12` (`linksTruncated=true`), `images=0`, `discarded=0`, `unprocessed=0`, `audit=47`, `omittedAudit=0`, `integrity=PARCIAL`.

---

## 7. Casos que siguen pendientes y evidencia necesaria

- **`https://en.cppreference.com/w/cpp/language/while`:** devolvió `HTTP 403` desde este entorno de compilación. Solo está cubierto por el fixture sintético de `ExtractionUpgradeTest`. Para validarlo como regresión real se necesita una captura HTML guardada directamente desde el navegador del dispositivo.
- **Verificación en dispositivo Android físico:** no hay dispositivo físico ni emulador ADB en este entorno para confirmar visualmente la actualización sobre `v0.1.2` y la interacción del desplegable `Ver auditoría por elemento`.
- **Publicación en GitHub:** el entorno no tiene `.git`, CLI `gh` ni credenciales configuradas.

---

## 8. Riesgos o limitaciones restantes

- El límite actual de `MAX_LINKS = 25` y `MAX_IMAGES = 15` sigue truncando páginas ricas en enlaces (como NIST CSRC con 32 omitidos y OWASP PQC con 12 omitidos), pero ahora lo registra y advierte explícitamente.
- No se evalúa todavía relevancia semántica de enlaces/imágenes (`0.2.2`), ni se descargan imágenes localmente (`0.2.3.5`).
- `integrityState = PARCIAL` es conservador cuando existe cualquier sección vacía, elemento no procesable o truncamiento; esto es intencional para evitar falsos positivos de completitud.
- La app continúa declarando `REQUEST_INSTALL_PACKAGES` (heredado de `0.1.2`), por lo que no es elegible para Google Play Creator Program.

---

## 9. Confirmación explícita de alcance

Se confirma que en esta entrega **no se inició ninguna fase posterior**: no se implementó `0.2.2` (heurísticas de relevancia semántica), ni `0.2.3` (suite completa de integridad más allá de banderas estructurales), ni `0.2.3.1–0.2.3.6` (motor visual, resaltado de sintaxis, tablas interactivas, gráficos, descarga de imágenes/Coil o acciones por bloque).
