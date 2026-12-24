# Historial de cambios (CHANGELOG)

Esquema de versionado: `principal.subversion.agregados.correcciones.pruebas.año`

## [0.1.1.1.0.2026] — Versión pública `0.1.1.1` (versionCode `3`)

### Mejorado
- **Pipeline CI/CD en GitHub Actions (`.github/workflows/build-release-apk.yml` + `.github/scripts/extract_release_meta.py`):**
  - Disparo automático con cada `push` a `main` (además de etiquetas `v*` y `workflow_dispatch`).
  - Ejecución obligatoria de pruebas (`:app:testDebugUnitTest`) antes de compilar y publicación bloqueada si fallan.
  - Eliminada la generación de `debug.keystore` aleatorio en CI: ahora restaura la firma permanente desde `ANDROID_DEBUG_KEYSTORE_BASE64` y valida su huella SHA-256 (`ANDROID_EXPECTED_CERT_SHA256`), abortando si falta para evitar APKs incompatibles.
  - Metadatos dinámicos leídos directamente desde `app/build.gradle.kts`, `git`, `aapt2`, `apksigner` y reportes XML de pruebas (sin versiones, fechas ni hashes fijos).
  - Tag único no sobrescribible `v<FULL_VERSION>-vc<versionCode>-<shortSha>` con verificación previa contra Releases y etiquetas existentes.
  - Adjuntos por release: APK, `.sha256` y `build-metadata.json`, más archivo de logs/artefactos por 30 días.
- **Actualizador interno (`GitHubUpdateClient` + `GitHubReleaseModels` + `SettingsScreen`):**
  - Consulta `releases?per_page=30` con autenticación Bearer para repositorio privado, filtra borradores y rechaza URLs ajenas a `https://github.com/blueorb14/Investigador/`.
  - `ReleaseMetadataParser` extrae `SHA-256`, `versionCode`, `applicationId` y huella del certificado desde las notas dinámicas de la release.
  - Detección determinista de nuevas compilaciones (incluyendo desempate por `versionCode` y `published_at` cuando comparten `FULL_VERSION`) y alertas de compatibilidad sin añadir `REQUEST_INSTALL_PACKAGES`.

### Añadido
- Pruebas automatizadas `UpdaterWorkflowTest.kt` y guía `docs/CI_CD_GITHUB_ACTIONS.md`.

### Limitaciones conocidas
- No se pudo ejecutar un `push` real ni un run de GitHub Actions desde este entorno aislado (sin `.git`, sin `gh` ni secretos configurados). Requiere que el propietario configure `ANDROID_DEBUG_KEYSTORE_BASE64` y suba el código a `main`.

## [0.1.1.0.0.2026] — Versión pública `0.1.1` (versionCode `2`)

### Mejorado
- **Selección de contenedor y limpieza HTML (`ContentContainerSelector`):** reglas separadas para sitios MediaWiki/Wikipedia/`cppreference` (`#mw-content-text .mw-parser-output`, `#mw-content-text`, `#bodyContent`), documentación técnica (`.markdown-body`, `.theme-doc-markdown`, `.md-content__inner`, `.rst-content`) y contenedores semánticos (`article`, `main`, `[role=main]`). Eliminación de barras de navegación, cuenta y edición MediaWiki (`#mw-head`, `#mw-panel`, `#p-personal`, `#p-views`, `#catlinks`, `.printfooter`, `.mw-editsection`, `.t-navbar`, `#toc`, `.t-example-live-link`) preservando declaraciones y ejemplos técnicos.
- **Extracción estructural (`StructuredContentParser`):** recorrido DOM en orden original conservando encabezados (`h1`–`h6` sin `[edit]`), párrafos con código/negrita inline, listas anidadas y numeradas, listas de definiciones (`dl`/`dt`/`dd`), citas (`blockquote`), bloques de código con indentación y saltos de línea intactos (incluyendo bloques GeSHi `.de1`/`.de2` y `.t-example`), tablas de sintaxis MediaWiki/`cppreference` (`table.t-sdsc-begin`/`table.t-dcl-begin`) y tablas HTML estándar convertidas a Markdown.
- **Diagnóstico real sin puntuaciones artificiales (`ExtractionDiagnostics`):** conteo verificable de encabezados, párrafos, listas, bloques de código, tablas, citas, enlaces relevantes, imágenes con descripción, elementos descartados por categoría y elementos no procesables (`iframe`, `canvas`, `video`, `audio`, etc.), más advertencias por encabezados vacíos, truncamiento o dependencia parcial de JavaScript.
- **Persistencia no destructiva (`Room` v1 → v2):** migración explícita `MIGRATION_1_2` que añade la columna opcional `extraction_diagnostics_json` en `sources` sin perder investigaciones previas.
- **Documento y formato `.rhub`:** apartado 4 (`Material complementario`) alimentado con enlaces relevantes, descripciones de imágenes y notas de elementos no procesables; apartado 5 renombrado a `Síntesis final provisional` manteniendo compatibilidad al importar Markdown/RHUB heredados de v0.1.
- **Separación funcional `Inicio` / `Nueva investigación`:** `Inicio` actúa como panel principal con tarjeta dedicada `Última investigación` y actividad reciente sin duplicación; `Nueva investigación` queda exclusivamente como espacio de creación desde cero con botón `Limpiar`.

### Añadido
- Pruebas automatizadas para las 7 categorías de extracción y migración real `MIGRATION_1_2` (`ExtractionUpgradeTest.kt` y `ResearchHubPersistenceTest.kt`).

### Limitaciones conocidas
- No incluye análisis de PDF, OCR de imágenes, interpretación visual de diagramas/fórmulas ni exportación a PDF (reservados para futuras actualizaciones).
- La descarga directa en vivo de `en.cppreference.com` desde el entorno aislado de compilación devolvió `HTTP 403` (protección del sitio); la verificación de MediaWiki/`cppreference` se ejecutó con fixture HTML fiel a su estructura real.

## [0.1.0.0.0.2026] — Versión pública `0.1` (versionCode `1`)

### Añadido
- Base funcional completa de **Research Hub** en Kotlin + Jetpack Compose + Material 3.
- Persistencia local con **Room** (`researches` y `sources`) sin migración destructiva.
- Navegación en 5 secciones (`Inicio`, `Nueva`, `Historial`, `Biblioteca`, `Ajustes`) y pantalla de detalle en 5 apartados obligatorios.
- Validador y extractor real de URLs HTTP/HTTPS (`OkHttp` + `Jsoup`) con detección honesta de errores (red, tiempo de espera, HTTP 401/403/404/429/5xx, contenido vacío, protecciones, autenticación y SPA que requieren JavaScript) y cancelación.
- Formato contenedor propio `.rhub` (ZIP) con `manifest.json`, `investigation.md`, `sources.json` y `metadata/info.json`, más validación contra Zip Slip y límites de descompresión.
- Exportación `.md` y `.rhub`, copia al portapapeles, Android Sharesheet con `FileProvider` e importación `.rhub`, `.md`, `.json` y `.txt` mediante Storage Access Framework (sin permisos de almacenamiento).
- Comprobador de actualizaciones para el repositorio privado `blueorb14/Investigador` con token cifrado mediante **Android Keystore (AES-256-GCM)** y comparador de versión de 6 segmentos.
- Icono adaptativo personalizado y recursos tipográficos locales (`Source Serif 4`, `Plus Jakarta Sans`, `JetBrains Mono`).
- Pruebas unitarias y de integración Robolectric (`ResearchHubCoreTest.kt` y `ResearchHubPersistenceTest.kt`).

### Decisiones técnicas y cumplimiento
- Se omitió `REQUEST_INSTALL_PACKAGES` y la instalación automática de APKs dentro de la app para cumplir con las políticas del Google Play Creator Program; el actualizador abre la página oficial de la release con `Intent.ACTION_VIEW`.
- Se deshabilitaron dependencias pesadas no utilizadas de la plantilla (Firebase, Retrofit, logging-interceptor) para reducir tamaño de APK y consumo de recursos en Moto G52.
- Se excluyó el archivo de preferencias del token cifrado (`research_hub_secure_token.xml`) en `backup_rules.xml` y `data_extraction_rules.xml`.
