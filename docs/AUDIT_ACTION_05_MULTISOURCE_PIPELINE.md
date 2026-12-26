# AUDITORÍA TÉCNICA INDEPENDIENTE — ACCIÓN 05
## Integridad y consolidación del pipeline multi-fuente

**Documento auditado:** `docs/ACTION_05_MULTISOURCE_PIPELINE.md`  
**Proyecto:** Research Hub (`com.aistudio.researchhub.bhxkrn`, `blueorb14/Investigador`)  
**Versión base inspeccionada:** `0.3.0.0.1` (`versionCode = 13`, `FULL_VERSION = 0.3.0.0.1.0.2026`, `IS_BETA_CHANNEL = true`)  
**Fecha de auditoría:** `2026-12-26`  
**Tipo de tarea:** Auditoría técnica documental y de código (**sin implementación ni modificación de archivos existentes**)  
**Estado de implementación de Acción 05:** **NO iniciada / NO autorizada** — pendiente de correcciones documentales y aprobación explícita del propietario.

---

## 1. Resumen ejecutivo

La propuesta `docs/ACTION_05_MULTISOURCE_PIPELINE.md` selecciona correctamente la prioridad técnica más urgente tras la Acción 04: consolidar el pipeline multi-fuente de extremo a extremo antes de abordar soporte PDF (`application/pdf`), evaluación de WebView headless (`DEC-08`) o un proxy HTTPS propio (`DEC-04`). El enfoque arquitectónico respeta `minSdk = 24`, no añade dependencias externas nuevas y preserva los principios epistémicos del proyecto (`USER_REVIEWED` ≠ veracidad factual; ranking heurístico ≠ certeza).

Sin embargo, la auditoría independiente sobre el código fuente real **confirma los 7 hallazgos preliminares**, realiza **precisiones conceptuales clave** (en particular, diferenciar la colisión lógica de `img_1` en memoria/Markdown respecto al almacenamiento en disco basado en SHA-256 de URL, y advertir del remapeo completo de UUIDs en `.rhub`), y descubre **10 riesgos adicionales no documentados** en la propuesta original, varios de ellos de severidad **Crítica** o **Alta**:

1. **Cancelación rota y riesgo de resurrección de investigación eliminada** (`MainActivity.kt`, `ResearchViewModel.kt`, `UrlExtractor.kt`).
2. **Omisión del presupuesto global de imágenes entre fuentes y captura de `CancellationException`** (`ImageAssetManager.kt`).
3. **Descarga remota automática silenciosa al renderizar `DocumentImageBlock`**, capaz de eludir la política `DEC-09` si solo se omite `ImageAssetManager` (`DocumentImageLoader.kt`, `DocumentImageBlock.kt`).
4. **Riesgo de sobrescritura por progreso anidado sin cancelar y ausencia de `withContext(NonCancellable)`** (`ResearchViewModel.kt`).
5. **Copia literal sin sanear de `source.localAttachmentPath` al importar `.rhub`** y exportación de `investigation.md` desde `record` sin normalizar (`RhubFormatManager.kt`).
6. **Orden no determinista de `sources` en `@Relation`**, pudiendo desplazar `sources.firstOrNull()` tras escrituras concurrentes o promociones (`ResearchWithSources.kt`, `ResearchViewModel.kt`).

**Dictamen final:** **`APROBADA CON CORRECCIONES DOCUMENTALES`** — la propuesta base es viable y está bien priorizada, pero **no debe iniciarse la implementación** hasta incorporar las correcciones documentales indicadas en la sección 8, dividir el trabajo futuro en subunidades controladas y recibir aprobación explícita del propietario sobre `DEC-09`..`DEC-12`.

---

## 2. Alcance y metodología

### 2.1. Archivos inspeccionados directamente
- **Documento principal auditado:** `docs/ACTION_05_MULTISOURCE_PIPELINE.md`
- **Capa de extracción y medios (`engine/`):** `StructuredContentParser.kt`, `UrlExtractor.kt`, `ImageAssetManager.kt`, `DocumentImageSupport.kt`, `DocumentImageLoader.kt`, `ResearchWorker.kt`, `NetworkSecurityGuard.kt`, `AcademicDiscoveryOrchestrator.kt`, `CrossrefSearchProvider.kt`, `OpenAlexSearchProvider.kt`
- **Capa de persistencia (`data/`):** `ResearchDatabase.kt`, `ResearchDao.kt`, `AcademicCandidateDao.kt`, `ResearchEntity.kt`, `SourceEntity.kt`, `AcademicCandidateEntity.kt`, `ResearchWithSources.kt`, `ResearchRepository.kt`
- **Capa de entrada/salida (`io/`):** `DocumentFormatter.kt`, `RhubFormatManager.kt`, `RhubModels.kt`
- **Modelos y configuración:** `ResearchModels.kt`, `ExtractionDiagnostics.kt`, `AcademicDiscoveryModels.kt`, `AppInfo.kt`, `app/build.gradle.kts`, `app/src/main/res/xml/network_security_config.xml`
- **Capa de interfaz (`ui/` y entrada):** `MainActivity.kt`, `ResearchViewModel.kt`, `DiscoveryUiState.kt`, `ResearchDetailScreen.kt`, `AcademicDiscoverySection.kt`, `DocumentImageBlock.kt`
- **Documentación relacionada:** `README.md`, `CHANGELOG.md`, `docs/ARQUITECTURA.md`, `docs/RHUB_FORMAT.md`, `docs/SECURITY_AUDIT_0.3.md`, `docs/HISTORICAL_CLEANUP_AUDIT_0.3.0.0.1.md`, `docs/CI_CD_GITHUB_ACTIONS.md`, `docs/DISTRIBUCION.md`, `docs/IMPLEMENTATION_REPORT_0.2.1.4.1.md`, `docs/IMPLEMENTATION_REPORT_0.3.0.0.1.md`, `docs/IMPLEMENTATION_REPORT_ACTION_04.md`, `docs/RESEARCH_ACTION_03_WEB_SEARCH.md`, `docs/ACTION_04_ACADEMIC_DISCOVERY.md`

### 2.2. Limitaciones explícitas de la auditoría
- **Sin acceso a `.git` ni `gh` CLI:** el entorno no expone repositorio Git (`fatal: not a git repository`), por lo que no se auditaron rama actual, `HEAD`, historial de commits ni estado remoto de GitHub Actions/Releases.
- **Sin emulador, ADB ni dispositivo físico Moto G52:** no se ejecutaron pruebas instrumentadas, pruebas de interfaz reales ni mediciones físicas de RAM, CPU, batería o red móvil.
- **Sin compilación ni ejecución de pruebas:** por ser una auditoría estrictamente de lectura y dictamen, no se ejecutó Gradle ni se crearon pruebas nuevas. Los resultados de pruebas citados (`24 suites / 156 tests`) provienen del informe previo `docs/IMPLEMENTATION_REPORT_ACTION_04.md` y no fueron re-ejecutados en esta sesión.
- **Incidencia menor de entorno:** la herramienta shell no resolvió comandos `grep` en este contenedor (código de salida `127`); la inspección se realizó íntegramente mediante lectura directa (`list_dir` y `view_file`) de los archivos fuente y documentales.

---

## 3. Verificación individual de los hallazgos preliminares

### H-01. Colisión de identificadores de imágenes entre fuentes
- **Archivo y líneas exactas:**
  - `app/src/main/java/com/example/engine/StructuredContentParser.kt:374, 412`
  - `app/src/main/java/com/example/io/DocumentFormatter.kt:251–259, 270–276`
  - `app/src/main/java/com/example/engine/DocumentImageSupport.kt:225–228, 302–303`
  - `app/src/main/java/com/example/ui/screens/ResearchDetailScreen.kt:472–474`
  - `app/src/main/java/com/example/engine/ImageAssetManager.kt:196–197` *(contraste de almacenamiento en disco)*
- **Código relevante verificado:**
  - `StructuredContentParser.kt:374`: `val id = "img_${images.size + 1}"`
  - `DocumentFormatter.kt:251–254`:
    ```kotlin
    val imageUrlById = record.sources
        .flatMap { it.diagnostics?.extractedImages.orEmpty() }
        .filter { it.id.isNotBlank() }
        .associate { it.id to it.url }
    ```
  - `DocumentImageSupport.kt:225–227`:
    ```kotlin
    if (trimmed.startsWith(DocumentFormatter.RHUB_IMAGE_SCHEME)) {
        val id = trimmed.removePrefix(DocumentFormatter.RHUB_IMAGE_SCHEME).trim()
        return sourceImages.firstOrNull { it.id == id }
    }
    ```
- **Condición de reproducción:** dos o más fuentes extraídas en la misma investigación contienen al menos una imagen inline (`![...](rhub-img:img_1)`).
- **Consecuencia funcional:**
  - **En exportación Markdown (`.md`):** `associate { it.id to it.url }` hace que la última fuente sobrescriba a las anteriores; `img_1` de la fuente 1 se exporta con la URL de la fuente 2 — incluso dentro del bucle de respaldo por fuente (`DocumentFormatter.kt:270–276`).
  - **En renderizado Compose (`ResearchDetailScreen`):** `firstOrNull { it.id == id }` sobre la lista aplanada hace que `rhub-img:img_1` de la fuente 2 muestre la imagen de la fuente 1.
- **Severidad:** **Alta** (corrupción visual y documental silenciosa en uso multi-fuente).
- **Clasificación:** **Reproducible** (demostrado de forma determinista por el código actual).
- **Evidencia:** lectura directa de los 5 archivos citados.
- **Precisión conceptual respecto al documento preliminar:** la propuesta preliminar no aclara qué ocurre **en disco**. En `ImageAssetManager.kt:196–197`, el nombre de archivo usa `sha256Hex(normalizedUrl).take(16)`, por lo que imágenes con URLs distintas **no se sobrescriben en disco**. En sentido inverso, si dos fuentes referencian la **misma URL exacta**, comparten el mismo archivo físico: borrar una fuente individual en el futuro **no debe eliminar** ese archivo mientras siga referenciado por otra fuente. Asimismo, **no** conviene renombrar masivamente los tokens almacenados `img_1` (rompería documentos heredados, tests y `.rhub` existentes); la solución segura es resolverlos **dentro del ámbito de su propia fuente**.
- **Corrección recomendada:** agrupar renderizado y resolución de tokens por fuente (`source.id` → `source.diagnostics?.extractedImages`), manteniendo compatibilidad con `img_1` heredados cuando `record.development` provenga de edición manual o de una sola fuente.

---

### H-02. Desalineación de tablas y `primaryBaseUrl` en vista de desarrollo multi-fuente
- **Archivo y líneas exactas:**
  - `app/src/main/java/com/example/ui/screens/ResearchDetailScreen.kt:475–498, 506–510, 1105–1110`
  - `app/src/main/java/com/example/ui/ResearchViewModel.kt:573–577` *(interacción con el respaldo)*
- **Código relevante verificado:**
  - `ResearchDetailScreen.kt:478–482`:
    ```kotlin
    val primaryBaseUrl = remember(record.sources) {
        record.sources.firstOrNull()?.let { src ->
            src.finalUrl?.takeIf { it.isNotBlank() } ?: src.originalUrl.takeIf { it.isNotBlank() }
        }
    }
    ```
  - `ResearchDetailScreen.kt:1105–1109`:
    ```kotlin
    is DocumentContentBlock.TableBlock -> {
        val structured = sourceTables.getOrNull(tableCursor)
            ?: remember(block.lines) { parseMarkdownTable(block.lines) }
        tableCursor++
        StructuredTableView(table = structured)
    }
    ```
- **Condición de reproducción:** (a) fuente 2+ contiene URLs relativas de imagen/enlace con dominio distinto a la fuente 1; (b) dos o más fuentes tienen tablas y existe edición manual, fusión o reordenamiento de `sources`; (c) se visualiza `development` cuando está vacío (fallback en `:483–491`).
- **Consecuencia funcional:** las URLs relativas de la fuente 2+ se resuelven contra el dominio erróneo de la fuente 1; las tablas pueden emparejarse con el `StructuredTable` equivocado; el fallback en UI omite encabezados de fuente (a diferencia de `DocumentFormatter.kt:270–276`).
- **Severidad:** **Alta** (información errónea de dominio/tabla en UI).
- **Clasificación:** **Reproducible** (`primaryBaseUrl` y ausencia de encabezados en fallback) / **Potencial** (desalineación exacta de `tableCursor`, dependiente de diferencias entre `development` y `sourceTables`).
- **Evidencia:** lectura directa de `ResearchDetailScreen.kt` y `ResearchViewModel.kt`.
- **Precisión adicional no detectada por el documento preliminar:** una vez que `startExtraction()` se ejecuta con éxito sobre la fuente 1, `record.development` queda relleno (`ResearchViewModel.kt:573–574`), por lo que ni la UI (`:484`) ni `DocumentFormatter.toMarkdown()` (`:261`) entran jamás en el bloque de respaldo multi-fuente: las fuentes 2+ quedan invisibles en la sección **3. Desarrollo**.
- **Corrección recomendada:** renderizar la sección Desarrollo mediante bloques por fuente (cada uno con su propio `extractedImages`, `extractedTables` y `baseUrl`) cuando el contenido no haya sido editado manualmente, y conservar un flag o criterio claro para ediciones manuales del usuario.

---

### H-03. Concurrencia, sobrescritura y fuga de cancelación en `extractSpecificSource()`
- **Archivo y líneas exactas:**
  - `app/src/main/java/com/example/ui/ResearchViewModel.kt:374–436, 621–636, 663–673`
  - `app/src/main/java/com/example/data/ResearchDao.kt:59–66`
- **Código relevante verificado:**
  - `ResearchViewModel.kt:375–376`: `val jobKey = "$researchId:$sourceId"`
  - `ResearchViewModel.kt:397–420`: lee `latest = repository.getById(researchId)`, mapea `latest.sources` y llama `repository.save(latest.copy(..., sources = updatedSources))`, que invoca `ResearchDao.upsertWithSources()` (`DELETE FROM sources WHERE research_id = :researchId` + `insertSources`).
  - `ResearchViewModel.kt:429–432`: `if (_activeTask.value?.researchId == researchId) { _activeTask.value = null }`
  - `ResearchViewModel.kt:664`: `extractionJobs[id]?.cancel()`
- **Condición de reproducción:** lanzar dos `extractSpecificSource()` casi a la vez, o ejecutar `extractSpecificSource()` mientras `promoteCandidateToSource()` inserta una nueva fuente, o eliminar la investigación mientras una extracción promovida sigue activa.
- **Consecuencia funcional:** pérdida silenciosa de fuentes recién promovidas o de resultados recién guardados; indicador `_activeTask` pisado o borrado prematuramente; trabajos de fuentes promovidas huérfanos tras `deleteResearch()`.
- **Severidad:** **Crítica** (pérdida silenciosa de datos del usuario en Room y estado inconsistente).
- **Clasificación:** **Potencial / Altamente reproducible** bajo concurrencia real (el patrón read-modify-delete-reinsert sin transacción/actualización puntual es un defecto demostrado en código).
- **Evidencia:** lectura directa de `ResearchViewModel.kt` y `ResearchDao.kt`.
- **Corrección recomendada:** sustituir `upsertWithSources` en actualizaciones de fuente individual por métodos DAO atómicos (`updateSourceById` / `@Transaction` con verificación de existencia del `researchId`), seguimiento de tareas por `jobKey` o cola secuencial, y cancelación por prefijo `"$id:"` en `deleteResearch()` y `cancelExtraction()`. *(Véanse además los hallazgos críticos nuevos R-02 y R-03 en la sección 4.)*

---

### H-04. Extracción incompleta de fuentes promovidas y acoplamiento mono-fuente
- **Archivo y líneas exactas:**
  - `app/src/main/java/com/example/ui/ResearchViewModel.kt:388–420, 474–619`
  - `app/src/main/java/com/example/engine/ResearchWorker.kt:29, 49, 106–110`
  - `app/src/main/java/com/example/io/DocumentFormatter.kt:30–148, 300`
- **Condición de reproducción:** promover un candidato desde Acción 04 y pulsar extraer, o invocar `startExtraction()`.
- **Consecuencia funcional:** `extractSpecificSource()` no descarga imágenes ni actualiza `summary`, `development`, `supplementaryMaterial` ni `provisionalSynthesis`. `startExtraction()` y `ResearchWorker` (además sin ningún llamador `enqueue` activo, Categoría E) solo procesan `sources.firstOrNull()`. `DocumentFormatter` solo admite una `ResearchSource` y la línea `300` imprime siempre `EXTRACTED_ONLY.label` al pie del Markdown sin distinguir si existen fuentes `UNVERIFIED` o `USER_REVIEWED`.
- **Severidad:** **Alta** (brecha funcional directa entre Acción 04 y el objetivo de investigación multi-fuente).
- **Clasificación:** **Reproducible** (comportamiento actual directo).
- **Evidencia:** lectura directa de los tres archivos.
- **Corrección recomendada:** incorporar builders multi-fuente en `DocumentFormatter` manteniendo firmas anteriores como delegados, unificar el pipeline de extracción (incluida la política `DEC-09` de imágenes) y corregir el aviso final de `toMarkdown()` para reflejar el conjunto real de estados.

---

### H-05. Controles faltantes por fuente y pérdida de procedencia académica
- **Archivo y líneas exactas:**
  - `app/src/main/java/com/example/ui/screens/ResearchDetailScreen.kt:650–712` (`SourceDetailBlock`)
  - `app/src/main/java/com/example/data/ResearchRepository.kt:171–195` (`promoteCandidateToSource`)
  - `app/src/main/java/com/example/model/AcademicDiscoveryModels.kt:23, 82` (`CandidateState.SELECTED`, `maxSourcePagesToExtract`)
- **Condición de reproducción:** abrir el detalle de cualquier fuente promovida o intentar seleccionar múltiples candidatos para extracción por lote.
- **Consecuencia funcional:** no existen botones en UI para extraer/reintentar, cancelar, eliminar una fuente individual ni marcar manualmente `VerificationStatus.USER_REVIEWED` (la app actualmente no ofrece ningún camino de UI para asignar `USER_REVIEWED`). Además, `promoteCandidateToSource()` descarta `doiNormalized`, `providers`, `authors`, `publicationYear`, `venueOrJournal` y `abstractSnippet` al instanciar `ResearchSource`.
- **Severidad:** **Media–Alta** (funcionalidad incompleta y pérdida de trazabilidad si se desvincula el candidato).
- **Clasificación:** **Reproducible**.
- **Evidencia:** lectura directa de los tres archivos.
- **Corrección recomendada:** añadir acciones individuales con área táctil `>= 48.dp` en `SourceDetailBlock`, toggle manual explícito para `USER_REVIEWED` con texto aclaratorio (*no garantiza veracidad factual*), vista de procedencia académica desde el vínculo con `academic_candidates` (según `DEC-10`) y conexión opcional de `CandidateState.SELECTED` + `maxSourcePagesToExtract`.

---

### H-06. Portabilidad `.rhub` incompleta tras Acción 04
- **Archivo y líneas exactas:** `app/src/main/java/com/example/io/RhubFormatManager.kt:192–203, 251–256, 280, 357`
- **Condición de reproducción:** exportar una investigación con candidatos académicos en `.rhub` y volver a importarla en el mismo u otro dispositivo.
- **Consecuencia funcional:** `academic_candidates` se pierde completamente porque `exportToStream()` no serializa ninguna entrada adicional y `importFromStream()` únicamente lee `manifest.json`, `sources.json`, `investigation.md` y `images/*`.
- **Severidad:** **Media–Alta** (pérdida de resultados de descubrimiento y del vínculo con fuentes promovidas al respaldar o migrar).
- **Clasificación:** **Reproducible**.
- **Evidencia:** lectura directa de `RhubFormatManager.kt`.
- **Precisión crítica no detectada por el documento preliminar:** al importar un `.rhub`, `RhubFormatManager.kt:280` genera un nuevo `researchId` y `RhubFormatManager.kt:357` genera un nuevo `UUID` para **cada `source.id`**. Por tanto, añadir `academic_candidates.json` **no basta**: es obligatorio remapear coherentemente **cuatro campos** (`id`, `researchId`, `promotedSourceId` y `possibleDuplicateOf`) para no dejar referencias huérfanas ni falsos avisos de duplicado.
- **Corrección recomendada:** diseñar `academic_candidates.json` como entrada opcional de `.rhub` v1.0 (manteniendo retrocompatibilidad con paquetes previos sin dicho archivo), con remapeo integral de IDs y respeto estricto a `MAX_ZIP_ENTRIES = 128` y `MAX_TOTAL_UNCOMPRESSED_BYTES = 25 MB`.

---

### H-07. Desfase documental en `README.md` y `docs/ARQUITECTURA.md`
- **Archivo y líneas exactas:**
  - `README.md:44, 144, 172` (declara Room `v2`, `13 suites / 89 pruebas`)
  - `docs/ARQUITECTURA.md:3, 20, 32, 55, 78, 106, 157, 168` (declara Room `v2`, `13 suites / 89 pruebas` y afirma en `:55` y `:106` que `ResearchViewModel` delega en `ResearchWorker` cuando se minimiza la app; además omite `AcademicCandidate*`, `engine/discovery/`, `DocumentImageLoader.kt`, `DocumentImageSupport.kt`, `DocumentImageBlock.kt` y `AcademicDiscoverySection.kt`).
- **Severidad:** **Baja** (deuda documental que genera confusión en auditorías y nuevos lectores).
- **Clasificación:** **Reproducible**.
- **Evidencia:** lectura directa de ambos archivos frente al código actual y a `docs/IMPLEMENTATION_REPORT_ACTION_04.md`.
- **Corrección recomendada:** sincronizar ambos archivos al cierre aprobado de Acción 05 (sujeto a `DEC-12`). **No** reescribir entradas históricas pasadas en `CHANGELOG.md`.

---

## 4. Riesgos adicionales encontrados (NO cubiertos por `ACTION_05_MULTISOURCE_PIPELINE.md`)

| ID | Severidad | Estado | Archivo y líneas | Hallazgo y consecuencia | Corrección recomendada |
| :--- | :---: | :---: | :--- | :--- | :--- |
| **R-01** | **Crítica** | Demostrado en código | `ImageAssetManager.kt:44, 99–113, 214–219` | `totalStoredBytes` se inicializa en `0L` en cada invocación y solo suma imágenes del lote actual, sin contar archivos ya existentes en `researchDir`. Llamar al gestor por cada fuente permite superar `N × 12 MB` por investigación. Además, `catch (e: Exception)` en `fetchAndStoreSingle()` (`:214`) **absorbe `CancellationException`** y el bucle `images.map` (`:46`) carece de `ensureActive()`. | Calcular primero el tamaño real existente en `researchDir` (o controlar un presupuesto global persistente/por carpeta), relanzar siempre `CancellationException` y comprobar `ensureActive()` en cada iteración. |
| **R-02** | **Crítica** | Demostrado en código | `MainActivity.kt:201, 288`; `ResearchViewModel.kt:621–636, 663–673`; `UrlExtractor.kt:214–225` | El botón **Cancelar** invoca `cancelExtraction(researchId)`, que solo busca `extractionJobs[researchId]`, por lo que **no cancela** ninguna extracción lanzada por `extractSpecificSource()` (`"$researchId:$sourceId"`). Además, `UrlExtractor.extract()` captura `CancellationException` y **devuelve** `ExtractionResult(status = CANCELLED)` en lugar de relanzarla; así, `extractSpecificSource()` continúa ejecutándose tras la cancelación y puede guardar un estado `CANCELLED` o **resucitar una investigación recién borrada** si `getById()` leyó `latest` justo antes de completarse `deleteResearch()`. | Cancelar por investigación completa (mono-URL + `"$researchId:*"` + lotes) o por `sourceId` explícito; relanzar `CancellationException` en `UrlExtractor` (o comprobar `isActive` y existencia del registro en una transacción SQLite antes de escribir). |
| **R-03** | **Alta** | Demostrado en código | `ResearchViewModel.kt:501–504, 593–609` | En `startExtraction()`, cada callback de progreso lanza un `viewModelScope.launch { repository.updateTaskState(...) }` **sin guardar referencia ni cancelar**, creando una carrera donde un tick atrasado puede devolver el estado de `COMPLETED`/`ERROR`/`CANCELLED` a `IN_PROGRESS`. En `:593–609`, el bloque `catch (_: CancellationException)` llama a `repository.save(...)` **sin `withContext(NonCancellable)`**, por lo que la escritura puede cancelarse a mitad de ejecución. | Limitar/serializar las actualizaciones de progreso dentro de un único flujo o `Job` cancelable y envolver la persistencia de cancelación en `withContext(NonCancellable)` verificando que la investigación siga existiendo. |
| **R-04** | **Alta** | Demostrado en código | `DocumentImageBlock.kt:169–180`; `DocumentImageLoader.kt:128–147, 181–223` | `DocumentImageBlock` llama automáticamente a `imageLoader.load(...)` al componerse, y `DocumentImageLoader` ejecuta `fetchRemoteImage()` si `localPath == null && remoteUrl != null`. Aunque `DEC-09` omita `ImageAssetManager` en lotes multi-fuente, **abrir o desplazar `ResearchDetailScreen` descargará imágenes por red silenciosamente**, anulando el ahorro de datos/RAM buscado para el Moto G52. Adicionalmente, `readLocalFile()` (`:181–223`) no valida confinamiento mediante `ImageAssetManager.isInsideDirectory(...)` (defensa en profundidad; hoy mitigado en importación `.rhub` por `RhubFormatManager.kt:324–333`). | Introducir una bandera/política explícita en `DocumentImageLoader` / `DocumentImageBlock` (p. ej. `allowAutoNetworkFetch` desactivado cuando aplique `DEC-09`, con botón «Cargar imagen» explícito) y añadir verificación de directorio en `readLocalFile()`. |
| **R-05** | **Alta** | Demostrado en código | `RhubFormatManager.kt:369` | A diferencia de `extractedImages[].localPath` (anulado en `:324–333` por seguridad `SEC-03`), `RhubFormatManager.kt:369` copia literalmente `localAttachmentPath = s.localAttachmentPath` desde un `.rhub` externo no confiable. | Anular (`null`) `localAttachmentPath` al importar archivos `.rhub` externos (salvo que exista entrada verificada y confinada dentro del propio ZIP). |
| **R-06** | **Alta** | Demostrado en código | `RhubFormatManager.kt:194` | `investigation.md` se exporta invocando `DocumentFormatter.toMarkdown(record)` sobre el `record` crudo, no sobre las fuentes normalizadas `packagedSources`. No filtra rutas locales (usa URLs), pero sí puede discrepar respecto a los estados de imagen degradados u omitidos registrados en `sources.json`. | Generar `investigation.md` usando los metadatos de `packagedSources` o documentar explícitamente la diferencia. |
| **R-07** | **Media** | Potencial (sin orden explícito) | `ResearchWithSources.kt:17–21`; `ResearchViewModel.kt:571, 606` | `@Relation` sobre `sources` carece de `ORDER BY`; tras `DELETE` + `INSERT` en `upsertWithSources()` o promociones, el orden de `sources` puede variar. Como `startExtraction()` reescribe `listOf(updatedSource) + latest.sources.drop(1)`, podría sobrescribir una **fuente distinta** a `firstSource`. | Sustituir por actualización dirigida por `source.id` (`updateSourceById`) y añadir ordenación determinista (p. ej. por fecha de creación o campo de orden si se justifica). |
| **R-08** | **Media** | Demostrado en código | `AcademicCandidateDao.kt:62–70, 73–96` | `promoteToSource()` solo verifica `promotedSourceId != null`, pero no rechaza candidatos en estado `DISMISSED` ni comprueba si ya existe una fuente con la misma URL en `sources`. Asimismo, `replaceUnpromotedCandidates()` solo deduplica preservados por DOI/URL, no por título normalizado + año. | Validar estado permitido y evitar URLs duplicadas en `sources` dentro de la transacción de promoción; documentar el criterio de deduplicación al re-descubrir. |
| **R-09** | **Media** | Riesgo de rendimiento (requiere prueba en Moto G52) | `AcademicDiscoverySection.kt:175–184`; `ResearchDetailScreen.kt:445–448` | Tanto candidatos visibles como bloques de fuentes se renderizan con `forEachIndexed` dentro de una `Column` contenida en un único `item {}` de `LazyColumn`, sin virtualización. Con listas amplias de fuentes o candidatos, aumenta el coste de recomposición y memoria en gama media. | Evaluar convertir los ítems a `items(...)` con `key = { it.id }` dentro del `LazyColumn` principal cuando crezcan los listados multi-fuente. |
| **R-10** | **Baja** | Deuda menor | `ResearchViewModel.kt:139–144`; `DiscoveryUiState.kt:18–23` | El `StateFlow` `researches` (pesado) sigue definido aunque `MainActivity.kt` consume `researchSummaries`. Por otro lado, `DiscoveryUiState.activeConfig` inicia con `maxSourcePagesToExtract = null` y `maxConcurrency = 2`, mientras la Acción 05 propone ejecución secuencial (`maxConcurrency = 1`) por defecto para extracciones de páginas. | Separar claramente la concurrencia de **API académica** (Crossref/OpenAlex) respecto a la de **extracción de páginas HTML**, y retirar `researches` solo si no tiene consumidores internos. |

---

## 5. Auditoría de las decisiones propuestas (`DEC-09` a `DEC-12`)

### DEC-09 — Descarga de imágenes en extracción multi-fuente
- **Opciones:** (A) Automática con límite global (`12 MB`); (B) Solo manual bajo petición por fuente o imagen; **(C) Híbrida** (manual/desactivada por defecto en lotes multi-fuente, opcional bajo demanda por fuente o interruptor explícito, respetando siempre presupuesto global en `researchDir` y bloqueando auto-descarga silenciosa en `DocumentImageLoader`).
- **Pros / contras:**
  - *(A)* mejor inmediatez visual, pero alto riesgo de gasto de datos móviles, OOM, latencia y consumo de batería en el Moto G52 (y agravado hoy por **R-01**).
  - *(B)* máximo ahorro de red/batería, aunque obliga a pasos extra incluso en fuentes individuales con diagramas relevantes.
  - *(C)* conserva la experiencia ágil para investigación manual mono-URL si se desea, y protege red/batería/RAM en lotes multi-fuente.
- **Dependencias técnicas:** requiere corregir **R-01** (presupuesto real en `researchDir`) y **R-04** (coordinar `DocumentImageLoader` con la política elegida), además de conteo de referencias al eliminar una fuente individual para no borrar archivos compartidos por la misma URL.
- **Recomendación fundada de auditoría:** **Opción C (Híbrida)** — desactivar descarga automática en lotes multi-fuente **y** coordinar `DocumentImageLoader` para impedir fetch remoto silencioso al abrir el detalle, ofreciendo acción manual explícita por fuente/imagen.
- **Qué debe decidir el propietario:** si en modo **mono-URL manual** desea conservar la descarga automática actual o unificar el modo manual en toda la app, y si desea un botón «Descargar imágenes» por fuente.

### DEC-10 — Procedencia académica y portabilidad `.rhub`
- **Opciones:** (A) Sin migración de Room (`academic_candidates.promoted_source_id` + `academic_candidates.json` opcional en `.rhub` v1.0); (B) Migración Room `v3 → v4` añadiendo columnas académicas directamente en `sources` + `.rhub` actualizado.
- **Pros / contras:**
  - *(A)* cero migración destructiva/estructural, retrocompatible con `.rhub` v1.0 existentes, menor riesgo de regresión. **Riesgo principal:** si el usuario elimina manualmente una fila de `academic_candidates`, se perdería la procedencia de la fuente promovida *(nota: actualmente `deleteDismissedByResearchId` y `deleteUnpromotedByResearchId` ya protegen las filas con `promoted_source_id IS NOT NULL`, aunque `deleteByResearchId` las borra junto con toda la investigación)*. Exige obligatoriamente el remapeo de 4 UUIDs en `RhubFormatManager` (**H-06**).
  - *(B)* procedencia autónoma dentro de `sources`, incluso sin tabla de candidatos; **contra:** introduce migración `v3 → v4`, nuevos campos en `SourceEntity`, `RhubModels` y más superficie de pruebas antes de cerrar la estabilización `v3`.
- **Recomendación fundada de auditoría:** **Opción A** (evitar migración `v3 → v4` en esta etapa), blindando la protección de candidatos con `promoted_source_id != null` y exigiendo remapeo de `id`, `researchId`, `promotedSourceId` y `possibleDuplicateOf` en `.rhub` + saneamiento de `localAttachmentPath` (**R-05**). Reevaluar `v3 → v4` únicamente si en el futuro se permite borrar candidatos promovidos sin perder su DOI/autores.
- **Qué debe decidir el propietario:** confirmar si acepta vincular la procedencia mediante `academic_candidates.promoted_source_id` (sin migración `v3 → v4`) o si prefiere desacoplar `sources` con migración `v3 → v4`.

### DEC-11 — Ejecución de cola multi-fuente y rol de `ResearchWorker`
- **Opciones:** (A) Solo coroutines en `ViewModel` (retirando/manteniendo inactivo `ResearchWorker`); (B) Todo en `ResearchWorker`; **(C) Híbrida** (extracción rápida individual interactiva en `ViewModel` con cancelación/atomicidad corregidas + `ResearchWorker` reactivado específicamente para colas/lotes multi-fuente persistentes con `maxConcurrency = 1`).
- **Pros / contras:**
  - *(A)* menor complejidad inmediata; **contra:** en el Moto G52, minimizar la app o un kill del proceso por RAM corta el lote a mitad y deja `ResearchWorker` como código muerto (Categoría E).
  - *(B)* persistencia uniforme; **contra:** mayor latencia de arranque/overhead de WorkManager para una única URL interactiva y UI de cancelación más indirecta.
  - *(C)* aprovecha la inmediatez en primer plano para una sola fuente y la resiliencia de WorkManager para lotes multi-fuente, resolviendo de paso la Categoría E documentada en `HISTORICAL_CLEANUP_AUDIT_0.3.0.0.1.md`.
- **Dependencias técnicas:** corregir previamente **R-02** y **R-03** (cancelación real, `NonCancellable`, guardas contra borrado de investigación y respeto estricto a `isStopped` en `ResearchWorker`).
- **Recomendación fundada de auditoría:** **Opción C (Híbrida)** — con `maxConcurrency = 1` en cola multi-fuente para proteger RAM/batería en Moto G52 y recuperación segura de estado en Room si el proceso se reinicia.
- **Qué debe decidir el propietario:** si autoriza reactivar `ResearchWorker` para lotes multi-fuente (Opción C) o si prefiere mantener inicialmente la cola solo en `ViewModel` (Opción A) por simplicidad.

### DEC-12 — Actualización de `README.md` y `docs/ARQUITECTURA.md`
- **Opciones:** (A) Actualizar ambos documentos al cierre aprobado de Acción 05; (B) Actualizarlos antes de implementar; (C) Dejarlos diferidos.
- **Pros / contras:**
  - *(A)* evita editar dos veces los mismos archivos y refleja tanto Acción 04 como Acción 05 con cifras reales de pruebas y estado de `ResearchWorker`.
  - *(B)* útil si el repositorio público necesita reflejar ya Room `v3` y `156 tests`.
  - *(C)* perpetúa afirmaciones incorrectas en la portada pública del repositorio (Room `v2`, `89 tests`, uso inexistente de `ResearchWorker`).
- **Recomendación fundada de auditoría:** **Opción A** (sincronización al cierre aprobado de Acción 05, incluyendo corregir las menciones inexactas a `ResearchWorker` en `docs/ARQUITECTURA.md:55, 106` y sin alterar entradas históricas de `CHANGELOG.md`).
- **Qué debe decidir el propietario:** confirmar si la sincronización de `README.md` y `docs/ARQUITECTURA.md` se realizará al cierre de Acción 05 (o antes como commit documental independiente).

---

## 6. Evaluación de arquitectura y alcance

| Regla verificada | Resultado | Observación |
| :--- | :---: | :--- |
| Sin funcionalidades fuera de alcance | **Cumple** | Mantiene fuera PDF, WebView headless, proxy HTTPS, Brave/SearXNG e IA. |
| Sin dependencias innecesarias | **Cumple** | `0` dependencias nuevas propuestas. |
| Compatibilidad `minSdk = 24` | **Cumple** | Todo se apoya en APIs/librerías ya compatibles (`room 2.7.0`, `work-runtime-ktx 2.10.0`, `okhttp 4.10.0`, `moshi 1.15.2`, `jsoup 1.18.3`). |
| Persistencia Room respetada | **Cumple** | Respeta `MIGRATION_1_2`, `MIGRATION_2_3`, `observeSummaryRows()` ligero y evita `fallbackToDestructiveMigration()`. |
| Flujo manual mono-URL intacto | **Cumple** | Preserva `NewResearchScreen` y el caso mono-fuente. |
| `.rhub` retrocompatible y seguro | **Cumple con condición** | Requiere incorporar remapeo de 4 UUIDs (**H-06**), anulación de `localAttachmentPath` (**R-05**) y consistencia de `investigation.md` (**R-06**). |
| `USER_REVIEWED` ≠ veracidad factual | **Cumple** | Exige acción manual explícita con advertencia honesta; nunca automático. |
| Ranking heurístico ≠ veracidad | **Cumple** | No equipara puntuación ni síntesis determinista con certeza factual. |
| Sin PDF / WebView headless / proxy HTTPS | **Cumple** | Explícitamente excluidos de Acción 05. |
| Límites `DEC-06` sin fijación prematura | **Cumple** | Mantiene `DiscoveryExecutionConfig` configurable y propone telemetría local para calibración real. |

### Recomendación estructural: dividir la futura implementación en 3 subunidades
Para reducir el riesgo de regresiones sobre un cambio que toca `data/`, `engine/`, `io/` y `ui/`, se recomienda ejecutar la futura Acción 05 (una vez aprobada) en tres entregas internas incrementales:
- **Subunidad 05-A (Integridad y seguridad base):** DAO atómicos por fuente, corrección de cancelación y borrado (`R-02`, `R-03`), presupuesto real y cancelación en `ImageAssetManager` (`R-01`), orden determinista (`R-07`), validaciones de promoción (`R-08`).
- **Subunidad 05-B (Pipeline, medios y UI multi-fuente):** resolución de imágenes/tablas/`baseUrl` por fuente (`H-01`, `H-02`), coordinación de `DocumentImageLoader` con `DEC-09` (`R-04`), builders multi-fuente en `DocumentFormatter` (`H-04`), controles por fuente y `USER_REVIEWED` manual (`H-05`), cola/lote (`DEC-11`).
- **Subunidad 05-C (Portabilidad `.rhub` y cierre documental):** `academic_candidates.json` opcional con remapeo de 4 UUIDs (`H-06`), saneamiento de `localAttachmentPath` (`R-05`), consistencia de `investigation.md` (`R-06`), evaluación de virtualización de listas (`R-09`) y sincronización documental (`DEC-12`).

---

## 7. Matriz de pruebas necesarias

> *Nota: ningún resultado nuevo se afirma como ejecutado en esta auditoría. La columna de estado refleja únicamente qué tipo de validación se requiere al implementar la Acción 05.*

| Escenario | Automatizada (JVM / Robolectric) | Instrumentada (Emulador) | Física (Moto G52) | Objetivo verificable |
| :--- | :---: | :---: | :---: | :--- |
| 1. Colisión `rhub-img:img_1` en 2 fuentes | **Obligatoria** | Recomendada | **Obligatoria** | Fuente 1 y 2 renderizan y exportan a `.md` cada una su propia imagen; no se cruzan URLs ni miniaturas. |
| 2. Imágenes idénticas (misma URL) en 2 fuentes | **Obligatoria** | — | Recomendada | Al borrar fuente 1, el archivo compartido en disco **no** se borra mientras fuente 2 siga referenciándolo. |
| 3. Presupuesto global `ImageAssetManager` entre fuentes | **Obligatoria** | — | Recomendada | 2+ llamadas consecutivas respetan `12 MB` totales sobre `researchDir` y cancelan limpiamente ante `CancellationException`. |
| 4. Política `DEC-09` + `DocumentImageLoader` | **Obligatoria** | Recomendada | **Obligatoria** | En modo manual/lote no se disparan descargas remotas silenciosas al abrir o desplazar `ResearchDetailScreen`. |
| 5. Tablas y `baseUrl` distintos por fuente | **Obligatoria** | Recomendada | **Obligatoria** | `StructuredTable` y enlaces relativos de fuente 2+ se resuelven contra su propio dominio y no se cruzan. |
| 6. Concurrencia y promoción simultánea | **Obligatoria** | — | — | Dos `extractSpecificSource()` simultáneas o una junto a `promoteCandidateToSource()` no pierden fuentes ni revierten datos. |
| 7. Cancelación total y borrado en curso | **Obligatoria** | Recomendada | **Obligatoria** | `cancelExtraction` detiene `"$researchId:$sourceId"`; `deleteResearch` cancela todo y no resucita el registro; progreso anidado no revierte estado terminal. |
| 8. Cola/lote `SELECTED` con fallo parcial | **Obligatoria** | — | **Obligatoria** | Respeta `maxSourcePagesToExtract`, `403`/`TIMEOUT`/`JS_REQUIRED`/PDF no detienen el resto; `WorkManager` (`DEC-11`) resiste minimización. |
| 9. Controles individuales y `USER_REVIEWED` manual | **Obligatoria** | Recomendada | **Obligatoria** | Botones de extraer/reintentar/cancelar/eliminar/revisar cumplen `>= 48.dp`; nunca se promueve automáticamente a `USER_REVIEWED`. |
| 10. Roundtrip `.rhub` + candidatos + seguridad | **Obligatoria** | — | Recomendada | Remapeo correcto de `id`, `researchId`, `promotedSourceId` y `possibleDuplicateOf`; retrocompatibilidad con `.rhub` v1.0 sin candidatos; `localAttachmentPath` anulado; `investigation.md` coherente. |
| 11. Regresión de flujo manual mono-URL | **Obligatoria** | — | **Obligatoria** | Crear investigación con 1 URL, extraer, editar, exportar y reimportar mantiene el comportamiento existente sin regresiones. |
| 12. Rendimiento, scroll, batería y datos (`DEC-06` / `DEC-08`) | — | — | **Obligatoria** | RAM pico, fluidez de scroll con ≥3 fuentes y candidatos, consumo de red/batería y tasa real de `EXTRACTED` / `JS_REQUIRED` / `application/pdf`. |

---

## 8. Correcciones documentales recomendadas

*(No aplicadas en esta auditoría; se recomienda incorporarlas a `docs/ACTION_05_MULTISOURCE_PIPELINE.md` antes de aprobar su implementación, y aplicar las de `README.md`/`docs/ARQUITECTURA.md` según `DEC-12`.)*

### 8.1. En `docs/ACTION_05_MULTISOURCE_PIPELINE.md`
1. **Aclarar almacenamiento en disco de imágenes (`H-01`):** especificar que `ImageAssetManager.kt:196` usa SHA-256 de URL (no `img_1`), por lo que no hay sobrescritura entre URLs distintas, pero sí compartición de archivo cuando dos fuentes repiten URL (exige borrado seguro/conteo de referencias).
2. **Incorporar los hallazgos R-01 a R-06 como criterios de aceptación obligatorios:**
   - Presupuesto global en `researchDir` y propagación de `CancellationException` en `ImageAssetManager`.
   - Corrección de `cancelExtraction` (`"$researchId:$sourceId"`), relanzado de `CancellationException` en `UrlExtractor` y guarda anti-resurrección tras `deleteResearch`.
   - Serialización de ticks de progreso y `withContext(NonCancellable)` en `ResearchViewModel`.
   - Coordinación explícita entre `DEC-09` y `DocumentImageLoader` (evitar auto-fetch silencioso) + chequeo `isInsideDirectory` en `readLocalFile()`.
   - Anulación de `source.localAttachmentPath` al importar `.rhub` y consistencia de `investigation.md`.
   - Remapeo de los **4 UUIDs** (`id`, `researchId`, `promotedSourceId`, `possibleDuplicateOf`) en `academic_candidates.json`.
3. **Añadir detalle sobre orden determinista de `sources` (`R-07`) y validaciones en `AcademicCandidateDao` (`R-08`).**
4. **Separar `maxConcurrency` de descubrimiento académico vs. extracción HTML (`R-10`).**
5. **Reestructurar el plan en las subunidades incrementales `05-A`, `05-B` y `05-C`** para contener el riesgo de regresión.
6. **Añadir los criterios de prueba física para imágenes compartidas y auto-descarga de `DocumentImageLoader`.**
7. **Corregir la precisión en H-02:** dejar constancia de que cuando `record.development` ya contiene texto (tras una extracción mono-URL), el bloque de respaldo multi-fuente nunca se ejecuta ni en UI ni en `toMarkdown()`.

### 8.2. En `README.md` y `docs/ARQUITECTURA.md` *(cuando se apruebe `DEC-12`)*
- Actualizar referencias de `Room v2` a `Room v3` (`MIGRATION_2_3`, `academic_candidates`).
- Actualizar conteo de pruebas (`13 suites / 89 tests` → conteo real vigente tras pruebas aprobadas; actualmente `24 suites / 156 tests` según `docs/IMPLEMENTATION_REPORT_ACTION_04.md`).
- Corregir `docs/ARQUITECTURA.md:55` y `:106` para reflejar el estado real de `ResearchWorker` (actualmente inactivo en Categoría E hasta que se decida `DEC-11`) e incluir `engine/discovery/`, `DocumentImageLoader.kt`, `DocumentImageSupport.kt`, `DocumentImageBlock.kt` y `AcademicDiscoverySection.kt`.
- **Conservar intactas** las entradas históricas de `CHANGELOG.md`.

---

## 9. Dictamen final

**Dictamen:** **`APROBADA CON CORRECCIONES DOCUMENTALES`**

**Justificación técnica:**
- La elección de la Acción 05 (*Integridad y consolidación del pipeline multi-fuente*) es **acertada y prioritaria** frente a cualquier otra alternativa técnica (`PDF`, `WebView headless`, `proxy HTTPS` o síntesis avanzada), no añade dependencias, respeta `minSdk = 24` y mantiene intactos los principios de rigor epistémico del proyecto.
- No se requiere un rediseño arquitectónico completo (no se selecciona `REQUIERE REDISEÑO`), porque los módulos existentes (`Room`, `UrlExtractor`, `ImageAssetManager`, `DocumentFormatter`, `RhubFormatManager`, `ResearchWorker`) son adecuados como base.
- Sin embargo, **no debe otorgarse todavía `APROBADA PARA IMPLEMENTACIÓN`**, porque la propuesta preliminar omite defectos críticos demostrados en código (`R-01`..`R-06`), subestima el remapeo de UUIDs en `.rhub` (`H-06`), no coordina `DocumentImageLoader` con `DEC-09` (`R-04`) y no ha dividido el alcance en subunidades incrementales (`05-A` / `05-B` / `05-C`).

---

## 10. Pendientes y decisiones del propietario

Antes de autorizar el inicio de la implementación de la Acción 05, el propietario debe resolver explícitamente:

1. **Correcciones documentales:** confirmar si autoriza actualizar `docs/ACTION_05_MULTISOURCE_PIPELINE.md` con los puntos de la sección 8.1 (incluida la división en `05-A`, `05-B` y `05-C`).
2. **`DEC-09` (Imágenes):** elegir entre automática con límite global (`12 MB`), manual en toda la app o **híbrida** recomendada (manual por defecto en lotes multi-fuente + bloqueo de auto-descarga silenciosa en `DocumentImageLoader`).
3. **`DEC-10` (Procedencia académica y `.rhub`):** elegir entre **mantener Room `v3`** con `academic_candidates.json` opcional en `.rhub` y remapeo de 4 UUIDs (recomendado) o autorizar migración Room `v3 → v4`.
4. **`DEC-11` (`ResearchWorker`):** elegir entre **híbrida** recomendada (reactivar `ResearchWorker` para lotes multi-fuente persistentes con `maxConcurrency = 1`) o mantener todo en coroutines de `ViewModel`.
5. **`DEC-12` (Documentación general):** confirmar si `README.md` y `docs/ARQUITECTURA.md` se actualizan al cierre aprobado de Acción 05 (o antes en un cambio documental separado).
6. **Validaciones físicas heredadas de Acción 04:** confirmar si se ejecutarán primero en el **Moto G52** (junto con clave real de OpenAlex y prueba de Keystore) o si se autoriza iniciar la subunidad `05-A` en paralelo.
7. **Fuera de alcance vigente (no iniciar):** extracción de PDF, evaluación/prototipo `DEC-08` (WebView headless), proxy HTTPS (`DEC-04`), actualización `jsoup` (`SEC-06`), separación de jobs CI, `gitleaks` sobre historial Git remoto, archivo `LICENSE`, captura de `cppreference` (`HTTP 403`) y advertencia menor de `ImageVisualization0312Test.kt:59`.
