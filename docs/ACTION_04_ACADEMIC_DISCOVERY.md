# ACCIÓN 04 — Descubrimiento de fuentes académicas

**Estado:** Documentada — pendiente de revisión y autorización de implementación por el propietario  
**Rama prevista:** `0.3.1.x`  
**Versión base inspeccionada:** `0.3.0.0.1` (`versionCode = 13`, `FULL_VERSION = 0.3.0.0.1.0.2026`, `IS_BETA_CHANNEL = true`)  
**Identificador de aplicación:** `com.aistudio.researchhub.bhxkrn`  
**Fecha de elaboración:** `2026-12-26`  
**Documento previo relacionado:** `docs/RESEARCH_ACTION_03_WEB_SEARCH.md`

---

## Decisiones del propietario que rigen esta acción

| ID | Decisión aprobada | Aplicación estricta en la Acción 04 |
| :--- | :--- | :--- |
| **DEC-04** | **A.** Sin backend inicialmente, con arquitectura preparada para incorporar un proxy HTTPS propio en el futuro. | Los adaptadores se ejecutarán en el cliente Android detrás de una interfaz desacoplada (`AcademicSearchProvider`) sin acoplar dominio ni UI al transporte directo. No se crea servidor en esta acción. |
| **DEC-05** | **B.** Utilizar exclusivamente **Crossref** y **OpenAlex**. | No se incorporan Brave Search, SearXNG ni otros proveedores. |
| **Alcance** | **B.** Búsqueda académica únicamente. | Sin búsqueda web general ni motores comerciales en esta etapa. |
| **DEC-06** | **C.** Límites pendientes de definir hasta realizar pruebas de rendimiento. | No se fijan límites arbitrarios de consultas, páginas, tiempo o bytes como valores definitivos; todos deberán modelarse como parámetros configurables sujetos a calibración tras pruebas empíricas. |
| **DEC-07** | **A.** Tabla independiente para candidatos y migración Room `v2 -> v3` no destructiva. | Se separa el almacenamiento de resultados candidatos del almacenamiento de fuentes extraídas (`sources`), preservando intactos los datos existentes. |
| **DEC-08** | **A.** Se permite evaluar WebView headless durante la rama `0.3.1.x`, sin asumir que su implementación ya está aprobada. | La Acción 04 **no implementa** WebView headless; solo deja constancia de que puede evaluarse en una etapa posterior si se justifica y se aprueba explícitamente. |

---

## 1. Resultado esperado

Incorporar en Research Hub un módulo de **descubrimiento de fuentes académicas** complementario a la investigación manual por URL (sin sustituirla ni alterar su comportamiento actual), capaz de:

1. Ejecutar consultas académicas únicamente contra **Crossref** y **OpenAlex** tras obtener **consentimiento explícito** del usuario antes de enviar texto de búsqueda a servicios externos.
2. Permitir el uso opcional de una **API key propia del usuario** para OpenAlex, protegida localmente y nunca incrustada en el APK ni en el repositorio.
3. Procesar cada respuesta externa mediante un pipeline estructurado de **validación, normalización, deduplicación y clasificación transparente** antes de permitir que cualquier candidato se convierta en una fuente de investigación.
4. Persistir los resultados descubiertos en una **tabla independiente de candidatos** mediante una migración Room **`v2 -> v3` no destructiva**, manteniendo intactas las investigaciones y fuentes ya existentes y preservando la ligereza de `ResearchDao.observeSummaryRows()`.
5. Distinguir de forma inequívoca (en modelo de datos y en interfaz) entre:
   - **Candidato descubierto:** metadatos reportados por Crossref u OpenAlex (no extraído ni verificado).
   - **Fuente extraída (`EXTRACTED_ONLY`):** página descargada realmente mediante `UrlExtractor` (sujeta a sus límites y advertencias).
   - **Fuente revisada/verificada (`USER_REVIEWED`):** solo por acción explícita del usuario; nunca de forma automática.
6. Presentar cualquier **puntuación de relevancia** únicamente como ayuda de ordenación basada en criterios transparentes de coincidencia/metadatos, **nunca como medida de veracidad o fiabilidad factual**.
7. Gestionar con claridad errores de red, cuotas (`HTTP 429` / `Retry-After`), respuestas parciales por proveedor y cancelaciones, permitiendo continuar con resultados de otro proveedor disponible cuando uno falle.
8. Mantener el diseño **preparado para un futuro proxy HTTPS propio (`DEC-04`)** mediante una capa de abstracción de proveedores que permita cambiar el transporte sin reescribir dominio, persistencia ni interfaz.

**Fuera del resultado esperado de esta acción:** búsqueda web general, Brave Search, SearXNG, creación de backend propio, extracción automática masiva de PDFs, implementación de WebView headless y cualquier cambio de versión, firma o publicación de releases.

---

## 2. Investigación y fundamento técnico

En este apartado se separan explícitamente **hechos comprobados**, **evidencias experimentales previas**, **limitaciones actuales** y **propuestas técnicas**.

### 2.1. Hechos comprobados en el repositorio actual
- **Orquestación mono-fuente (`app/src/main/java/com/example/engine/ResearchWorker.kt`):**
  - La línea `29` obtiene únicamente `record.sources.firstOrNull()`.
  - Las líneas `49` y `106` recomponen `listOf(updatedSource) + record.sources.drop(1)`, y las líneas `107–110` actualizan `summary`, `development` y `provisionalSynthesis` a partir de esa única fuente.
- **Creación acoplada a URL única (`app/src/main/java/com/example/data/ResearchRepository.kt`):**
  - `createInitialRecord(queryDescription, expectedResults, url)` (líneas `78–130`) solo admite `0` o `1` URL inicial.
- **Esquema de persistencia (`app/src/main/java/com/example/data/`):**
  - `ResearchDatabase.kt`: base `research_hub.db`, `version = 2`, `exportSchema = false`, migración explícita no destructiva `MIGRATION_1_2` y sin `fallbackToDestructiveMigration()`.
  - `SourceEntity.kt`: ya define relación `1:N` mediante clave foránea `research_id` → `researches.id` (`ON DELETE CASCADE`) e índice `research_id`, pero **no contiene metadatos para representar candidatos descubiertos** (proveedor, consulta origen, DOI, autores, año, abstract/snippet, puntaje de relevancia, estado de candidato o trazabilidad de deduplicación).
  - `ResearchDao.kt`: dispone de `observeSummaryRows()` (proyección ligera para listados) y `upsertWithSources(...)` transaccional.
- **Modelos de dominio (`app/src/main/java/com/example/model/ResearchModels.kt`):**
  - Ya existen `ResearchStatus`, `SourceInputType`, `SourceExtractionStatus` y `VerificationStatus` (`EXTRACTED_ONLY`, `UNVERIFIED`, `USER_REVIEWED`).
  - `ResearchSummary` no expone contenido pesado ni permite conversión inversa a `ResearchRecord`.
- **Pipeline de red y seguridad reutilizable (`app/src/main/java/com/example/engine/`):**
  - `NetworkSecurityGuard.kt`: ofrece `validateExternalUrl`, `hasBlockedReason`, `isBlockedHostname`, `isBlockedAddress`, `SafeDns`, `SafeRedirectInterceptor` y `findHttpsToHttpDowngrade`, bloqueando loopback, rangos privados RFC 1918, CGNAT, link-local/metadatos cloud, IPv6 ULA/documentación/transición (`::/96`, `64:ff9b:1::/48`, `2001:db8::/32`), validación de IPv4 embebida (`::ffff:0:0/96`, `64:ff9b::/96`, `2002::/16`, `2001::/32`), identificadores de zona `%` y credenciales embebidas en URL.
  - `UrlValidator.kt`: valida URLs retornando `UrlValidationResult.Valid` / `Invalid` apoyándose en `NetworkSecurityGuard.hasBlockedReason`.
  - `UrlExtractor.kt`: descarga con OkHttp protegido (`SafeDns` + `SafeRedirectInterceptor`), `MAX_DOWNLOAD_BYTES = 2 * 1024 * 1024` (2 MB), `AppInfo.MAX_EXTRACTED_TEXT_CHARS = 50_000`, timeouts de `15 s` conexión / `20 s` lectura / `30 s` llamada, cancelación cooperativa (`suspendCancellableCoroutine` + `call.cancel()`), advertencias de downgrade HTTPS→HTTP y rechazo de MIME no textual (`EMPTY_CONTENT`).
- **Configuración de seguridad y backups (`app/src/main/res/xml/`):**
  - `network_security_config.xml`: exige HTTPS (`cleartextTrafficPermitted="false"`) para dominios de GitHub y mantiene `cleartextTrafficPermitted="true"` en `<base-config>` únicamente para URLs HTTP introducidas manualmente.
  - `backup_rules.xml` y `data_extraction_rules.xml`: actualmente excluyen solo `sharedpref/research_hub_secure_token.xml`.
  - `updater/SecureTokenStore.kt`: conserva únicamente detección y limpieza de credenciales heredadas de GitHub (`hasToken()` / `clearToken()`); actualmente la app no almacena ninguna clave API.
- **Convenciones de prueba existentes (`app/src/test/java/com/example/`):**
  - Existen **19 archivos `.kt` de prueba** en el directorio de tests JVM/Robolectric (nota documental: `docs/ARQUITECTURA.md` mantiene una cifra antigua de 13 suites).
  - `ResearchHubPersistenceTest.kt` demuestra el patrón local de prueba de migración Room en Robolectric (`@Config(sdk = [36])`) creando un archivo SQLite real de versión previa y validando la migración.

### 2.2. Evidencias previas sobre proveedores (de Acción 03, `2026-12-26`)
- **Crossref REST API (información de proveedor + resultado experimental previo):**
  - Gratuito en *Public Pool* y *Polite Pool* (`mailto=` o `User-Agent` de contacto).
  - En la prueba aislada de Acción 03 (5 consultas, `rows=5`), respondió **5/5 `HTTP 200 OK`**, `25/25` registros con DOI y URL, `7/25` (`28 %`) con abstract, tamaño medio `4.854 B` y latencia entre `2.304 ms` y `11.763 ms` (mediana `3.654 ms`).
- **OpenAlex (información de proveedor + resultado experimental previo):**
  - Según documentación de 2026 consultada en Acción 03, el antiguo *Polite Pool* por `mailto=` fue retirado y sustituido por presupuesto diario USD (`$0,10/día` sin clave; `$1,00/día` con API key gratuita por correo electrónico).
  - En la prueba aislada de Acción 03, las 5 consultas **sin clave** devolvieron **`HTTP 429 Too Many Requests`** (`x-ratelimit-limit-usd: 0.1`, `x-ratelimit-remaining-usd: 0`, `retry-after: 27422`). **Limitación importante:** este resultado refleja agotamiento de cuota compartida en el entorno evaluado en ese momento; **no demuestra indisponibilidad permanente** de OpenAlex ni invalida su uso con una API key propia o bajo cuota disponible.

### 2.3. Limitaciones actuales a tener en cuenta
- **Sin extracción de PDFs ni ejecución JavaScript:** `UrlExtractor` solo extrae HTML y texto plano/markdown hasta `2 MB` por descarga; muchos enlaces devueltos por Crossref u OpenAlex pueden apuntar a PDFs, muros de pago, redirecciones DOI o SPAs que requieren JS.
- **Sin telemetría en dispositivo físico (Moto G52):** no hay mediciones reales de RAM pico, CPU, temperatura, latencia móvil ni consumo de batería en este entorno; por eso `DEC-06` permanece abierto hasta ejecutar pruebas de rendimiento.
- **Sin prueba previa de deduplicación cruzada real:** en Acción 03 no se observaron duplicados reales entre Crossref y OpenAlex porque OpenAlex devolvió `429`. La lógica de deduplicación debe verificarse primero con fixtures realistas y posteriormente con respuestas reales cuando haya cuota disponible.
- **Dependencia de Jsoup (`SEC-06` diferido):** `jsoup = 1.18.3` se mantiene sin cambios según el cierre de Acción 02.

### 2.4. Propuestas técnicas (a implementar solo si se aprueba la Acción 04)
- Introducir un contrato desacoplado de proveedor (`AcademicSearchProvider`) preparado para apuntar tanto a las APIs directas de Crossref/OpenAlex (`DEC-04`: sin backend inicial) como a un futuro proxy HTTPS propio.
- Usar **Android Keystore (AES-GCM)** y un archivo `SharedPreferences` dedicado excluido de `backup_rules.xml` y `data_extraction_rules.xml` si el usuario decide configurar una API key propia de OpenAlex (patrón ya conocido en el repo y sin nuevas dependencias).
- Añadir `<domain-config cleartextTrafficPermitted="false">` para `api.crossref.org` y `api.openalex.org` en `network_security_config.xml`.
- Mantener la evaluación de **WebView headless (`DEC-08`)** fuera de esta implementación; únicamente documentar los puntos donde podría medirse la incidencia de páginas `JS_REQUIRED` durante pruebas reales en `0.3.1.x`.

---

## 3. Alcance de la implementación

### 3.1. Componentes incluidos en el alcance (solo académicos)
1. **Capa de contratos y transporte (`engine/discovery/` o paquete equivalente):**
   - `AcademicSearchProvider`: interfaz común que devuelve un resultado sellado (`Success`, `RateLimited(retryAfterSeconds)`, `AuthError`, `NetworkError`, `Cancelled`, `InvalidQuery`) y metadatos de cuota observados.
   - `CrossrefSearchProvider`: cliente HTTPS directo a Crossref con `OkHttp` + `Moshi`, lectura acotada en streaming, soporte de `User-Agent` identificativo/Polite Pool opcional (sin datos personales no consentidos) e interpretación de cabeceras `x-rate-limit-*` y `Retry-After`.
   - `OpenAlexSearchProvider`: cliente HTTPS directo a OpenAlex con `OkHttp` + `Moshi`, soporte para operación sin clave y con **API key propia opcional** del usuario, lectura de cabeceras `x-ratelimit-*` y `Retry-After`, y degradación limpia ante `429`/`401`/`403`.
   - Preparación para `DEC-04` (proxy futuro): inyección de `endpointConfig` / implementación intercambiable de `AcademicSearchProvider` para que un proxy HTTPS futuro no afecte dominio, persistencia ni UI.
2. **Pipeline de procesamiento de candidatos:**
   - **Validación:** validar URLs y esquemas con `UrlValidator` + `NetworkSecurityGuard` antes de persistirlas como candidatos seleccionables o intentar cualquier descarga.
   - **Normalización:** limpiar parámetros de seguimiento habituales (`utm_*`, fragmentos), normalizar DOI (minúsculas, sin prefijos `https://doi.org/` o `doi:`) y normalizar título/autores/año.
   - **Deduplicación:** agrupar coincidencias por orden de precisión: (1) DOI normalizado exacto, (2) URL canónica idéntica tras normalización, (3) similitud normalizada de título + año cuando falte DOI. Conservar trazabilidad de qué proveedor(es) reportaron cada candidato y fusionar metadatos complementarios (p. ej., abstract de un proveedor + URL/DOI de otro) sin pérdida silenciosa.
   - **Clasificación transparente:** calcular una **puntuación de relevancia** determinista y explicable (coincidencia de términos con título/abstract, presencia de DOI, presencia de abstract, diversidad de fuente) junto con la lista de factores aplicados. Prohibido etiquetarla o tratarla como veracidad, calidad científica probada o verificación factual.
3. **Control de ejecución, consentimiento y parámetros pendientes (`DEC-06`):**
   - `DiscoveryExecutionConfig`: estructura de parámetros **configurables** (máximo de consultas por sesión, máximo de candidatos por proveedor/sesión, máximo de promociones/extracciones en lote, tiempo máximo de sesión, presupuesto de bytes descargados, concurrencia). **No se fijan valores definitivos arbitrarios** en esta documentación: quedarán pendientes de calibración tras las pruebas de rendimiento exigidas por `DEC-06`.
   - Orquestador en `WorkManager` / coroutines con progreso por proveedor, respeto a `Retry-After` (sin bucles agresivos), soporte de cancelación cooperativa (`isStopped` / `call.cancel()`) y preservación de resultados parciales cuando falle un proveedor.
   - Puerta de **consentimiento explícito** antes de enviar la consulta a Crossref y/o OpenAlex, indicando claramente qué proveedores recibirán el texto de búsqueda y si se usará una clave propia de OpenAlex.
4. **Persistencia independiente y migración Room `v2 -> v3` (`DEC-07`):**
   - Nueva entidad/tabla independiente `academic_candidates` (con clave foránea `research_id` → `researches.id`, `ON DELETE CASCADE`, índice en `research_id` y restricciones/índices útiles para deduplicación por `research_id` + `canonical_doi` / `canonical_url`).
   - Campos mínimos propuestos para `academic_candidates`: `id`, `research_id`, `providers_json` (o origen multi-proveedor), `query_origin`, `title`, `authors_json`, `publication_year`, `venue_or_journal`, `doi_raw`, `doi_normalized`, `candidate_url`, `canonical_url`, `abstract_snippet`, `relevance_score`, `relevance_factors_json`, `candidate_state` (`DISCOVERED`, `SELECTED`, `DISMISSED`, `PROMOTED_TO_SOURCE`), `promoted_source_id` (nullable), `discovered_at`.
   - Migración explícita no destructiva **`MIGRATION_2_3`** en `ResearchDatabase` (`version = 3`), sin `fallbackToDestructiveMigration()`, preservando íntegramente `researches`, `sources` y todos sus diagnósticos/referencias.
   - Operación explícita de **promoción** de candidato → `SourceEntity` (`ResearchSource` con `verificationStatus = UNVERIFIED` o `EXTRACTED_ONLY` solo tras extracción real con `UrlExtractor`), actualizando `promoted_source_id` y `candidate_state = PROMOTED_TO_SOURCE` de forma transaccional.
   - Evolución acotada de `ResearchWorker` (o nuevo `DiscoveryWorker` independiente para no alterar el flujo mono-URL existente) para soportar extracción de múltiples fuentes seleccionadas respetando `DiscoveryExecutionConfig`, manteniendo intacto el flujo manual de una sola URL.
5. **Seguridad y almacenamiento opcional de API key de OpenAlex:**
   - Almacén dedicado (`OpenAlexKeyStore`) cifrado con **Android Keystore (AES-GCM)**, opcional (vacío por defecto), editable y eliminable desde Ajustes.
   - Exclusión explícita del nuevo archivo de preferencias en `res/xml/backup_rules.xml` y `res/xml/data_extraction_rules.xml`.
   - Extensión de `res/xml/network_security_config.xml` para forzar HTTPS en `api.crossref.org` y `api.openalex.org`.
   - Nunca imprimir la API key ni cabeceras sensibles en logs, diagnósticos, exportaciones `.rhub` ni mensajes de error.
6. **Interfaz mínima necesaria (sin rediseño global):**
   - Diálogo/paso de consentimiento antes de lanzar búsqueda académica (mostrando proveedores activos: Crossref y/o OpenAlex).
   - Vista de candidatos descubiertos dentro del detalle o flujo de investigación con estado explícito (*"Candidato descubierto — no extraído ni verificado"*), origen (Crossref/OpenAlex), criterios de ordenación, acciones de descartar/promover y aviso cuando falten resultados por `429`/error.
   - Campo opcional en `SettingsScreen` para configurar/eliminar la API key propia de OpenAlex (aclarando que no se envía a terceros distintos de OpenAlex).

### 3.2. Exclusiones estrictas
- No se implementa búsqueda web general, Brave Search ni SearXNG.
- No se crea ni despliega ningún backend o proxy propio en esta acción.
- No se implementa WebView headless (`DEC-08` permite únicamente evaluarlo en `0.3.1.x`, no asumir su aprobación).
- No se modifica `versionName`, `versionCode`, `FULL_VERSION`, `applicationId` ni `signingConfigs`.
- No se modifica el roadmap original ni se crean tags/releases.
- No se añaden claves de API en código, `BuildConfig`, `.env` versionado ni recursos.
- No se cambia `jsoup` (`SEC-06` sigue diferido).
- No se implementan extractores de PDF ni contraste factual automático en esta acción.

---

## 4. Requisitos previos y dependencias

### 4.1. Requisitos previos
1. Revisión y aprobación explícita del propietario de esta documentación de Acción 04 antes de iniciar cualquier cambio de código.
2. Conservación intacta de la línea base verificada tras Acción 02 (`0.3.0.0.1`, `versionCode = 13`, `MIGRATION_1_2` vigente, `NetworkSecurityGuard` endurecido, firma actual conservada).
3. Definición del mecanismo de configuración temporal para las pruebas de rendimiento de **`DEC-06`** (los valores usados en pruebas serán parámetros experimentales, no límites definitivos de producto).
4. Acceso a conectividad controlada o fixtures JSON reales/anonimizados de Crossref y OpenAlex para pruebas automatizadas reproducibles (los tests unitarios/integración no deben depender de internet vivo para pasar en CI).

### 4.2. Dependencias (verificadas en `gradle/libs.versions.toml` y `app/build.gradle.kts`)
No se requiere **ninguna dependencia de producción nueva**: se reutilizan las ya configuradas en el proyecto:

| Dependencia existente | Versión verificada | Uso en Acción 04 |
| :--- | :---: | :--- |
| `androidx-room-runtime` / `ktx` / `compiler` (KSP) | `2.7.0` | Tabla `academic_candidates`, DAO y `MIGRATION_2_3`. |
| `androidx-work-runtime-ktx` | `2.10.0` | Ejecución en segundo plano cancelable y con progreso. |
| `okhttp` | `4.10.0` | Clientes HTTP para Crossref/OpenAlex con `SafeDns` y `SafeRedirectInterceptor`. |
| `moshi-kotlin` / `moshi-kotlin-codegen` (KSP) | `1.15.2` | Parseo JSON tipado de respuestas Crossref/OpenAlex y metadatos JSON locales. |
| `kotlinx-coroutines-android` / `core` | `1.10.2` | Concurrencia estructurada y cancelación cooperativa. |
| `jsoup` | `1.18.3` | Reutilizado indirectamente por `UrlExtractor` al promover/extraer URLs HTML. |
| Android Keystore (`android.security.keystore`) | SDK nativo (`minSdk = 24`) | Cifrado AES-GCM opcional para API key propia de OpenAlex. |

**Dependencias de prueba existentes:** `junit` (`4.13.2`), `robolectric` (`4.16.1`), `kotlinx-coroutines-test` (`1.10.2`), `androidx-core` (`1.6.1`).
- *Nota:* No se prevé añadir `mockwebserver` ni librerías adicionales salvo necesidad justificada durante implementación; si llegara a proponerse cualquier dependencia nueva, deberá validarse primero con `dependency-advisor`.

---

## 5. Procedimiento de implementación

Secuencia incremental recomendada (solo ejecutable tras aprobación del propietario):

1. **Contratos y modelos de dominio (`model/` y `engine/discovery/`):**
   - Definir modelos de candidato académico (`AcademicCandidate`, `CandidateState`, `RelevanceFactor`, `AcademicProviderId`: `CROSSREF`, `OPENALEX`) y `DiscoveryExecutionConfig` (parámetros configurables sin valores definitivos hardcodeados por `DEC-06`).
   - Definir `AcademicSearchProvider`, `AcademicSearchRequest`, `AcademicSearchOutcome` (incluyendo `RateLimited(retryAfterSeconds)` y metadatos de cuota) y la abstracción de endpoint que prepare la migración futura a proxy HTTPS (`DEC-04`).
2. **Validación, normalización, deduplicación y clasificación:**
   - Implementar `CandidateNormalizer` (DOI, URL canónica reutilizando `UrlValidator`/`NetworkSecurityGuard`, título/autores/año).
   - Implementar `CandidateDeduplicator` (orden DOI → URL canónica → título+año, conservando todos los proveedores de origen y fusionando metadatos faltantes).
   - Implementar `CandidateRanker` con factores explícitos y trazables, documentando que la puntuación **no** representa veracidad.
3. **Adaptadores de proveedores (`CrossrefSearchProvider` y `OpenAlexSearchProvider`):**
   - Construir clientes `OkHttp` con `NetworkSecurityGuard.SafeDns`, `SafeRedirectInterceptor`, prohibición de HTTP en APIs académicas y lectura acotada en streaming (reutilizando el patrón de `UrlExtractor`/`GitHubUpdateClient`).
   - Mapear respuestas JSON con `Moshi`, cabeceras `x-rate-limit-*` y `Retry-After`, y errores tipados sin exponer claves ni cabeceras sensibles.
   - Implementar `OpenAlexKeyStore` (Android Keystore AES-GCM, opcional) y actualizar `backup_rules.xml`, `data_extraction_rules.xml` y `network_security_config.xml`.
4. **Persistencia Room `v2 -> v3` (`data/`):**
   - Crear `AcademicCandidateEntity` y `AcademicCandidateDao` (consultas por `research_id`, actualización de estado, promoción transaccional y purga selectiva de candidatos descartados).
   - Incrementar `ResearchDatabase` a `version = 3` y añadir `MIGRATION_2_3` no destructiva (manteniendo `MIGRATION_1_2` y sin `fallbackToDestructiveMigration()`).
   - Exponer operaciones de descubrimiento y promoción en `ResearchRepository`, garantizando que `observeSummaryRows()` no cargue textos pesados ni candidatos descartados.
5. **Orquestación, consentimiento y promoción multi-fuente:**
   - Implementar el coordinador/worker de descubrimiento en segundo plano que consulte los proveedores habilitados, aplique `DiscoveryExecutionConfig`, respete `Retry-After` sin bucles agresivos, gestione cancelación y persista resultados parciales.
   - Mantener intacta la ruta actual de `ResearchWorker` para extracción manual mono-URL; incorporar la promoción controlada candidato → `SourceEntity` (sin marcar nunca como `USER_REVIEWED` automáticamente) y soporte multi-fuente acotado cuando el usuario solicite extraer varias fuentes seleccionadas.
6. **Integración de UI mínima:**
   - Añadir confirmación de consentimiento explícito antes de consultar Crossref/OpenAlex.
   - Mostrar candidatos con estado, proveedor(es), DOI/URL, abstract (si existe), factores de relevancia y advertencias de cuota/error parcial.
   - Añadir configuración opcional (guardar/borrar/estado) de API key de OpenAlex en `SettingsScreen`.
7. **Pruebas y documentación técnica posterior:**
   - Escribir suites JVM/Robolectric cubriendo migración `v2 -> v3`, integridad referencial, deduplicación, clasificación, errores/`429`, SSRF/redirecciones, privacidad de API key y pruebas de rendimiento configurables para informar **`DEC-06`**.
   - Registrar en el informe de implementación posterior las métricas medidas (sin modificar el roadmap original).

---

## 6. Criterios de aceptación

La implementación futura de la Acción 04 solo podrá considerarse aceptada si cumple **todos** los siguientes criterios verificables:

### 6.1. Cumplimiento de decisiones y alcance
- [ ] **Solo Crossref y OpenAlex (`DEC-05` / Alcance B):** no existen adaptadores, endpoints, opciones de UI ni referencias operativas a Brave Search, SearXNG u otros buscadores web generales.
- [ ] **Sin backend y preparado para proxy (`DEC-04`):** la capa de dominio, persistencia y UI dependen únicamente de la interfaz `AcademicSearchProvider`, sin acoplarse a URLs fijas de Crossref/OpenAlex.
- [ ] **Sin límites arbitrarios definitivos (`DEC-06`):** los parámetros operativos de consultas, candidatos, páginas, tiempo, bytes y concurrencia están encapsulados en configuración explícita y marcados como pendientes de calibración tras pruebas.
- [ ] **Sin WebView headless (`DEC-08`):** no se añade ni ejecuta WebView oculto.

### 6.2. Persistencia e integridad de migración (`DEC-07`)
- [ ] Existe tabla independiente `academic_candidates` con FK `research_id` → `researches.id` (`ON DELETE CASCADE`) e índice por `research_id`.
- [ ] `MIGRATION_2_3` migra una base real `v2` poblada (con investigaciones, fuentes, diagnósticos JSON y rutas locales) hacia `v3` **sin pérdida ni alteración de datos existentes**.
- [ ] `MIGRATION_1_2` sigue funcionando en cadena (`v1 -> v2 -> v3`) y no se introduce `fallbackToDestructiveMigration()`.
- [ ] Eliminar una investigación elimina en cascada sus candidatos académicos y fuentes asociadas sin dejar huérfanos.
- [ ] `ResearchDao.observeSummaryRows()` no carga `extracted_content`, `extraction_diagnostics_json` ni `abstract_snippet` de candidatos.

### 6.3. Pipeline académico (validación, normalización, deduplicación y clasificación)
- [ ] Ninguna URL con esquema distinto a `http`/`https`, host privado/loopback/link-local, IPv6 bloqueado o credenciales embebidas es aceptada como candidato seleccionable ni descargada.
- [ ] La deduplicación agrupa correctamente duplicados por DOI normalizado, por URL canónica y por título+año, conservando todos los proveedores que reportaron el resultado y combinando metadatos complementarios (p. ej. abstract presente solo en uno).
- [ ] La puntuación de relevancia es determinista, incluye los factores explicables que la generaron y en ningún punto de dominio o UI se describe como medida de veracidad o verificación.
- [ ] Un candidato promovido a `sources` queda inicialmente con estado no verificado (`UNVERIFIED` / `EXTRACTED_ONLY` solo tras extracción exitosa real).

### 6.4. Consentimiento, seguridad y manejo de claves
- [ ] No se realiza ninguna petición de red a Crossref ni OpenAlex sin confirmación explícita del usuario en la sesión/acción correspondiente.
- [ ] No existe ninguna API key incrustada en el código fuente, `BuildConfig`, recursos, tests ni archivos de configuración.
- [ ] Si el usuario guarda una API key de OpenAlex, se almacena cifrada con Android Keystore (AES-GCM), se excluye de `backup_rules.xml` y `data_extraction_rules.xml`, se puede borrar en cualquier momento y jamás aparece en logs ni exportaciones `.rhub`.
- [ ] `network_security_config.xml` exige HTTPS (`cleartextTrafficPermitted="false"`) para `api.crossref.org` y `api.openalex.org`.
- [ ] Los clientes de descubrimiento aplican `SafeDns` y `SafeRedirectInterceptor`, protegiendo frente a SSRF, DNS rebinding y redirecciones a redes internas o degradación HTTPS→HTTP.

### 6.5. Cuotas, errores y cancelación
- [ ] Un `HTTP 429` (por ejemplo de OpenAlex sin clave) con o sin `Retry-After` no bloquea los resultados de Crossref, se informa con claridad al usuario y no dispara bucles de reintento inmediatos.
- [ ] Un `401`/`403` con API key inválida de OpenAlex informa error de autenticación sin exponer la clave y ofrece continuar solo con Crossref o actualizar/eliminar la clave.
- [ ] Cancelar una búsqueda en curso detiene las llamadas HTTP pendientes (`call.cancel()` / `isStopped`) y conserva de forma coherente los candidatos ya recibidos antes de la cancelación.

### 6.6. No regresión
- [ ] La investigación manual por URL (flujo existente de `NewResearchScreen` + `ResearchWorker`) sigue funcionando sin alteraciones ni regresiones.
- [ ] Todas las suites de pruebas previas continúan pasando.

---

## 7. Validación y entrega

### 7.1. Matriz de pruebas obligatoria (a ejecutar cuando se implemente la Acción 04)

| Categoría | Pruebas mínimas requeridas |
| :--- | :--- |
| **Migración e integridad Room** | Migración `v2 -> v3` desde archivo SQLite real con registros previos (verificando campos exactos de `researches` y `sources` + `extraction_diagnostics_json`); cadena `v1 -> v2 -> v3`; borrado en cascada `researches` → `academic_candidates` y `sources`; promoción transaccional candidato → `sources`. |
| **Integración de adaptadores** | Parseo de respuestas JSON reales/fixtures de Crossref y OpenAlex (incluyendo campos opcionales ausentes, abstracts nulos o en formato invertido si aplica en OpenAlex, y paginación); lectura de cabeceras `x-rate-limit-*` y `Retry-After`; uso de API key opcional solo hacia OpenAlex. |
| **Deduplicación y clasificación** | Casos de duplicados exactos por DOI (con distintas capitalizaciones y prefijos `https://doi.org/`), duplicados por URL con parámetros `utm_*`/fragmentos, duplicados por título+año con y sin puntuación, fusión de metadatos multi-proveedor sin pérdida y reproducibilidad/explicabilidad del `relevance_score`. |
| **Seguridad y privacidad** | Bloqueo de URLs maliciosas devueltas por APIs simuladas (loopback, RFC 1918, `169.254.169.254`, IPv6 de transición, credenciales embebidas, redirección a IP privada); bloqueo de HTTP en APIs académicas; ausencia de red antes del consentimiento; cifrado/borrado de `OpenAlexKeyStore` y no filtración de clave en logs/diagnósticos. |
| **Errores, cuotas y cancelación** | OpenAlex `429` + Crossref `200` (entrega parcial correcta); ambos en timeout/error; `401`/`403` con API key inválida; JSON malformado o respuesta truncada por límite de lectura; cancelación a mitad de ejecución preservando resultados parciales. |
| **Rendimiento (insumo para DEC-06)** | Pruebas parametrizadas midiendo tiempo total, memoria aproximada en parseo JSON/deduplicación, tamaño de payload transferido y coste de consultas `observeSummaryRows()` al crecer el número de candidatos en Room. Documentar claramente qué métricas son de JVM/Robolectric y cuáles requieren medición física en **Moto G52** antes de fijar `DEC-06`. |
| **Regresión y compilación** | Ejecutar `./gradlew :app:testDebugUnitTest` y `compile_applet` (`:app:assembleDebug`), confirmando `0` fallos en suites previas y nuevas. |

### 7.2. Entregables esperados cuando se cierre la implementación futura
1. Código implementado conforme a la sección 3 y pruebas automatizadas en verde.
2. Informe de implementación específico de la Acción 04 con resultados exactos de pruebas, mediciones preliminares para ayudar al propietario a fijar **`DEC-06`** y limitaciones no verificables en este entorno (p. ej. telemetría física en Moto G52).
3. Actualización documental de arquitectura si corresponde, sin alterar `versionName`/`versionCode`/`FULL_VERSION` ni crear releases sin autorización explícita.

### 7.3. Estado de entrega de **esta** tarea documental
- Se ha creado únicamente esta especificación (`docs/ACTION_04_ACADEMIC_DISCOVERY.md`) siguiendo los ocho apartados oficiales.
- **No se implementó código**, **no se modificó el roadmap**, **no se modificaron archivos Gradle/versiones/workflows/firma** y **no se realizaron commits, pushes, tags ni releases**.

---

## 8. Contexto de la siguiente acción

Tras la eventual revisión, aprobación e implementación validada de la **Acción 04**, el contexto de trabajo previsto para la **Acción 05** corresponderá a la evolución posterior dentro de la rama `0.3.1.x` apoyada en las evidencias obtenidas en la Acción 04 (incluyendo la calibración de **`DEC-06`** con métricas reales de rendimiento, la evaluación opcional de si se justifica o no WebView headless conforme a **`DEC-08`**, y la decisión futura sobre si el proxy HTTPS previsto en **`DEC-04`** sigue sin ser necesario).

La **Acción 05** no está documentada, aprobada ni iniciada en este documento.
