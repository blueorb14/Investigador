# Informe de implementación — Research Hub `0.1.1.0.0.2026`

- **Versión interna completa:** `0.1.1.0.0.2026`
- **Versión pública:** `0.1.1`
- **versionCode:** `2` (actualización incremental sobre `1`)
- **Paquete (`applicationId`):** `com.aistudio.researchhub.bhxkrn` (`namespace = "com.example"` sin cambios)
- **Repositorio objetivo:** `blueorb14/Investigador` (privado)
- **Informe previo preservado:** `docs/IMPLEMENTATION_REPORT_0.1.md` (sin modificaciones)

---

## 1. Diagnóstico inicial (causas detectadas en v0.1)

En la primera investigación real sobre `https://en.cppreference.com/w/cpp/language/while?utm_source=chatgpt.com` (HTTP 200 en dispositivo):

1. **Pérdida del apartado `Syntax` y tablas:** `UrlExtractor` usaba un selector plano (`h1, h2, h3, h4, p, li, blockquote, pre`) que ignoraba `table`, `dl`/`dt`/`dd`, `figure`/`figcaption`, `img[alt]` y `a[href]`. Las declaraciones de `cppreference` viven dentro de `table.t-sdsc-begin`.
2. **Pérdida de indentación y saltos de línea en código:** `block.text()` colapsaba los bloques `<pre>` y `.mw-geshi` a una sola línea sin cercas Markdown ```` ```lang ````, y el filtro `text.length < 3` descartaba tokens breves (`}`, `;`).
3. **Filtración de navegación MediaWiki (`Log in`, `Discussion`, `View history`):** el selector de contenedor solo buscaba `article`, `main` y `[role=main]`, cayendo a `doc.body()` en páginas MediaWiki (`#mw-content-text .mw-parser-output`).
4. **Ausencia de diagnóstico real:** no existía ningún modelo de métricas verificables ni advertencias de encabezados vacíos o contenido no procesable; un `HTTP 200` parecía idéntico a una extracción completa.
5. **Material complementario vacío:** no se recopilaban enlaces relevantes, imágenes con descripción ni notas de elementos embebidos (`iframe`, `canvas`, etc.).

## 2. Componentes creados y modificados

- **Nuevos:**
  - `app/src/main/java/com/example/model/ExtractionDiagnostics.kt`
  - `app/src/main/java/com/example/engine/ContentContainerSelector.kt`
  - `app/src/main/java/com/example/engine/StructuredContentParser.kt`
  - `app/src/test/java/com/example/ExtractionUpgradeTest.kt`
- **Modificados:**
  - `app/src/main/java/com/example/engine/UrlExtractor.kt`
  - `app/src/main/java/com/example/model/ResearchModels.kt`
  - `app/src/main/java/com/example/data/SourceEntity.kt`
  - `app/src/main/java/com/example/data/ResearchWithSources.kt`
  - `app/src/main/java/com/example/data/ResearchDatabase.kt` (`version = 2` + `MIGRATION_1_2`)
  - `app/src/main/java/com/example/io/DocumentFormatter.kt`
  - `app/src/main/java/com/example/io/RhubModels.kt`
  - `app/src/main/java/com/example/io/RhubFormatManager.kt`
  - `app/src/main/java/com/example/io/TextImportManager.kt`
  - `app/src/main/java/com/example/engine/ResearchWorker.kt`
  - `app/src/main/java/com/example/ui/ResearchViewModel.kt`
  - `app/src/main/java/com/example/ui/screens/HomeScreen.kt`
  - `app/src/main/java/com/example/ui/screens/NewResearchScreen.kt`
  - `app/src/main/java/com/example/ui/screens/ResearchDetailScreen.kt`
  - `app/src/test/java/com/example/ResearchHubCoreTest.kt`
  - `app/src/test/java/com/example/ResearchHubPersistenceTest.kt`
  - `app/build.gradle.kts`, `CHANGELOG.md`, `README.md`, `docs/DISTRIBUCION.md`

## 3. Bug real detectado y corregido durante las pruebas

Durante la primera ejecución de `ExtractionUpgradeTest`, la categoría 1 (documentación técnica con `<pre><code class="language-kotlin">`) falló porque en Jsoup `el.selectFirst("code, pre")` incluye al propio elemento raíz `<pre>` (con `className` vacío), perdiendo la pista `language-kotlin` del `<code>` interno. Se corrigió en `StructuredContentParser.detectCodeLanguage()` iterando `el.select("code, pre")` para concatenar las clases de todos los nodos internos.

## 4. Separación funcional (`Inicio` vs `Nueva investigación`)

- **`Inicio` (`HomeScreen.kt`):** consolidado como panel principal con banner, métricas de estado, tarjeta dedicada **`Última investigación`** (`home_latest_research_card`, `home_continue_latest_button`), lista separada **`Actividad reciente`** (excluyendo el elemento ya mostrado arriba para evitar duplicación) y acceso a nueva investigación.
- **`Nueva investigación` (`NewResearchScreen.kt`):** espacio exclusivo de creación desde cero (no muestra investigaciones previas), con botón **`Limpiar`** (`new_clear_form_button`) cuando hay contenido escrito y nota de alcance actualizada a `v0.1.1`.
- **Identidad visual preservada al 100%:** `Color.kt`, `Type.kt`, `Theme.kt`, `AppDestination.kt`, `ResearchComponents.kt`, `HistoryScreen.kt`, `LibraryScreen.kt`, `SettingsScreen.kt`, `MainActivity.kt`, fuentes (`Source Serif 4`, `Plus Jakarta Sans`, `JetBrains Mono`) e icono adaptativo no fueron modificados.

## 5. Resultados de pruebas verificados (`:app:testDebugUnitTest`)

Total: **17 / 17 pruebas superadas (0 fallos, 0 errores, 0 omitidas)**.

| Suite / Categoría | Resultado |
| --- | --- |
| `ExtractionUpgradeTest` (8 tests: 7 categorías + RHUB roundtrip y legado v1.0) | **8/8 OK** |
| `ResearchHubCoreTest` (validador URL, HTML base, `.rhub` + Zip Slip, importadores, comparador versión) | **5/5 OK** |
| `ResearchHubPersistenceTest` (CRUD Room + migración real `MIGRATION_1_2` desde esquema v1) | **2/2 OK** |
| `ExampleRobolectricTest` | **1/1 OK** |
| `ExampleUnitTest` | **1/1 OK** |

### Cobertura de las 7 categorías obligatorias
1. Documentación técnica con `<pre><code class="language-kotlin">` — **OK** (indentación, saltos de línea y cerca ```` ```kotlin ````).
2. Artículo convencional (`<article>`, cita, `<figure>`/`<figcaption>`, `img[alt]`, enlace) — **OK**.
3. Listas anidadas (`ol`/`ul`), jerarquía `h1`–`h3` y `<dl>`/`<dt>`/`<dd>` — **OK**.
4. Tabla HTML estándar convertida a tabla Markdown — **OK**.
5. Fixture fiel a MediaWiki/`cppreference` `while` (`table.t-sdsc-begin`, `div.mw-geshi` `.de1`, `.t-example`, `<iframe>`, encabezado vacío, chrome MediaWiki) — **OK**.
6. Páginas protegidas (Cloudflare), autenticación (`input[type=password]`), contenido vacío y URL inválida — **OK**.
7. SPA parcialmente recuperable (`#root` + fragmento estático + `<noscript>`) — **OK** (conserva texto parcial y marca `JS_REQUIRED` + `potentiallyIncomplete = true`).

## 6. Comparativa v0.1 vs v0.1.1 (referencia `while` en C++)

| Aspecto | v0.1 (`0.1.0.0.0.2026`) | v0.1.1 (`0.1.1.0.0.2026`, fixture HTML) |
| --- | --- | --- |
| Contenedor | Cayó a `body` | `#mw-content-text .mw-parser-output` |
| Ruido MediaWiki (`Log in`, `Discussion`, `View history`) | Incluido en el documento | **Eliminado** (registrado en `discardedCategories`) |
| Apartado `Syntax` (`table.t-sdsc-begin`) | Vacío / perdido | **Preservado** en bloque ```` ```cpp ```` |
| Código equivalente / ejemplos (`.mw-geshi`, `.t-example`) | Pérdida de saltos/indentación | **Preservados** con indentación y salida |
| Diagnóstico de extracción | Inexistente | Conteos reales + advertencias (`Empty notes`, `iframe`) |
| Material complementario (Apartado 4) | Vacío | Enlaces relevantes absolutos (sin `action=edit`) |
| Apartado 5 | `Síntesis provisional` | `Síntesis final provisional` (compatible con importación heredada) |

## 7. Dependencias, compilación y APK verificado

- **Dependencias añadidas / eliminadas / modificadas:** **0** (se reutilizaron `OkHttp 4.10.0`, `Jsoup 1.18.3`, `Moshi 1.15.2`, `Room 2.7.0`, `WorkManager 2.10.0`).
- **Compilación (`compile_applet` y `:app:assembleDebug`):** `BUILD SUCCESSFUL`.
- **APK generado:** `dist/ResearchHub-v0.1.1-debug.apk` (v0.1 conservado intacto en `dist/ResearchHub-v0.1-debug.apk`).
- **Tamaño:** `22342276` bytes (`21.3 MiB` aprox.).
- **SHA-256:** `07bc88ca94b5e3e965ab6000ac96e4eae83594229c482eed21d7d20515163956`.
- **`aapt2`:** `package='com.aistudio.researchhub.bhxkrn'`, `versionCode='2'`, `versionName='0.1.1'`, `minSdkVersion='24'`, `targetSdkVersion='37'`, único permiso `android.permission.INTERNET`.
- **`apksigner`:** Firma **Debug** (`CN=Android Debug, O=Android, C=US`), APK Signature Scheme v2 verificada, misma clave que v0.1 (`19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`).

## 8. Limitaciones verificadas y próximos pasos

- **Sin descarga en vivo de `cppreference.com` desde el sandbox:** `curl` desde este entorno recibió **`HTTP 403` (`5318` bytes)** por protección anti-bot del sitio. Recomendación: probar la extracción real directamente desde el Motorola Moto G52 (Android 13) tras instalar `ResearchHub-v0.1.1-debug.apk`.
- **Sin emulador Android ni Moto G52 físico conectados** en este entorno (verificación de interfaz mediante compilación y pruebas JVM/Robolectric).
- **Sin credenciales GitHub ni `.git` configurado:** el APK y el código no fueron subidos ni publicados en Release desde aquí.
- **No se implementaron** análisis de PDF, OCR de imágenes, interpretación visual de diagramas/fórmulas ni exportación PDF (reservados para iteraciones posteriores).
- **Recomendación para v0.1.2:** validar en dispositivo real con `cppreference.com`, Wikipedia y 3–5 blogs técnicos; recolectar casos donde algún contenedor o tabla no estándar requiera nuevas reglas en `ContentContainerSelector` antes de abordar soporte de documentos PDF.
