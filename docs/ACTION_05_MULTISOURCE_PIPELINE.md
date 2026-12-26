# ACCIÓN 05 — Integridad y consolidación del pipeline multi-fuente

**Estado:** Investigada y documentada — **pendiente de revisión y autorización explícita del propietario**. No debe iniciarse ninguna implementación hasta recibir aprobación.  
**Rama prevista de implementación futura:** `0.3.1.x` *(sin asignación de `versionName`, `versionCode` ni `FULL_VERSION` en esta etapa)*  
**Versión base inspeccionada:** `0.3.0.0.1` (`versionCode = 13`, `FULL_VERSION = 0.3.0.0.1.0.2026`, `applicationId = com.aistudio.researchhub.bhxkrn`, `IS_BETA_CHANNEL = true`)  
**Fecha de investigación:** `2026-12-26`  
**Documentos previos relacionados:** `docs/RESEARCH_ACTION_03_WEB_SEARCH.md`, `docs/ACTION_04_ACADEMIC_DISCOVERY.md`, `docs/IMPLEMENTATION_REPORT_ACTION_04.md`

---

## Comparativa de alternativas evaluadas para seleccionar la Acción 05

Antes de fijar una propuesta principal se compararon las alternativas reales identificadas en el código, los informes previos y la solicitud del propietario:

| Alternativa | Importancia funcional | Riesgo técnico | Dependencias nuevas | Complejidad | Compat. API 24 | Impacto RAM / CPU / batería / red (Moto G52) | Beneficio real | Riesgo de regresión |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **A. Integridad y consolidación del pipeline multi-fuente** *(seleccionada)* | **Muy alta** | Bajo–Medio | **Ninguna (`0`)** | Media | Total | **Bajo / favorable** (cola acotada, sin descargas masivas de imágenes por defecto, cancelación limpia) | Desbloquea por completo la utilidad real de Acción 04 y corrige fallos confirmados de colisión de imágenes, sobrescritura concurrente y documento incompleto | Bajo (mantiene intacto el flujo manual mono-URL) |
| **B. Extracción de PDF académicos (`application/pdf`)** | Alta | Medio–Alto | Sí (requiere librería PDF + `dependency-advisor`) | Alta | Por validar según librería | Alto (PDFs pesados / OOM en gama media) | Útil para artículos de acceso abierto | Medio (APK más grande, consumo RAM) |
| **C. Evaluación/prototipo de WebView headless (`DEC-08`)** | Incierto (sin datos reales de tasa `JS_REQUIRED`) | Alto | No (SDK), pero mayor superficie JS | Alta | Parcial (dependiente de Chromium del SO) | **Muy alto** (RAM, CPU, batería, seguridad) | Sin evidencia suficiente aún | Alto |
| **D. Proxy HTTPS propio (`DEC-04`)** | Baja en alcance académico actual | Alto | Backend externo + hosting | Muy alta | Total | Ligeramente menor en red | No justificado mientras Crossref + BYO OpenAlex cubran la etapa | Medio |
| **E. Calibración definitiva de `DEC-06`** | Media–Alta | Bajo | Ninguna | Baja | Total | Requiere medición física | Imposible cerrar sin Moto G52 real y sin lote multi-fuente funcional | Bajo |
| **F. Síntesis / contraste automatizado avanzado (heurístico o IA)** | Media | Alto (riesgo epistémico de mezclar contenido no verificado) | Posible SDK/API según enfoque | Alta | Depende | Medio–Alto | Prematuro sin extracción y atribución multi-fuente fiables primero | Alto |
| **G. Mantenimiento diferido (`SEC-06` Jsoup / CI en 2 jobs / docs desactualizados)** | Baja–Media | Bajo | Desugaring si sube Jsoup | Baja–Media | Requiere desugaring para Jsoup 1.23+ | Ninguno | Higiénico, pero no corrige fallos funcionales actuales | Bajo |

**Por qué se selecciona la alternativa A como única propuesta principal:**  
La Acción 04 ya permite descubrir candidatos en Crossref/OpenAlex y **promover múltiples fuentes** dentro de una misma investigación. Sin embargo, la inspección directa del código confirma que el resto del pipeline (extracción, actualización en Room, generación de secciones del documento, renderizado de imágenes/tablas, controles por fuente y exportación `.rhub`) **sigue diseñado para una sola fuente**, causando pérdida silenciosa de datos en concurrencia, colisiones reales de imágenes (`rhub-img:img_1`), desalineación de tablas y ausencia de botones para extraer/reintentar/revisar fuentes promovidas. Corregir esta discontinuidad es el paso previo obligatorio antes de evaluar PDFs (`B`), `DEC-08` (`C`), calibración definitiva de `DEC-06` (`E`) o cualquier contraste avanzado (`F`).

---

### 1. Resultado esperado

- **Qué queremos conseguir:** convertir Research Hub en una aplicación genuinamente **multi-fuente** de extremo a extremo, asegurando que las investigaciones con múltiples fuentes (manuales o promovidas desde Crossref/OpenAlex) se extraigan, persistan, visualicen, revisen y exporten **sin colisiones, sin sobrescrituras silenciosas y con atribución clara por fuente**.
- **Qué problema resuelve:** tras la Acción 04, un usuario puede promover varios artículos académicos a una investigación, pero:
  1. `extractSpecificSource()` omite la descarga de imágenes, no actualiza las secciones del documento y puede sobrescribir fuentes modificadas en paralelo.
  2. `startExtraction()` y `ResearchWorker` operan únicamente sobre `sources.firstOrNull()` y sobrescriben todo el documento con la primera fuente.
  3. Las imágenes inline (`rhub-img:img_1`) y las tablas de distintas fuentes colisionan al renderizar y al exportar Markdown.
  4. No existe forma desde la UI de extraer/reintentar/cancelar una fuente individual promovida, marcarla como revisada manualmente (`USER_REVIEWED`) ni extraer en lote varios candidatos seleccionados respetando `DiscoveryExecutionConfig.maxSourcePagesToExtract`.
  5. Al exportar/importar `.rhub` se pierden los candidatos académicos y la procedencia académica de las fuentes promovidas.
- **Comportamiento final esperado:**
  - Actualización atómica por fuente individual en Room (sin borrar/reinsertar toda la lista `sources` durante extracciones concurrentes o promociones).
  - Cola de extracción multi-fuente secuencial o con concurrencia acotada, cancelable, con progreso real por fuente y descarga opcional de imágenes en lotes (respetando `DiscoveryExecutionConfig` sin fijar límites definitivos para `DEC-06`).
  - Generación de las secciones **1. Resumen**, **3. Desarrollo**, **4. Material complementario** y **5. Síntesis final provisional** con **atribución explícita por fuente** (sin afirmar veracidad factual ni mezclar estados).
  - Identificación inequívoca de imágenes y tablas por fuente tanto en pantalla (`ResearchDetailScreen`) como en exportación Markdown (`.md`) y paquetes `.rhub`.
  - Controles por fuente en la sección **2. Fuentes**: extraer/reintentar, cancelar, eliminar y marcar/desmarcar explícitamente `USER_REVIEWED` (siempre manual y aclarando que no garantiza veracidad factual).
  - Preservación de la investigación manual mono-URL tal como funciona hoy.
- **Beneficio para Research Hub:** cierra la brecha funcional dejada por la Acción 04, protege la integridad de investigaciones, imágenes y `.rhub`, habilita una futura medición real en Moto G52 para calibrar `DEC-06` y sienta la base limpia para futuras mejoras (PDFs, contraste estructurado o evaluación de `DEC-08`).

---

### 2. Investigación y fundamento técnico

#### 2.1. Hallazgos de investigaciones anteriores y estado documental
- **Acción 02 (`docs/CI_CD_GITHUB_ACTIONS.md`, `docs/SECURITY_AUDIT_0.3.md`):** firma Debug conservada, canal BETA activo, `NetworkSecurityGuard` endurecido en IPv4/IPv6; quedaron diferidos `SEC-06` (Jsoup `1.18.3` por requerir Core Library Desugaring en `minSdk 24`), división del workflow CI en dos jobs para acotar `contents: write` solo al job de publicación, auditoría `gitleaks` sobre el historial Git remoto, ausencia de `LICENSE` y captura real pendiente de `cppreference` (`HTTP 403`).
- **Limpieza histórica (`docs/HISTORICAL_CLEANUP_AUDIT_0.3.0.0.1.md`):** `ResearchWorker.kt` quedó clasificado en Categoría E (*dudoso*: válido y compilado, pero sin llamadas `enqueue` desde la UI).
- **Acción 03 (`docs/RESEARCH_ACTION_03_WEB_SEARCH.md`):** detectó que OpenAlex sin clave devolvió 5/5 `HTTP 429` (`retry-after: 27422`) frente a 5/5 `HTTP 200` de Crossref público (mediana `3.654 ms`, 28 % con abstract). Propuso una fase posterior de soporte multi-fuente, separación de candidatos y evaluación futura de límites en Moto G52.
- **Acción 04 (`docs/ACTION_04_ACADEMIC_DISCOVERY.md`, `docs/IMPLEMENTATION_REPORT_ACTION_04.md`):** implementada localmente con Crossref/OpenAlex, Room v3 (`academic_candidates`), `OpenAlexKeyStore`, 24 suites / 156 pruebas JVM/Robolectric en verde (`BUILD SUCCESSFUL in 28s`). **Estado: parcialmente verificada** (pendientes Moto G52 físico, OpenAlex real con clave propia, Keystore hardware-backed y revisión visual en dispositivo/emulador).

#### 2.2. Clasificación rigurosa de evidencias e incidencias

**A. Problemas confirmados directamente en el código actual**
1. **Colisión de IDs de imágenes multi-fuente en renderizado y exportación:**
   - `StructuredContentParser.kt:374` genera `val id = "img_${images.size + 1}"` (`img_1`, `img_2`, …) reiniciando el contador para cada fuente.
   - `DocumentFormatter.kt:251–254` aplana todas las imágenes en un único mapa (`associate { it.id to it.url }`), de modo que `img_1` de la fuente 2 **sobrescribe silenciosamente** a `img_1` de la fuente 1 al exportar Markdown.
   - `DocumentImageSupport.kt:225–227` resuelve `rhub-img:<id>` con `sourceImages.firstOrNull { it.id == id }`, y `ResearchDetailScreen.kt:472–474` aplana `record.sources.flatMap { ... }`; por ello los marcadores `rhub-img:img_1` de la fuente 2 **muestran la imagen de la fuente 1** (aunque `DocumentImageSupport.kt:302` ya reconocía en `imageDedupKey` que distintas fuentes comparten `img_1`).
2. **Desalineación de tablas y URL base en vista de desarrollo multi-fuente:**
   - `ResearchDetailScreen.kt:475–477, 1105–1110` aplana `sourceTables` con un único `tableCursor` global, susceptible de emparejar una tabla de la fuente 2 con el objeto `StructuredTable` equivocado si hay edición manual o diferencias entre fuentes.
   - `ResearchDetailScreen.kt:478–482, 506–510` fija `primaryBaseUrl` usando únicamente `record.sources.firstOrNull()`, resolviendo referencias relativas de fuentes posteriores contra el dominio de la primera.
   - Además, `ResearchDetailScreen.kt:485–487` concatena `extractedContent` sin encabezados separadores de fuente (a diferencia de `DocumentFormatter.kt:270–276`).
3. **Condición de carrera y fuga de cancelación en extracciones de fuentes promovidas:**
   - `ResearchViewModel.kt:374–436` (`extractSpecificSource`) lee `latest = repository.getById(researchId)`, reemplaza una fuente y ejecuta `repository.save(latest.copy(...))`, que en `ResearchDao.kt:60–66` (`upsertWithSources`) hace **`deleteSourcesByResearchId` + `insertSources`**. Si dos extracciones finalizan cerca o si `promoteCandidateToSource` inserta una fuente nueva en esa ventana, la escritura tardía puede **borrar o revertir** cambios concurrentes.
   - `ResearchViewModel.kt:376` guarda trabajos bajo la clave `"$researchId:$sourceId"`, pero `deleteResearch()` (`ResearchViewModel.kt:664`) solo cancela `extractionJobs[id]`, dejando sin cancelar los trabajos de fuentes promovidas.
   - `_activeTask` (`ResearchViewModel.kt:153, 381–386, 430–432`) es único, de modo que dos extracciones concurrentes se pisan el progreso y limpian el indicador al terminar la primera.
4. **Extracción incompleta de fuentes promovidas y acoplamiento mono-fuente:**
   - `extractSpecificSource()` (`ResearchViewModel.kt:388–420`) **no descarga imágenes** (`ImageAssetManager`) y **no actualiza** `summary`, `development`, `supplementaryMaterial` ni `provisionalSynthesis`.
   - `startExtraction()` (`ResearchViewModel.kt:474–619`) y `ResearchWorker.kt:29, 49, 106–110` solo procesan `sources.firstOrNull()` y sobrescriben las secciones del documento con esa única fuente.
   - `DocumentFormatter.kt:30–148` (`buildSummaryFromExtraction`, `buildSupplementaryMaterial`, `buildProvisionalSynthesis`) solo acepta una única `ResearchSource`.
5. **Controles faltantes por fuente y pérdida de procedencia académica:**
   - `SourceDetailBlock` (`ResearchDetailScreen.kt:650–712`) no ofrece acciones individuales de extraer/reintentar, cancelar ni eliminar una fuente, ni un control manual para `VerificationStatus.USER_REVIEWED` (la UI actualmente no tiene camino para establecer `USER_REVIEWED`).
   - `ResearchRepository.promoteCandidateToSource()` (`ResearchRepository.kt:180–187`) descarta `doiNormalized`, `providers`, `authors`, `publicationYear`, `venueOrJournal` y `abstractSnippet` al construir `ResearchSource`.
   - `CandidateState.SELECTED` (`AcademicDiscoveryModels.kt:23`) y `DiscoveryExecutionConfig.maxSourcePagesToExtract` (`:82`) existen definidos pero no están conectados a ningún flujo de selección/extracción por lote.
6. **Portabilidad `.rhub` incompleta tras Acción 04:**
   - `RhubFormatManager.kt` no exporta ni importa `academic_candidates` ni la procedencia académica asociada a fuentes promovidas.
7. **Desfase documental detectado (deuda menor):**
   - `README.md` (`:44, :144`) y `docs/ARQUITECTURA.md` (`:3, :78, :168`) siguen describiendo Room `v2` y `13 suites / 89 tests`, pese a que el proyecto actual tiene Room `v3` y `24 suites / 156 tests` (tras Acción 04).

**B. Limitaciones conocidas**
- `UrlExtractor.kt:116–127` no procesa `application/pdf` ni ejecuta JavaScript (`JS_REQUIRED`).
- No hay `.git` ni `gh` en este entorno de investigación: no es posible auditar rama actual, HEAD ni últimos commits locales.
- No hay dispositivo físico ni emulador ADB: sin mediciones reales de RAM, CPU, batería, latencia móvil ni validación real de OpenAlex con clave propia o Keystore físico.
- `jsoup = 1.18.3` se mantiene fijado (`SEC-06` diferido).
- `app/src/test/java/com/example/ImageVisualization0312Test.kt:59` mantiene una advertencia preexistente de deprecación (`createComposeRule`).

**C. Mejoras propuestas (NO aprobadas aún)**
- Operaciones DAO atómicas por fuente individual (`updateSourceById`, `deleteSourceById`, `updateVerificationStatus`).
- Identificación con ámbito de fuente para imágenes/tablas (`<sourceId>` + `<imageId>` o renderizado por bloque de fuente en lugar de listas aplanadas globales).
- Cola multi-fuente controlada (secuencial por defecto, cancelable, opcionalmente respaldada por `ResearchWorker`) con política explícita sobre descarga de imágenes en lote.
- Generación determinista multi-fuente en `DocumentFormatter` (resumen, desarrollo por secciones con origen, material complementario consolidado y síntesis provisional honesta con conteo de fuentes extraídas/fallidas/pendientes/`USER_REVIEWED`).
- Enlace opcional/persistido de procedencia académica (`source_provenance` o columnas opcionales / consulta cruzada a `academic_candidates.promoted_source_id`) y extensión retrocompatible de `.rhub` (`academic_candidates.json` opcional en `futureExtensions` sin romper `.rhub` v1.0).
- Flujo opcional de selección y extracción por lotes conectado a `CandidateState.SELECTED` y `DiscoveryExecutionConfig.maxSourcePagesToExtract`.
- Sincronización documental de `README.md` y `docs/ARQUITECTURA.md` cuando el propietario apruebe cerrar la etapa.

**D. Hipótesis que necesitan pruebas**
- En el **Moto G52**, ejecutar extracciones multi-fuente de forma secuencial (`maxConcurrency = 1`) con liberación inmediata del DOM de `Jsoup` y descarga de imágenes opcional en lote mantendrá el consumo de RAM y batería acotado.
- La proporción de enlaces devueltos por Crossref/OpenAlex que caen en `application/pdf`, muro de pago o `JS_REQUIRED` aún no se conoce empíricamente; debe medirse con datos reales antes de priorizar soporte PDF o evaluar `DEC-08`.
- El impacto en tamaño de `.rhub` al incluir metadatos `academic_candidates.json` es pequeño (decenas de KB), pero debe comprobarse respecto al límite `MAX_TOTAL_UNCOMPRESSED_BYTES = 25 MB` y `MAX_ZIP_ENTRIES = 128`.

**E. Propuestas anteriores encontradas sin implementar**
- **En `docs/RESEARCH_ACTION_03_WEB_SEARCH.md` (sección 10, propuesta original no aprobada):** Unidad B contemplaba adaptar `ResearchWorker` para multi-fuente y desactivar imágenes automáticas en lotes multi-fuente; Unidad C contemplaba selector explícito antes de extracción masiva. **No estaban aprobadas como bloque único** y solo parte fue cubierta en Acción 04.
- **En `docs/CI_CD_GITHUB_ACTIONS.md:38`:** propuesta de separar el workflow de CI en dos jobs para restringir `contents: write` solo al job de publicación.
- **En `docs/SECURITY_AUDIT_0.3.md:41`:** recomendación de ejecutar `gitleaks` en el historial remoto Git.
- **En `docs/HISTORICAL_CLEANUP_AUDIT_0.3.0.0.1.md:118`:** decidir si `ResearchWorker.kt` se reactiva o se retira.
- **En `docs/IMPLEMENTATION_REPORT_ACTION_04.md:148–149`:** actualizar referencia antigua a «13 suites» en `docs/ARQUITECTURA.md` y limpiar advertencia de `ImageVisualization0312Test.kt:59`.
- *(Nota: no existe en el repositorio ningún documento que identifique explícitamente propuestas firmadas por «Claude»; las propuestas previas detectadas provienen únicamente de los informes técnicos listados arriba y de la documentación de Acciones 02, 03 y 04.)*

**F. Decisiones ya aprobadas (vigentes y obligatorias)**
- `DEC-04`: A — sin backend inicial, interfaz preparada para proxy HTTPS futuro.
- `DEC-05` / Alcance B — solo Crossref y OpenAlex (búsqueda académica únicamente).
- `DEC-06`: C — límites operativos pendientes de calibrar tras pruebas físicas de rendimiento.
- `DEC-07`: A — tabla independiente `academic_candidates` y Room `v2 → v3` no destructivo.
- `DEC-08`: A — WebView headless solo puede *evaluarse* durante `0.3.1.x`; su implementación NO está aprobada.
- Conservación de firma Debug, `applicationId`, `versionName`/`versionCode`/`FULL_VERSION`, roadmap original y `jsoup = 1.18.3`.

**G. Decisiones que todavía necesitan aprobación del propietario (para Acción 05)**
- **`DEC-09` (Imágenes en extracción multi-fuente):** ¿en lotes multi-fuente las imágenes se descargan solo bajo petición explícita del usuario (recomendado para Moto G52), o automáticamente con límite por investigación (`MAX_TOTAL_IMAGES_BYTES = 12 MB`)?
- **`DEC-10` (Procedencia académica y `.rhub`):** ¿se conserva la procedencia académica únicamente consultando `academic_candidates` (sin migración de Room) y exportando un `academic_candidates.json` opcional dentro de `.rhub` v1.0, o se autoriza una migración Room `v3 → v4` para guardar `doi`/`provider` directamente en `sources`? *(Recomendación: evitar migración `v3 → v4` si `promoted_source_id` + `.rhub` opcional cubren la necesidad de forma retrocompatible.)*
- **`DEC-11` (Uso de `ResearchWorker`):** ¿se reactiva `ResearchWorker` para respaldar la cola multi-fuente en segundo plano (recomendado si la app se minimiza con varias fuentes) o se mantiene en coroutines de `ViewModel` y se documenta la decisión sobre `ResearchWorker`?
- **`DEC-12` (Actualización de `README.md` y `docs/ARQUITECTURA.md`):** ¿se autoriza al cerrar la Acción 05 sincronizar ambos documentos con Room `v3` y el número real de suites/pruebas?

---

### 3. Alcance de la implementación

- **Qué deberá desarrollar Gemini en una futura fase (solo tras aprobación):**
  1. **Persistencia segura por fuente (`data/`):** métodos DAO transaccionales/puntuales (`updateSource`, `deleteSourceById`, `updateSourceVerification`) que eviten sobrescribir toda la lista `sources` desde instantáneas obsoletas en `ResearchViewModel`.
  2. **Identidad de imágenes y tablas por fuente (`engine/`, `io/`, `ui/`):**
     - Resolver imágenes y tablas dentro del ámbito de su propia fuente (`ResearchSource.id` + `img.id` y `baseUrl` de **esa** fuente, no de `sources.firstOrNull()`).
     - En `DocumentFormatter.toMarkdown()` resolver `rhub-img:<id>` por fuente individual al generar cada bloque `### Contenido extraído de: ...` (manteniendo compatibilidad total con investigaciones heredadas de 1 sola fuente).
     - Evitar colisión de `tableCursor` renderizando el contenido extraído **agrupado por fuente** (cada bloque con su propia lista de imágenes, tablas y `baseUrl`).
  3. **Orquestación multi-fuente (`engine/` y `ui/ResearchViewModel.kt`):**
     - Cola de extracción por fuente o por lote de candidatos `SELECTED` respetando `DiscoveryExecutionConfig.maxSourcePagesToExtract`, `maxDownloadBytesTotal` y `maxSessionDurationMs` (todavía configurables/no definitivos según `DEC-06`).
     - Reutilización de `ImageAssetManager` también al extraer fuentes promovidas (según decisión `DEC-09`), con limpieza de archivos huérfanos si se elimina una fuente individual.
     - Seguimiento de progreso por fuente (`Map<String, ActiveTaskState>` o estado agregado con progreso `i/N`) y cancelación completa en `deleteResearch()` tanto para trabajos mono-URL como para claves `"$researchId:$sourceId"` / lotes.
     - Integración de `ResearchWorker` multi-fuente si se aprueba `DEC-11`.
  4. **Documento y atribución multi-fuente (`io/DocumentFormatter.kt`):**
     - Sobrecargas multi-fuente (`buildSummaryFromSources`, `buildSupplementaryMaterialFromSources`, `buildProvisionalSynthesisFromSources`) manteniendo las firmas existentes como delegados para compatibilidad con tests previos.
     - Cada fuente mantiene su propio estado (`PENDING`, `EXTRACTED`, `HTTP_ERROR`, `JS_REQUIRED`, etc.) y `VerificationStatus` (`UNVERIFIED`, `EXTRACTED_ONLY`, `USER_REVIEWED`). Prohibido elevar automáticamente a `USER_REVIEWED` o presentar la síntesis determinista como verificación factual.
  5. **Controles por fuente y selección de lote (`ui/`):**
     - En `SourceDetailBlock`: botones de **Extraer / Reintentar**, **Cancelar** (si está activa), **Marcar como revisada / Quitar revisión** (`USER_REVIEWED` manual con nota de que no garantiza veracidad), **Eliminar fuente** (con confirmación) y visualización de procedencia académica (DOI, proveedor, autores, año) cuando exista candidato vinculado.
     - En `AcademicDiscoverySection`: permitir marcar candidatos (`CandidateState.SELECTED`) y ejecutar extracción por lote respetando `DiscoveryExecutionConfig` y mostrando cuántos fallaron/omitieron por límite o `JS_REQUIRED`/`EMPTY_CONTENT` (generando además telemetría básica local útil para `DEC-06` y futura evaluación de `DEC-08`).
  6. **Portabilidad `.rhub` retrocompatible (`io/RhubFormatManager.kt`, `io/RhubModels.kt`):**
     - Incluir opcionalmente `academic_candidates.json` en exportación e importación (respetando `MAX_ZIP_ENTRIES = 128`, `MAX_TOTAL_UNCOMPRESSED_BYTES = 25 MB`, Zip Slip y remapeo de `researchId`/`promotedSourceId` al importar), preservando compatibilidad total con `.rhub` v1.0 antiguos sin ese archivo.
- **Componentes que podría modificar:** `ResearchDao.kt`, `ResearchRepository.kt`, `AcademicCandidateDao.kt`, `ResearchViewModel.kt`, `ResearchWorker.kt` (según `DEC-11`), `DocumentFormatter.kt`, `DocumentImageSupport.kt`, `ImageAssetManager.kt`, `RhubFormatManager.kt`, `RhubModels.kt`, `ResearchDetailScreen.kt`, `AcademicDiscoverySection.kt`, `MainActivity.kt` y pruebas asociadas.
- **Funcionalidades que deben permanecer intactas:** flujo manual mono-URL (`NewResearchScreen` + `startExtraction`), `NetworkSecurityGuard`, `CrossrefSearchProvider`, `OpenAlexSearchProvider`, `OpenAlexKeyStore`, `VerificationStatus` (valores sin renombrar), `MIGRATION_1_2` y `MIGRATION_2_3`, actualizador GitHub Releases, firma y `applicationId`.
- **Exclusiones expresas:** extractor PDF, WebView headless (`DEC-08`), proxy HTTPS (`DEC-04`), Brave Search/SearXNG, IA/LLM para redactar resúmenes, cambios de `jsoup` (`SEC-06`), cambios de versión/`versionCode`/`signingConfigs`, modificación del roadmap original y publicación de Releases.
- **Riesgos de ampliar el alcance:** mezclar extracción PDF o WebView headless en esta misma unidad multiplicaría el riesgo de OOM, regresiones y dependencias antes de estabilizar el pipeline multi-fuente base.

---

### 4. Requisitos previos y dependencias

- **Implementaciones necesarias:** Acción 04 ya implementada localmente (Room v3, `academic_candidates`, `AcademicDiscoveryOrchestrator`, `OpenAlexKeyStore`).
- **Componentes existentes a reutilizar:** `UrlExtractor`, `ImageAssetManager`, `NetworkSecurityGuard`, `StructuredContentParser`, `DocumentImageSupport`, `DocumentFormatter`, `RhubFormatManager`, `ResearchDao`, `AcademicCandidateDao`, `DiscoveryExecutionConfig` y `ResearchWorker`.
- **Compatibilidad Android:** `minSdk = 24`, `targetSdk = 37`, `compileSdk = 37`, Kotlin `2.4.21`, AGP `9.1.1`. Sin APIs posteriores a API 24 sin guarda.
- **Dependencias técnicas:** **ninguna dependencia nueva (`0`)**. Todo se construye sobre el stack actual (`room 2.7.0`, `work-runtime-ktx 2.10.0`, `okhttp 4.10.0`, `moshi 1.15.2`, `jsoup 1.18.3`, `coroutines 1.10.2`).
- **Arquitectura a respetar:** MVVM + `StateFlow`, operaciones de E/S en `Dispatchers.IO`, transacciones Room explícitas, `observeSummaryRows()` ligero para Home/History/Library y separación estricta entre `DISCOVERED`, `EXTRACTED_ONLY`, `UNVERIFIED` y `USER_REVIEWED`.
- **Pruebas o evidencias previas recomendadas antes de empezar:**
  1. Aprobación explícita de `DEC-09`..`DEC-12` y del alcance de la Acción 05.
  2. Ejecución de las pruebas físicas pendientes de la Acción 04 en **Moto G52** (o registro explícito de si el propietario autoriza iniciar Acción 05 en paralelo antes de concluir esas pruebas).

---

### 5. Procedimiento de implementación

1. **Inspección previa:** re-verificar `ResearchDao`, `AcademicCandidateDao`, `ResearchRepository`, `ResearchViewModel`, `DocumentFormatter`, `DocumentImageSupport`, `RhubFormatManager`, `ResearchDetailScreen` y tests existentes para confirmar líneas exactas y evitar regresiones.
2. **Diseño técnico mínimo:**
   - Definir actualizaciones atómicas por fuente en `ResearchDao` y `ResearchRepository`.
   - Definir contrato de **agrupación por fuente** (`SourceDocumentBlock` o iteración directa sobre `record.sources` cuando `development` no ha sido editado manualmente, conservando respaldo para `record.development` editado o importado).
   - Definir formato JSON opcional `academic_candidates.json` dentro de `.rhub` v1.0 con remapeo de IDs.
3. **Implementación de capa de datos:** añadir `updateSource`, `deleteSourceById`, `updateSourceVerification` y consulta de procedencia vinculada en `ResearchRepository`. Evitar migración de Room si se aprueba `DEC-10` sin columnas nuevas.
4. **Implementación de documento y resolución de medios:**
   - Refactorizar `DocumentFormatter` con builders multi-fuente deterministas y resolución de `rhub-img:<id>` **por fuente**.
   - Corregir `DocumentImageSupport` / `ResearchDetailScreen` para usar las imágenes, tablas y `baseUrl` de **cada fuente** sin colisionar `img_1` ni `tableCursor`.
5. **Implementación de orquestación multi-fuente y `ResearchWorker` (según `DEC-11`):**
   - Reemplazar la sobrescritura `repository.save(latest.copy(...))` en `extractSpecificSource` por actualización atómica de esa fuente + recomposición coherente de secciones automáticas (respetando ediciones manuales del usuario mediante bandera o evitando sobrescribir si `development` difiere del generado).
   - Conectar `CandidateState.SELECTED` + extracción en cola secuencial acotada por `DiscoveryExecutionConfig.maxSourcePagesToExtract`, con cancelación limpia y limpieza de trabajos en `deleteResearch()`.
6. **Integración de UI:** controles por fuente en `SourceDetailBlock`, casillas de selección/lote en `AcademicDiscoverySection`, progreso multi-fuente claro y etiquetas honestas de estado/verificación.
7. **Portabilidad `.rhub`:** añadir exportación/importación opcional de `academic_candidates.json` en `RhubFormatManager` validando límites de tamaño, entradas y remapeo de IDs sin romper paquetes v1.0 previos.
8. **Manejo de errores y seguridad:** validar siempre URLs mediante `UrlValidator` + `NetworkSecurityGuard`; en lotes, un error en la fuente `i` (`HTTP 403`, `TIMEOUT`, `JS_REQUIRED`, `application/pdf`) **no detiene** el resto de la cola; jamás exponer API keys ni rutas locales en `.rhub` o logs.
9. **Rendimiento (Moto G52):** extracción secuencial por defecto (`maxConcurrency = 1`), liberación de `Document` de `Jsoup` tras cada página, descarga de imágenes acotada o manual (`DEC-09`) y registro local ligero (sin analítica externa) de tiempos, bytes y tasa de `JS_REQUIRED`/no-HTML para informar **`DEC-06`** y **`DEC-08`**.
10. **Pruebas de regresión:** nuevas suites JVM/Robolectric cubriendo concurrencia, colisión `img_1`, tablas por fuente, `baseUrl` por fuente, builders multi-fuente, `USER_REVIEWED` manual, cancelación total en `deleteResearch()`, lote con `maxSourcePagesToExtract` y roundtrip `.rhub` con candidatos + compatibilidad `.rhub` v1.0 antiguo.

---

### 6. Criterios de aceptación

- **Funcionales:**
  - [ ] Al promover 2 o más candidatos y extraerlos (individualmente o en lote), **todas** las fuentes extraídas se reflejan en el documento con encabezado/atribución propios.
  - [ ] `SourceDetailBlock` permite extraer/reintentar, cancelar, eliminar y alternar manualmente `USER_REVIEWED` en **cualquier** fuente individual, aclarando que no garantiza veracidad factual.
  - [ ] Ninguna fuente pasa a `USER_REVIEWED` automáticamente.
  - [ ] La selección de lote (`CandidateState.SELECTED`) respeta `DiscoveryExecutionConfig.maxSourcePagesToExtract`, `maxDownloadBytesTotal` y `maxSessionDurationMs`.
  - [ ] Un fallo en una fuente (`403`, `TIMEOUT`, `JS_REQUIRED`, PDF) no detiene ni borra las demás fuentes de la investigación.
  - [ ] La investigación manual mono-URL continúa funcionando exactamente igual que antes.
- **Técnicos:**
  - [ ] Dos extracciones concurrentes o una extracción simultánea con `promoteCandidateToSource()` **no** pierden ni sobrescriben fuentes en Room.
  - [ ] `deleteResearch()` cancela todos los trabajos activos de esa investigación, incluidas fuentes individuales y lotes.
  - [ ] Dos fuentes con marcadores `rhub-img:img_1` muestran y exportan a `.md` **cada una su propia imagen**, y sus rutas relativas se resuelven contra su propio `finalUrl`/`originalUrl`.
  - [ ] Dos fuentes con tablas no cruzan ni desalinean `StructuredTable`.
  - [ ] Exportar e importar `.rhub` preserva los candidatos académicos y el vínculo con fuentes promovidas sin filtrar rutas locales ni romper `.rhub` v1.0 previos.
  - [ ] `observeSummaryRows()` permanece ligero (sin texto extraído, diagnósticos ni abstracts).
- **Rendimiento:**
  - [ ] En cola multi-fuente se procesa secuencialmente por defecto (`maxConcurrency = 1`), sin mantener múltiples DOMs de `Jsoup` en memoria simultáneamente.
  - [ ] Los topes de `ImageAssetManager` (`3 MB`/imagen, `12 MB`/investigación) siguen respetándose en modo multi-fuente.
- **Compatibilidad:**
  - [ ] Cero dependencias nuevas; compilación compatible con `minSdk = 24`.
  - [ ] Sin cambios en valores de `VerificationStatus`, `MIGRATION_1_2`, `MIGRATION_2_3` ni `signingConfigs`.
- **Pruebas automatizadas:**
  - [ ] Todas las suites previas (`24` / `156` tests) + nuevas suites multi-fuente superadas con `0` fallos y `0` errores.
- **Pruebas físicas y evidencias necesarias para aprobar:**
  - [ ] Ejecución real en **Moto G52** de una investigación con ≥ 3 fuentes promovidas (incluyendo al menos una fallida/`JS_REQUIRED`/PDF y otra con imágenes/tablas), verificando memoria, fluidez, cancelación, exportación/importación `.rhub` y visualización real.
  - [ ] Recolección de métricas reales (tiempos, bytes, proporción `EXTRACTED` vs `JS_REQUIRED` vs `application/pdf`) como insumo para `DEC-06` y evaluación futura de `DEC-08`.

---

### 7. Validación y entrega

- **Compilación requerida:** `./gradlew :app:testDebugUnitTest :app:assembleDebug`
- **Pruebas automatizadas esperadas:**
  - Suite de concurrencia e integridad multi-fuente en Room (`updateSource`, `deleteSourceById`, promoción simultánea, cancelación en `deleteResearch`).
  - Suite de colisión de medios y tablas multi-fuente (`rhub-img:img_1` en 2 fuentes, `baseUrl` distintos, `StructuredTable` por fuente, exportación `.md`).
  - Suite de `DocumentFormatter` multi-fuente (resumen, desarrollo con encabezados, material complementario, síntesis provisional sin falsas afirmaciones de veracidad).
  - Suite de lote controlado (`CandidateState.SELECTED` + `DiscoveryExecutionConfig.maxSourcePagesToExtract` + fallo parcial + `Retry`/cancelación).
  - Suite de roundtrip `.rhub` con `academic_candidates.json` y retrocompatibilidad con `.rhub` v1.0 sin dicho archivo.
- **Pruebas manuales:** crear investigación desde consulta → descubrir con Crossref/OpenAlex → promover 3 candidatos (1 solo promover, 1 promover y extraer, 1 en lote) → comprobar imágenes/tablas → marcar 1 como `USER_REVIEWED` → exportar `.md` y `.rhub` → reimportar `.rhub` y verificar integridad.
- **Validación en Moto G52:** obligatoria antes de declarar la Acción 05 «completamente verificada» (RAM pico, fluidez de scroll, batería, red móvil y verificación visual de fuentes/imágenes/tablas).
- **Archivos que podrían modificarse en la implementación futura:** `ResearchDao.kt`, `AcademicCandidateDao.kt`, `ResearchRepository.kt`, `ResearchViewModel.kt`, `ResearchWorker.kt` *(si `DEC-11` lo aprueba)*, `DocumentFormatter.kt`, `DocumentImageSupport.kt`, `ImageAssetManager.kt`, `RhubFormatManager.kt`, `RhubModels.kt`, `ResearchDetailScreen.kt`, `AcademicDiscoverySection.kt`, `MainActivity.kt`, nuevas suites en `app/src/test/java/com/example/` y (si `DEC-12` lo aprueba) `README.md` y `docs/ARQUITECTURA.md`.
- **Informe final esperado:** `docs/IMPLEMENTATION_REPORT_ACTION_05.md` con resultados exactos de build/tests, regresiones resueltas, métricas JVM vs Moto G52 y estado individual de cada criterio de aceptación.
- **Pendientes conocidos que seguirán fuera de Acción 05:** soporte de `application/pdf`, decisión sobre WebView headless (`DEC-08`), proxy HTTPS (`DEC-04`), actualización de `jsoup` (`SEC-06`), división de jobs CI para `contents: write`, auditoría `gitleaks` del historial remoto, definición de `LICENSE`, captura real de `cppreference` (`HTTP 403`) y advertencia menor de `ImageVisualization0312Test.kt:59`.

---

### 8. Contexto de la siguiente acción

- **Qué funcionalidad podría abordarse después (Acción 06, NO definida ni aprobada aún):** apoyada en los datos reales recolectados por el pipeline multi-fuente de la Acción 05 en Moto G52, las candidatas naturales serán:
  1. **Calibración definitiva de `DEC-06` y extracción de PDF académicos (`application/pdf`)** si la telemetría demuestra una proporción alta de resultados académicos de Crossref/OpenAlex enlazando a PDF de acceso abierto; o
  2. **Evaluación formal de `DEC-08` (WebView headless)** únicamente si la tasa real de `JS_REQUIRED` en fuentes académicas justifica su coste de RAM/batería/seguridad; o
  3. **Contraste estructurado entre múltiples fuentes** (detección de acuerdos/divergencias/vacíos con citas exactas a cada fuente extraída).
- **Relación con la Acción 05:** todas esas evoluciones dependen de que antes exista un almacenamiento, renderizado y conteo multi-fuente sin colisiones ni pérdidas de datos.
- **Resultados y dependencias que quedarían preparadas:** cola multi-fuente reutilizable (`DiscoveryExecutionConfig`), contadores fiables de `EXTRACTED` vs `JS_REQUIRED` vs `EMPTY_CONTENT` (`application/pdf`), portabilidad `.rhub` con candidatos y procedencia, e integridad concurrente en Room.
- **Información que deberá transferirse a la siguiente acción:** métricas reales medidas en Moto G52 (RAM, tiempos, bytes), distribución porcentual de códigos de salida de extracción sobre enlaces reales de Crossref/OpenAlex, y estado de aprobación de `DEC-06`, `DEC-08` y `DEC-04`.

---

*Nota de alcance: esta tarea se limitó exclusivamente a investigación y creación de `docs/ACTION_05_MULTISOURCE_PIPELINE.md`. No se implementó código, no se modificaron versiones, firma, Gradle, roadmap ni historial Git, y no se inició la Acción 06.*
