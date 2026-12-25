# Historial de cambios (CHANGELOG)

Esquema de versionado: `principal.subversion.agregados.correcciones.pruebas.año`

## [0.3.0.0.1.0.2026] — Versión pública `0.3.0.0.1` (versionCode `13`)

### Limpieza histórica y mantenimiento (Auditoría `0.3.0.0.1`)
- **Residuos eliminados de forma segura:** caché Python `.github/scripts/__pycache__/extract_release_meta.cpython-311.pyc` (reglas añadidas en `.gitignore`), colores plantilla sin uso (`app/src/main/res/values/colors.xml`), test plantilla vacío (`ExampleUnitTest.kt`), modelo muerto `GitHubRepoResponse` y métodos sin uso de escritura/cifrado en `SecureTokenStore.kt`.
- **Compatibilidad preservada:** se mantienen intactos todos los APK históricos (`v0.1`, `v0.2.1.4.1`, `v0.3`), sus SHA-256, `MIGRATION_1_2` de Room, formato `.rhub`, firma Debug V2 y limpieza silenciosa de tokens heredados (`SecureTokenStore.hasToken()`/`clearToken()`).
- **Pruebas:** **80/80 pruebas JVM/Robolectric aprobadas** (0 fallos, 0 errores). Auditoría completa en [docs/HISTORICAL_CLEANUP_AUDIT_0.3.0.0.1.md](docs/HISTORICAL_CLEANUP_AUDIT_0.3.0.0.1.md).

## [0.3.0.0.0.2026] — Versión pública `0.3` (versionCode `12`)

### Seguridad (Roadmap `0.3` — Endurecimiento integral)
- **Protección SSRF y redirecciones (`NetworkSecurityGuard`, `UrlValidator`, `UrlExtractor`, `ImageAssetManager`):** bloqueo de loopback, redes privadas RFC 1918, CGNAT, link-local/metadatos cloud (`169.254.169.254`), IPv6 ULA, multicast, IPv4 mapeadas en IPv6 (`::ffff:*`), hostnames numéricos/hex y credenciales embebidas, con `SafeDns` y `SafeRedirectInterceptor`.
- **Transporte Android (`network_security_config.xml`):** HTTPS obligatorio a nivel de sistema operativo para `github.com`, `api.github.com` y `githubusercontent.com`.
- **Importación y archivos locales (`TextImportManager`, `RhubFormatManager`, `ImageAssetManager`):** lectura incremental acotada (`≤ 5 MB`) contra agotamiento de memoria, anulación obligatoria de `localPath` externos en archivos `.rhub` y confinamiento canónico de imágenes locales.
- **Intents externos (`ShareHelper`):** `openExternalUrl()` restringido exclusivamente a esquemas `http` y `https`.
- **CI/CD (`build-release-apk.yml`):** permisos mínimos por defecto (`contents: read`, escritura acotada al job), variable `GH_REPO` en lugar de interpolación en `run:` y respeto de `skip_existing_check`.
- **Pruebas (`Security03Test`):** **80/80 pruebas JVM/Robolectric aprobadas** (0 fallos, 0 errores). Informe completo en [docs/SECURITY_AUDIT_0.3.md](docs/SECURITY_AUDIT_0.3.md).

## [0.2.1.4.1.0.2026] — Versión pública `0.2.1.4.1` (versionCode `11`)

### Mejorado (Rama correctiva `0.2.1.x` — Actualizador automático integrado y preparación pública)
- **Actualizador público sin configuración manual (`GitHubUpdateClient`, `ApkUpdateDownloader`, `UpdatePreferences`):** eliminación de tokens/PATs en la interfaz de usuario; comprobación automática HTTPS cada 24 h contra GitHub Releases con aviso descartable en `Inicio`, limpieza silenciosa de tokens heredados, validación de tamaño exacto e integridad SHA-256 obligatoria y filtrado de `draft`/`prerelease`/tags inválidos por defecto.
- **Interfaz simplificada (`HomeScreen`, `SettingsScreen`):** mensajes en español claros para usuarios finales (sin códigos HTTP, JSON, excepciones, rutas locales ni nombres de clase) y sección `Acerca de Research Hub`.
- **Comparador de versiones (`VersionComparator`):** soporte consistente para versiones de 6 segmentos (`0.2.1.4.0.2026`) y 7 segmentos (`0.2.1.4.1.0.2026`).
- **Documentación (`README.md`):** aviso prominente de estado **BETA** con guía para reportar errores en GitHub Issues.
- **Pruebas (`Updater02141Test`, `UpdaterWorkflowTest`, `ApkUpdateDownloaderTest`):** **71/71 pruebas JVM/Robolectric aprobadas** (0 fallos, 0 errores).

## [0.2.1.4.0.2026] — Versión pública `0.2.1.4` (versionCode `10`)

### Mejorado (Rama correctiva `0.2.1.x` — Código, lenguajes y consolidación)
- **Clasificador refinado (`CodeLanguageDetector`):** añadidos alias `c89/c99/c11/c17/c23`, `cpp11..23`, `c++11..23`, `pwsh`, `groovy`, `gradle`, `dart`, `swift`, `perl`, `r`, `objc`, `objective-c`, `cmake`, `makefile`, `dockerfile`; distinción explícita entre **C** (`#include <stdio.h>`) y **C++** (`std::`, `<iostream>`, `constexpr`, `namespace`, `template<`, `nullptr`); heurística estricta de PowerShell (`Get-ChildItem`, `$env:`, etc.); y contexto explícito de página (`page:context` vía `inferPageLanguageHint`) únicamente para rutas inequívocas (`cppreference.com/w/cpp/` → `cpp`, `cppreference.com/w/c/` → `c`).
- **Ejemplos multi-bloque y tablas de sintaxis MediaWiki (`StructuredContentParser`):** `div.t-example` conserva todos los bloques de código distintos en orden en lugar de solo `selectFirst(...)`; `table.t-sdsc-begin`/`t-dcl-begin` usa `pageLanguageHint` para evitar mostrar `CÓDIGO` en declaraciones C++ de `cppreference`.
- **Matriz consolidada de pruebas (`CodeAndRegression0214Test`):** **56/56 pruebas JVM aprobadas** (0 fallos, 0 errores) sobre los 4 snapshots reales en disco (`mdn_img.html`, `owasp_pqc.html`, `nist_pqc.html`, `rwth_intro.html`) y fixture realista `cppreference` (la URL real sigue devolviendo `HTTP 403` desde este contenedor).

## [0.2.1.3.0.2026] — Versión pública `0.2.1.3` (versionCode `9`)

### Corregido (Rama correctiva `0.2.1.x` — Tablas de extremo a extremo)
- **Modelo estructurado sin pérdida (`ExtractionDiagnostics`):** añadidos `TableSection`, `TableCellAlign`, `TableCellData`, `TableRowData`, `StructuredTable` y campo por defecto `extractedTables` (sin migración de Room).
- **Parser completo (`StructuredContentParser`):** extracción de tablas y `<pre>` dentro de `<figure>` (recupera `Technical summary` en MDN `<img>`), eliminación del recorte silencioso de 8 columnas, preservación de `<thead>`, `<tbody>`, `<tfoot>`, `<caption>`, `rowspan`, `colspan`, alineación, tablas sin cabecera y tablas anidadas sin contaminación de filas, con límite explícito de seguridad `MAX_TABLE_ROWS = 200`.
- **Visualizador real (`StructuredTableView`):** sustitución del texto plano `|` en `ResearchDetailScreen` por una rejilla Compose con cabeceras/pies diferenciados, bordes, texto envuelto, alineación, desplazamiento horizontal, celdas combinadas, paginación (>30 filas) y respaldo `parseMarkdownTable()` para registros antiguos.
- **Pruebas (`TableExtraction0213Test`):** **5/5 tablas OWASP PQC**, **2/2 tablas MDN**, tabla compleja con 12 columnas sin recorte; **53/53 pruebas JVM aprobadas**.

## [0.2.1.2.0.2026] — Versión pública `0.2.1.2` (versionCode `8`)

### Corregido (Rama correctiva `0.2.1.x` — Imágenes de extremo a extremo)
- **Extracción completa (`StructuredContentParser`):** soporte de `<img>`, `<picture>`, `<source>`, `srcset`, `data-src`, `data-srcset`, `data-lazy-src`, `data-original`, `sizes`, `loading`, dimensiones en atributos y `style="width/height:..px"`, imágenes dentro de `<table>`, conservación sin pérdida de `alt=""` (`SIN_ALT`), detección de SVG (`UNSUPPORTED_FORMAT`), resolución contra `finalUrl` y marcadores inline `![alt](rhub-img:<id>)`.
- **Descarga y caché local validada (`ImageAssetManager`):** HTTP/HTTPS exclusivo, validación de `Content-Type` y magic bytes (PNG/JPEG/GIF/WebP/BMP), rechazo de SVG y HTML disfrazado, límites de 3 MB/imagen y 12 MB/investigación, deduplicación, escritura atómica `.tmp` y limpieza automática (`ResearchViewModel` / `ResearchWorker`).
- **Empaquetado `.rhub` y Markdown (`RhubFormatManager`, `DocumentFormatter`):** empaquetado/restauración segura bajo `images/` (Zip Slip + magic bytes) sin filtrar rutas locales del dispositivo; resolución de `rhub-img:<id>` a URL HTTP/HTTPS real en exportación `.md`.
- **Visualización real (`ResearchDetailScreen`):** `ImageDocumentBlock` con decodificación muestreada en `Dispatchers.IO` (≤1024 px), tarjetas honestas de estado/error/SVG y galería adicional para imágenes no inline.
- **Pruebas (`ImageExtraction0212Test`):** servidor HTTP local real, **3/3 PNG FIPS en `nist_pqc.html`**, roundtrip `.rhub` con imagen; **49/49 pruebas JVM aprobadas**.

## [0.2.1.1.0.2026] — Versión pública `0.2.1.1` (versionCode `7`)

### Corregido (Rama correctiva `0.2.1.x` — Bloques de código)
- **Clasificador basado en evidencia (`CodeLanguageDetector`):**
  - Eliminada la coincidencia de subcadena `"sh"` (causante de que `class="brush: html"` y `class="brush: css"` en MDN se etiquetaran como `bash`).
  - Eliminada cualquier asignación por defecto a `bash`; fragmentos ambiguos o sin evidencia usan categoría neutral `""` (etiqueta visible `CÓDIGO` en la interfaz y bloque cercado sin lenguaje inventado en Markdown).
  - Prioridad de detección verificable: atributos explícitos (`data-language`, `data-lang`, `data-code-lang`, `data-prism-lang`, `lang`), sintaxis `brush: <lang>`, tokens con prefijo (`language-*`, `lang-*`, `source-*`, `highlight-source-*`, `brush-*`), etiqueta del contenedor (`.example-header .language-name`), tokens de clase exactos (excluyendo `c` aislado) y heurísticas estrictas solo cuando la evidencia es inequívoca.
  - Cada bloque auditado registra ahora lenguaje y origen exacto (`origen: class:brush`, `attr:*`, `wrapper:.language-name`, `heuristic`, `neutral`).
- **Recuperación de bloques `<pre>` dentro de `<dd>` y `<li>` (`StructuredContentParser`):**
  - En `<dl><dd>` con bloques de código o definiciones anidadas, los hijos se recorren en orden de lectura evitando aplanar `<pre>`/`<code>` a texto plano.
  - En `<li>` con bloques de código, se excluye el código del texto plano y se emite como bloque cercado sin duplicaciones.
  - Omitido `.example-header` dentro de `.code-example` para evitar filtrar etiquetas sueltas (`html`/`css`) como párrafos.
- **Visualización neutral (`ResearchDetailScreen`):** `ContentBlock.Code` muestra `CÓDIGO` cuando el bloque no tiene lenguaje identificado.

### Pruebas
- Añadida `CodeBlockExtraction0211Test` (7 pruebas) con snapshot real de MDN `<img>` (`app/src/test/resources/regressions/mdn_img.html`, `237 776` bytes): recupera **12/12 bloques** (antes 9), **`html=10`, `css=2`, `bash=0`**.
- Total JVM: **45/45 aprobadas** (0 fallos, 0 errores, 0 omitidas).

### Pendiente dentro de `0.2.1.x` (NO iniciado `0.2.2`)
- `0.2.1.2`: secciones estructurales (`<figure class="table-container">` que oculta `<table class="properties">` en `Technical summary`, `<details>/<summary>` y diagnóstico explícito de Shadow DOM/JS en `Browser compatibility`).
- `0.2.1.3`: extracción y estado explícito de imágenes (`srcset`, `sizes`, `<picture>`, `<source>`, `loading`, dimensiones y representación real cuando aplique).
- `0.2.1.4`: tablas (`rowspan`, `colspan`, `thead`/`tbody`/`tfoot`, tablas anidadas y tablas dentro de `<figure>`).
- `0.2.1.5`: consolidación y regresión completa de la rama `0.2.1.x`.

## [0.2.1.0.0.2026] — Versión pública `0.2.1` (versionCode `6`)

### Mejorado (Auditoría y reparación estructural del extractor)
- **Preservación de `<header>` con título propio del artículo (`ContentContainerSelector`):** `isArticleHeader()` distingue encabezados internos de artículo (`main`, `article`, `.md-content__inner`, `#title-block-header`, `.quarto-title`, etc. con `h1`/`h2.title`/`.quarto-title`) frente a banners/cabeceras globales de sitio (`role="banner"`, `site-header`, `navbar`, `masthead`), recuperando el `<h1>` de páginas académicas Quarto/Pandoc como RWTH Aachen.
- **Nuevos contenedores institucionales (`ContentContainerSelector`):** añadidas reglas para `#body-section`, `#main-content` y `.usa-layout-docs__main` antes del respaldo `body`, evitando arrastre de cabeceras/menús/pies globales en portales como NIST CSRC.
- **Eliminación de doble conteo al limpiar DOM (`ContentContainerSelector`):** comprobación `el.parent() == null` antes de eliminar y contabilizar nodos anidados.
- **Diagnóstico de secciones vacías y limpieza de encabezados (`StructuredContentParser`):** evaluación de `checkEmptyPreviousHeading()` antes de sustituir `lastHeadingText` (detecta secciones vacías intermedias además de la final) y eliminación de marcadores decorativos `[edit]`, `¶` y `#` al final de encabezados.
- **Ampliación de recolección de enlaces y citas internas (`StructuredContentParser`):** soporte para `p`, `li`, `dd`, `dt`, `blockquote`, entradas bibliográficas `div`/`li` (`#ref-*`, `#bib-*`, `.csl-entry`), `td`, `th`, `figcaption`, tablas de sintaxis, `.t-example` y enlaces directos en `div`; diferenciación explícita de `LinkKind` (`EXTERNAL`, `INTERNAL_REFERENCE`, `INTERNAL_SECTION`, `NAVIGATION`), resolución del texto destino de citas `#ref-*` / `#cite*` / `#bib*` / `#fn*` / `#note*`, filtro de anclas decorativas (`¶`, `#`, `.headerlink`) y etiquetas de 1 carácter permitidas en citas internas.
- **Auditoría de imágenes y truncamientos explícitos (`StructuredContentParser`, `UrlExtractor`):** imágenes sin `alt` registradas como `UNPROCESSABLE` (`images.missing_alt`, conservando URL/sección); detección real de truncamiento de descarga (`readLimitedBytes()` sondea un byte adicional), más registros `TruncationInfo` y banderas para `LINKS`, `IMAGES`, `TEXT`, `DOWNLOAD_BYTES` y tope de auditoría (`MAX_AUDIT_ENTRIES = 120` + `omittedAuditEntriesCount`).
- **Diagnóstico de 6 niveles y compatibilidad legada (`ExtractionDiagnostics`, `DocumentFormatter`, `ResearchDetailScreen`):** distinción explícita entre (1) página accesible, (2) fuente identificada, (3) contenido extraído, (4) elementos conservados/descartados/no procesables, (5) integridad (`FALLIDA`, `PARCIAL`, `INDETERMINADA`, `COMPLETA_ESTRUCTURALMENTE`) y (6) verificación factual (`NO_VERIFICADA`). Panel expandible **`Ver auditoría por elemento (N)`** en `DiagnosticsSummaryPanel` y separación de enlaces externos vs. citas internas resueltas en Markdown. Sin migración de Room (todos los campos nuevos tienen valores por defecto en Moshi).

### Pruebas y regresiones con instantáneas reales
- Añadida suite `ExtractionAudit021Test` (9 pruebas) con **3 instantáneas HTML reales** en `app/src/test/resources/regressions/` (`rwth_intro.html`, `nist_pqc.html`, `owasp_pqc.html`). Total de pruebas JVM: **38/38 aprobadas** (0 fallos, 0 errores, 0 omitidas).

### Limitaciones y alcance respetado
- `https://en.cppreference.com/w/cpp/language/while` continúa devolviendo `HTTP 403` desde este entorno; permanece pendiente de captura HTML real desde el dispositivo.
- En el snapshot real de NIST CSRC, la sección `Federal Register Notices` (`<table class="table table-condensed">` y sus dos `<ul>`) está comentada en el HTML fuente (`<!-- ... -->`, líneas 518–592), por lo que fuera de comentarios no existen tablas ni listas en `#body-section`.
- No se inició ninguna fase posterior (`0.2.2`, `0.2.3`, `0.2.3.1–0.2.3.6`), ni se añadieron dependencias nuevas, ni se modificó `applicationId`/`signingConfigs`.

## [0.1.2.0.0.2026] — Versión pública `0.1.2` (versionCode `5`)

### Añadido
- **Descarga autenticada directa desde GitHub Releases (`ApkUpdateDownloader`):**
  - Descarga desde el endpoint de asset de la API de GitHub (`Accept: application/octet-stream`, `Authorization: Bearer`) compatible con repositorios privados.
  - Progreso en tiempo real (bytes descargados / total y porcentaje), pausa/cancelación real y **reanudación automática por `Range: bytes=<offset>-`** (`206 Partial Content`, con reinicio seguro cuando el servidor responde `200 OK` o `416`).
  - Descarga y validación del archivo complementario `.sha256` (respaldo al hash publicado en notas de la release). Rechaza y elimina automáticamente el archivo temporal si el hash no coincide o no existe referencia verificable.
  - Limpieza automática de archivos temporales obsoletos en `cache/updates/`.
- **Diagnóstico previo e instalador nativo (`ApkInstallerHelper`):**
  - Inspección real del archivo APK antes de instalar mediante `PackageManager.getPackageArchiveInfo()` comprobando `applicationId`, `versionCode` y certificado SHA-256 contra la instalación actual (diagnostica `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, paquete distinto, `versionCode` no superior y archivos corruptos).
  - Verificación de `canRequestPackageInstalls()` en Android 8+ con acceso directo a `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES`.
  - Lanzamiento del instalador nativo de Android mediante `FileProvider` (`content://` + `FLAG_GRANT_READ_URI_PERMISSION` + `Intent.ACTION_VIEW` `application/vnd.android.package-archive`), siempre requiriendo confirmación manual del usuario.
- **Interfaz de actualización en `SettingsScreen`:** barra de progreso, pausa/reanudación/descarte, estado de verificación SHA-256, aviso de compatibilidad, botón de autorización de apps desconocidas, botón **`Instalar actualización`** y acceso alternativo a GitHub en navegador.
- **Pruebas unitarias (`ApkUpdateDownloaderTest`):** 9 pruebas nuevas cubriendo descarga autenticada con `.sha256`, rechazo por hash erróneo, rechazo sin hash verificable, reanudación `206`, respaldo `200 OK`, error de red con `.part` preservado, allow-list de dominios HTTPS, diagnóstico de conflictos y detección de asset `.sha256`.

### Decisiones y limitaciones honestas
- **Cambio de elegibilidad Google Play Creator Program:** esta versión declara `android.permission.REQUEST_INSTALL_PACKAGES` e implementa descarga/instalación directa de APK para distribución privada en GitHub Releases (solicitado explícitamente tras el aviso de `0.1.1.2`). Por ello **no es elegible para Google Play Creator Program**.
- **Firma Debug compatible:** firmada con el mismo `debug.keystore` original (`19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`), conservando `applicationId` y subiendo `versionCode` a `5`.
- **Pendiente de verificación física:** no hay dispositivo Android físico, emulador ni conexión autenticada a GitHub Releases desde este entorno.

## [0.1.1.2.0.2026] — Versión pública `0.1.1.2` (versionCode `4`)

### Mejorado
- **Verificación real de certificado en el dispositivo (`SigningInfoHelper`):** lectura sin permisos adicionales de la huella SHA-256 del certificado de la APK instalada (`GET_SIGNING_CERTIFICATES` en API 28+, `GET_SIGNATURES` en API 24–27) y comparación automática contra el campo `Certificado SHA-256` publicado en la Release.
- **Actualizador interno (`GitHubUpdateClient`, `GitHubReleaseModels`, `VersionComparator`, `SettingsScreen`):**
  - Nuevo helper `VersionComparator.displayVersionLabel()` para mostrar etiquetas legibles (`0.1` → `0.1.1.2`) tanto en tags `v0.1.1.2` como en tags CI `v0.1.1.2.0.2026-vc4-<sha>`.
  - Muestra claramente **Versión instalada**, **Nueva versión**, **Tamaño de la actualización**, **versionCode publicado**, **Firma compatible / incompatible**, **SHA-256**, **Novedades principales** y botón **`Actualizar`**.
  - `GitHubReleaseAsset` incorpora `id` opcional (`apkAssetId`) para identificar el asset en repositorios privados.
- **Script CI/CD (`.github/scripts/extract_release_meta.py`):** en `push` de etiqueta (`GITHUB_REF_TYPE == "tag"`), usa la etiqueta exacta (p. ej. `v0.1.1.2`); en `push` a `main`, mantiene el tag único no sobrescribible `v<FULL_VERSION>-vc<versionCode>-<shortSha>`.

### Decisiones y limitaciones honestas
- **Cumplimiento Google Play Creator Program:** no se declara `REQUEST_INSTALL_PACKAGES` ni se invoca `PackageInstaller`/`Intent.ACTION_INSTALL_PACKAGE`. Al pulsar **`Actualizar`**, se abre la Release oficial en GitHub con `Intent.ACTION_VIEW` para descarga y confirmación manual del usuario.
- **Tipo de firma:** compilación **Debug** firmada con el mismo certificado `debug.keystore` que `v0.1` (`19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`), porque no existe un keystore Release (`.jks`) y cambiar de firma impediría actualizar la instalación `v0.1` sin desinstalar.
- **Publicación en GitHub:** no realizada desde este entorno aislado (sin `.git`, CLI `gh` ni credenciales).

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
- Se deshabilitaron dependencias pesadas no utilizadas de la plantilla (Firebase, Retrofit, logging-interceptor) para reducir tamaño de APK y consumo de recursos en dispositivos Android.
- Se excluyó el archivo de preferencias del token cifrado (`research_hub_secure_token.xml`) en `backup_rules.xml` y `data_extraction_rules.xml`.
