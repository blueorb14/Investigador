# Informe de implementación — Research Hub `0.2.1.1` (`0.2.1.1.0.2026`)

## 1. Identificación
- **Versión correctiva:** `0.2.1.1` (`0.2.1.1.0.2026`, `versionCode = 7`)
- **Rama / Commit:** entorno aislado sin repositorio `.git` (no se generó commit ni push).
- **Paquete (`applicationId`):** `com.aistudio.researchhub.bhxkrn` (sin cambios).
- **Archivos modificados:**
  - `app/build.gradle.kts` (actualización de versión a `0.2.1.1` / `versionCode = 7`).
  - `app/src/main/java/com/example/engine/StructuredContentParser.kt` (integración de `CodeLanguageDetector`, omisión de `.example-header` dentro de `.code-example`, preservación de bloques de código dentro de `<dd>` y `<li>`).
  - `app/src/main/java/com/example/ui/screens/ResearchDetailScreen.kt` (etiqueta neutral `CÓDIGO` para bloques sin lenguaje identificado).
  - `CHANGELOG.md`, `README.md`, `docs/DISTRIBUCION.md`.
- **Archivos creados:**
  - `app/src/main/java/com/example/engine/CodeLanguageDetector.kt`
  - `app/src/test/java/com/example/CodeBlockExtraction0211Test.kt`
  - `app/src/test/resources/regressions/mdn_img.html` (`237 776` bytes, HTTP 200 real)
  - `docs/IMPLEMENTATION_REPORT_0.2.1.1.md`

---

## 2. Diagnóstico técnico basado en evidencia (`mdn_img.html`, 237 776 bytes)

### Causas raíz confirmadas para `0.2.1.1` (Bloques de código)
1. **Falso positivo de subcadena `sh` dentro de `brush:`:** los 12 `<pre>` de MDN usan `class="brush: html ..."` o `class="brush: css ..."`. `detectCodeLanguage()` evaluaba `classHint.contains("sh") -> "bash"` antes que `"html"` y no tenía regla para `"css"`.
2. **Aplanamiento de `<pre>` dentro de `<dl><dd>`:** `PRE[2]` (`html`, `attributionsrc`), `PRE[3]` (`css`, `(width <= 500px) 1000px`) y `PRE[4]` (`html`, `loading="lazy"`) estaban dentro de `<dl><dd><div class="code-example">`, y la rama `"dd"` solo llamaba `formatInlineText(child)`. Eso explica exactamente por qué la prueba real reportó **9 bloques en lugar de 12** y fragmentos de código como texto normal.
3. **Subcadenas ambiguas:** `contains("py")`, `contains("js")`, `contains("ts")`, `contains("c ")` generaban falsos positivos ante clases CSS ordinarias.

### Diagnóstico confirmado para las siguientes etapas `0.2.1.2–0.2.1.4` (NO implementadas aún)
- **Imágenes (`0.2.1.3`):** el HTML estático completo de MDN `<img>` contiene **`0` etiquetas `<img>`, `0` `<picture>` y `0` `<source>`**; las demos visuales están en 4 `<iframe class="sample-code-frame" src="about:blank" data-live-path="...">` hidratados por JS. Los nombres de archivo vistos por el propietario provenían del código fuente de ejemplo (`<pre>`), no de imágenes HTML del DOM.
- **Secciones vacías (`0.2.1.2`):**
  - `Accessibility` y `Examples` son encabezados contenedor seguidos directamente por `<h3>` en el DOM real.
  - `Technical summary` contiene `<figure class="table-container"><table class="properties">` (4 347 bytes), actualmente **descartada** porque la rama `"figure"` de `StructuredContentParser` no recorre hijos `<table>`.
  - `Browser compatibility` usa `<mdn-compat-table-lazy>` con **Shadow DOM (`<template shadowrootmode="open">`)** y `<noscript>Enable JavaScript...</noscript>`.
- **Tablas (`0.2.1.4`):** `<main>` contiene **2 tablas reales**: `table.properties` (perdida dentro de `<figure>`) y `Specifications` (la única detectada).

---

## 3. Implementación aplicada (`0.2.1.1`)
- Creado `CodeLanguageDetector.kt` con prioridad estricta: atributos explícitos (`data-language`, `data-lang`, `data-code-lang`, `data-prism-lang`, `lang`), `brush: <lang>`, tokens con prefijo (`language-*`, `lang-*`, `source-*`, `highlight-source-*`, `brush-*`), `.example-header .language-name`, tokens exactos aislados (excluyendo `c` de 1 letra), heurística estricta e inequívoca y **fallback neutral `""` (`Código`)**.
- Ningún fragmento recibe `bash` por defecto.
- Actualizado `StructuredContentParser.kt` para registrar `lenguaje` y `origen` en cada `ElementAuditEntry` de código, omitir `.example-header` dentro de `.code-example` y recorrer bloques de código anidados dentro de `<dd>` y `<li>` sin duplicarlos ni aplanarlos.
- Actualizado `ResearchDetailScreen.kt` para mostrar `CÓDIGO` cuando el bloque es neutral.
- **Dependencias añadidas o eliminadas:** ninguna.
- **Compatibilidad Room / RHUB:** sin cambios de esquema ni migraciones.

---

## 4. Pruebas ejecutadas y resultados exactos
Comando: `./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain` (`BUILD SUCCESSFUL`).

| Suite XML | Pruebas | Fallos | Errores | Omitidas |
|---|---:|---:|---:|---:|
| `ApkUpdateDownloaderTest` | 9 | 0 | 0 | 0 |
| `CodeBlockExtraction0211Test` | 7 | 0 | 0 | 0 |
| `ExampleRobolectricTest` | 1 | 0 | 0 | 0 |
| `ExampleUnitTest` | 1 | 0 | 0 | 0 |
| `ExtractionAudit021Test` | 9 | 0 | 0 | 0 |
| `ExtractionUpgradeTest` | 8 | 0 | 0 | 0 |
| `ResearchHubCoreTest` | 5 | 0 | 0 | 0 |
| `ResearchHubPersistenceTest` | 2 | 0 | 0 | 0 |
| `UpdaterWorkflowTest` | 3 | 0 | 0 | 0 |
| **Total** | **45** | **0** | **0** | **0** |

Resultado en el snapshot real de MDN `<img>`:
- `codeBlocks=12` (antes `9`)
- `html=10`, `css=2`, **`bash=0`**
- `headings=24`, `paragraphs=86` (antes `49`), `tables=1`, `links=25`, `omittedLinks=106`, `images=0`, `unprocessed=4`, `integrity=PARCIAL`.

---

## 5. Artefacto APK
- **Ruta:** `dist/ResearchHub-v0.2.1.1-debug.apk`
- **Tamaño:** `22412286` bytes (`21.37 MiB`)
- **SHA-256:** `372e5eaedef3405c3ed9d7e11530bd91c1296548b5363a6edd6852b0e77ec4cc`
- **`applicationId` / `versionName` / `versionCode`:** `com.aistudio.researchhub.bhxkrn` / `0.2.1.1` / `7`
- **Firma (`apksigner`):** `CN=Android Debug, O=Android, C=US` (V2), SHA-256 `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`.

---

## 6. Estado final
- **Implementado:** sí (`0.2.1.1`).
- **Compilado:** sí (`BUILD SUCCESSFUL`).
- **Probado automáticamente:** sí (`45/45`).
- **Probado en dispositivo Android físico:** no (sin dispositivo ni emulador ADB en este entorno).
- **Validado por el propietario:** pendiente.
- **Pendiente dentro de `0.2.1.x`:** `0.2.1.2` (estructura: `<figure><table>`, `<details>`, Shadow DOM/JS), `0.2.1.3` (imágenes), `0.2.1.4` (tablas), `0.2.1.5` (consolidación y regresión).
- **Confirmación de alcance:** **NO se inició `0.2.2` ni se alteró el roadmap original.**
