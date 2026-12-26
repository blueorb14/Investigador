# Informe de implementación — ACCIÓN 04: Descubrimiento de fuentes académicas

**Estado:** Implementada localmente y compilada/probada en JVM/Robolectric — **parcialmente verificada** (pendientes de comprobación física en Moto G52, API real de OpenAlex con clave propia y revisión del propietario antes de publicar).  
**Versión conservada (sin modificar):** `0.3.0.0.1` (`versionCode = 13`, `FULL_VERSION = 0.3.0.0.1.0.2026`, `applicationId = com.aistudio.researchhub.bhxkrn`, firma intacta).  
**Fecha:** `2026-12-26`  
**Especificación seguida:** `docs/ACTION_04_ACADEMIC_DISCOVERY.md`

---

## 1. Arquitectura final implementada

- **Modelos y contratos (`model/AcademicDiscoveryModels.kt`):** `AcademicProviderId` (`CROSSREF`, `OPENALEX`), `CandidateState` (`DISCOVERED`, `SELECTED`, `DISMISSED`, `PROMOTED_TO_SOURCE`), `RelevanceFactor`, `AcademicCandidate`, `DiscoveryExecutionConfig` (parámetros configurables sin límites definitivos de `DEC-06`, diferenciando `maxApiResultPagesPerProvider` y `maxSourcePagesToExtract`), `AcademicQuotaInfo`, `AcademicSearchRequest`, `AcademicProviderEndpointConfig` (preparado para futuro proxy HTTPS según `DEC-04`), `AcademicSearchOutcome` y `AcademicSearchProvider`.
- **`VerificationStatus` preservado intacto:** no se renombró ni modificó ningún valor existente (`EXTRACTED_ONLY`, `UNVERIFIED`, `USER_REVIEWED`). `DISCOVERED` vive exclusivamente en `CandidateState`.
- **Transporte HTTPS seguro (`engine/discovery/DiscoveryHttpClient.kt`):** OkHttp con `NetworkSecurityGuard.SafeDns`, `SafeRedirectInterceptor`, exigencia estricta de HTTPS, host-pinning cuando hay credenciales (`OpenAlex`), lectura acotada en streaming (`MAX_API_RESPONSE_BYTES = 4 MB`), `parseRetryAfterSeconds` y cancelación cooperativa (`suspendCancellableCoroutine` + `call.cancel()`).
- **Proveedores exclusivos (`DEC-05` / Alcance B):**
  - `CrossrefSearchProvider.kt` (`https://api.crossref.org/works`).
  - `OpenAlexSearchProvider.kt` (`https://api.openalex.org/works`, con API key propia opcional y reconstrucción acotada de `abstract_inverted_index`).
- **Pipeline determinista (`engine/discovery/`):**
  - `CandidateNormalizer.kt`: DOI, URL canónica conservadora (elimina solo una lista explícita de parámetros de seguimiento como `utm_*`/`fbclid`/`gclid`, preservando `v`, `version`, `id`, `page`, `format`, `article`, etc.), normalización Unicode `NFD` de títulos y apellido del primer autor.
  - `CandidateDeduplicator.kt`: tres niveles (DOI exacto → URL canónica exacta → título normalizado + año exacto) con umbrales experimentales configurables (`0.90` / `0.75`), bloqueo de títulos genéricos cortos, marcadores diferenciadores (`part 1`/`part 2`, `erratum`, `correction`, `v1`/`v2`), contradicción de primer autor y año ausente/distinto. Casos dudosos se conservan marcados con `possibleDuplicateOf`.
  - `CandidateRanker.kt`: puntuación heurística, determinista y explicable (`relevanceFactors`), etiquetada en UI y KDoc como **no medida de veracidad**.
- **Orquestación (`AcademicDiscoveryOrchestrator.kt`):** puerta estricta de consentimiento (`ConsentRequired` sin ninguna llamada de red si `consentGranted == false`), concurrencia acotada, respeto a `Retry-After` sin bucles agresivos, cancelación y resultados parciales si falla un proveedor.
- **Almacenamiento seguro (`OpenAlexKeyStore.kt`):** Android Keystore AES-GCM opcional en `SharedPreferences` dedicado (`research_hub_openalex_key`), excluido de backups y transferencias. Recuperación aislada ante alias ausente, `KeyPermanentlyInvalidatedException`, `UnrecoverableKeyException`, `KeyStoreException`, `AEADBadTagException` o datos corruptos: limpia solo su entrada inválida, degrada a *sin clave*, informa al usuario sin exponer secretos y nunca toca Room, imágenes ni `.rhub`.
- **Persistencia Room `v2 -> v3` (`DEC-07`):** nueva tabla independiente `academic_candidates` con FK `research_id` → `researches.id` (`ON DELETE CASCADE`) e índices por `research_id`, `(research_id, doi_normalized)` y `(research_id, canonical_url)`. `MIGRATION_1_2` intacta + nueva `MIGRATION_2_3` no destructiva (sin `fallbackToDestructiveMigration()`). Promoción explícita y transaccional candidato → `SourceEntity` en estado `UNVERIFIED` (nunca `USER_REVIEWED`).
- **Interfaz mínima:** `AcademicDiscoverySection.kt` dentro de `ResearchDetailScreen.kt` (diálogo de consentimiento explícito, progreso/cancelación, resumen por proveedor, tarjetas de candidatos con aviso de *relevancia heurística* y *posible duplicado*, acciones promover/promover y extraer/descartar/abrir) y tarjeta opcional de API key de OpenAlex en `SettingsScreen.kt`. El flujo manual mono-URL (`startExtraction`) permanece intacto.

---

## 2. Archivos creados y modificados

### Creados (código)
- `app/src/main/java/com/example/model/AcademicDiscoveryModels.kt`
- `app/src/main/java/com/example/engine/discovery/CandidateNormalizer.kt`
- `app/src/main/java/com/example/engine/discovery/CandidateDeduplicator.kt`
- `app/src/main/java/com/example/engine/discovery/CandidateRanker.kt`
- `app/src/main/java/com/example/engine/discovery/DiscoveryHttpClient.kt`
- `app/src/main/java/com/example/engine/discovery/CrossrefSearchProvider.kt`
- `app/src/main/java/com/example/engine/discovery/OpenAlexSearchProvider.kt`
- `app/src/main/java/com/example/engine/discovery/AcademicDiscoveryOrchestrator.kt`
- `app/src/main/java/com/example/engine/discovery/OpenAlexKeyStore.kt`
- `app/src/main/java/com/example/data/AcademicCandidateEntity.kt`
- `app/src/main/java/com/example/data/AcademicCandidateDao.kt`
- `app/src/main/java/com/example/ui/DiscoveryUiState.kt`
- `app/src/main/java/com/example/ui/components/AcademicDiscoverySection.kt`

### Modificados (código y configuración XML)
- `app/src/main/java/com/example/data/ResearchDatabase.kt` (`version = 3`, `AcademicCandidateEntity`, `academicCandidateDao()`, `MIGRATION_2_3`)
- `app/src/main/java/com/example/data/ResearchRepository.kt` (parámetro opcional `candidateDao`, operaciones de candidatos y promoción transaccional)
- `app/src/main/java/com/example/ui/ResearchViewModel.kt` (descubrimiento, consentimiento, Keystore, promoción y `extractSpecificSource` sin tocar `startExtraction`)
- `app/src/main/java/com/example/ui/screens/ResearchDetailScreen.kt` (sección `AcademicDiscoverySection`)
- `app/src/main/java/com/example/ui/screens/SettingsScreen.kt` (tarjeta opcional `OpenAlexKeyCard`)
- `app/src/main/java/com/example/MainActivity.kt` (conexión de estados y callbacks)
- `app/src/main/res/xml/network_security_config.xml` (HTTPS obligatorio para `api.crossref.org` y `api.openalex.org`)
- `app/src/main/res/xml/backup_rules.xml` (exclusión de `research_hub_openalex_key.xml`)
- `app/src/main/res/xml/data_extraction_rules.xml` (exclusión en `cloud-backup` y `device-transfer`)

### Creados (pruebas y documentación)
- `app/src/test/java/com/example/AcademicDiscoveryMigrationTest.kt`
- `app/src/test/java/com/example/AcademicDeduplicationAndRankingTest.kt`
- `app/src/test/java/com/example/AcademicProvidersTest.kt`
- `app/src/test/java/com/example/AcademicSecurityAndKeyStoreTest.kt`
- `app/src/test/java/com/example/AcademicDiscoveryPerformanceTest.kt`
- `docs/IMPLEMENTATION_REPORT_ACTION_04.md`

*No se modificó `build.gradle.kts`, `gradle/libs.versions.toml`, `AndroidManifest.xml`, `signingConfigs`, `versionName`, `versionCode`, `FULL_VERSION`, `applicationId` ni el roadmap original. No se añadieron dependencias nuevas.*

---

## 3. Resultados exactos de compilación y pruebas

Comando ejecutado:
```text
./gradlew :app:testDebugUnitTest :app:assembleDebug
```
Resultado: **`BUILD SUCCESSFUL in 28s`**

Totales verificados desde `app/build/test-results/testDebugUnitTest/TEST-*.xml`:
- **Suites totales:** `24` (19 previas + 5 nuevas de Acción 04)
- **Pruebas totales:** `156`
- **Fallos:** `0`
- **Errores:** `0`
- **Omitidas:** `0`

Desglose de las 5 suites nuevas:
| Suite | Pruebas | Fallos | Tiempo | Cobertura |
| :--- | :---: | :---: | :---: | :--- |
| `AcademicDiscoveryMigrationTest` | 2 | 0 | `9.19s` | Migración real `v2 -> v3`, cadena `v1 -> v2 -> v3`, borrado en cascada, promoción transaccional (`UNVERIFIED`), preservación de promovidos y `observeSummaries()` ligero, compatibilidad `VerificationStatus`. |
| `AcademicDeduplicationAndRankingTest` | 5 | 0 | `0.127s` | URL canónica conservadora, fusión por DOI exacto, título+año exacto, bloqueo de falsos positivos (año distinto/ausente, autor contradictorio, `part 1`/`part 2`/`erratum`, títulos cortos genéricos), banda ambigua `0.75..0.90` con `possibleDuplicateOf` y ranking explicable determinista. |
| `AcademicProvidersTest` | 5 | 0 | `0.612s` | Parseo Crossref/OpenAlex, abstract invertido, bloqueo de URLs internas, `api_key` solo hacia OpenAlex sin filtración en `401`, rechazo de HTTP, `429` con resultados parciales sin bucles de reintento, bloqueo sin consentimiento y JSON malformado. |
| `AcademicSecurityAndKeyStoreTest` | 3 | 0 | `0.347s` | Ciclo guardar/leer/borrar clave, recuperación segura ante alias ausente (`UnrecoverableKeyException`) y `AEADBadTagException` manteniendo Room intacto, verificación de `network_security_config.xml`, `backup_rules.xml` y `data_extraction_rules.xml`. |
| `AcademicDiscoveryPerformanceTest` | 1 | 0 | `0.32s` | Evaluación parametrizada de `DiscoveryExecutionConfig` (no son mediciones físicas de Moto G52). |

---

## 4. Incidencias encontradas y resueltas durante la implementación

1. **Error de compilación en `CandidateNormalizer.kt`:** se usó `.matcher(...).replaceAll(...)` (API de Java `Pattern`) sobre `kotlin.text.Regex`; corregido a `Regex.replace(...)`.
2. **Aserción matemática en `AcademicDeduplicationAndRankingTest`:** el caso de prueba de banda ambigua tenía 2 tokens distintos por lado (`8/12 = 0.667` en lugar de `8/10 = 0.80`); ajustado a títulos de 9 tokens con 8 compartidos (`8/10 = 0.80`).
3. **Advertencia preexistente (no introducida por Acción 04):** `ImageVisualization0312Test.kt:59` muestra aviso de deprecación de `createComposeRule`. No se modificó por estar fuera de alcance.

---

## 5. Métricas disponibles (JVM/Robolectric) vs mediciones físicas pendientes

**Métricas JVM/Robolectric observadas en `AcademicDiscoveryPerformanceTest` (NO representan un Moto G52 real):**
| `maxApiResultPagesPerProvider` | `resultsPerApiPage` | `maxConcurrency` | Candidatos finales | Fusionados | Tiempo total (ms) | `observeSummaries()` (ms) | Bytes simulados |
| :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| 1 | 10 | 1 | 15 | 5 | `77.26` | `13.82` | `19.000` |
| 2 | 25 | 2 | 75 | 25 | `60.27` | `6.29` | `95.000` |
| 3 | 30 | 2 | 135 | 45 | `71.76` | `6.41` | `171.000` |

**Mediciones físicas pendientes (imposibles en este entorno sin dispositivo/emulador):**
- RAM pico, CPU, temperatura y drenaje de batería en **Moto G52**.
- Latencia móvil real y calibración definitiva de los parámetros de **`DEC-06`**.
- Comportamiento real de restauración de copia de seguridad OEM y `AndroidKeyStore` hardware-backed en dispositivo físico.
- Pruebas en vivo de OpenAlex con una API key real del propietario y deduplicación cruzada real Crossref ↔ OpenAlex.

---

## 6. Estado individual de cada criterio de aceptación

| Criterio de aceptación | Estado |
| :--- | :--- |
| Solo Crossref y OpenAlex (`DEC-05` / Alcance B), sin Brave/SearXNG/web general | **Verificado** (código + pruebas) |
| Sin backend y preparado para proxy HTTPS futuro (`DEC-04`) | **Verificado** (`AcademicSearchProvider` + `AcademicProviderEndpointConfig`) |
| Sin límites definitivos arbitrarios (`DEC-06`), incluyendo paginación API y páginas destino | **Verificado** (`DiscoveryExecutionConfig`; calibración física pendiente) |
| Sin WebView headless (`DEC-08`) | **Verificado** |
| Tabla independiente `academic_candidates`, FK `ON DELETE CASCADE` e índices (`DEC-07`) | **Verificado** (pruebas Room) |
| `MIGRATION_2_3` y cadena `v1 -> v2 -> v3` no destructivas sin `fallbackToDestructiveMigration()` | **Verificado** (SQLite real en Robolectric) |
| `observeSummaryRows()` intacto y ligero | **Verificado** |
| Validación/normalización conservadora de URL y bloqueo SSRF/IPv6/credenciales | **Verificado** (código + pruebas unitarias) |
| Deduplicación determinista (DOI, URL, título+año) + `possibleDuplicateOf` sin falsos positivos | **Verificado** (pruebas unitarias; falta validación cruzada en vivo con cuota OpenAlex) |
| Relevancia explicable sin presentarse como veracidad | **Verificado** |
| Compatibilidad `VerificationStatus` + `DISCOVERED` solo en `CandidateState` + sin auto-`USER_REVIEWED` | **Verificado** |
| Consentimiento explícito antes de red externa | **Verificado** (orquestador + diálogo UI) |
| Sin API keys incrustadas; `OpenAlexKeyStore` AES-GCM + exclusión backups + recuperación segura | **Verificado** en Robolectric con backend de cifrado simulado (**pendiente** verificación hardware-backed en dispositivo físico) |
| `network_security_config.xml` HTTPS obligatorio para `api.crossref.org` y `api.openalex.org` | **Verificado** (test XML) |
| `429`/errores parciales sin bucles agresivos, `401`/`403` sin fuga de clave, cancelación | **Verificado** (pruebas con OkHttp simulado) |
| No regresión del flujo manual por URL y suites previas | **Verificado** (`24` suites, `156/156` en verde) |
| Medición física en Moto G52 / API real de OpenAlex con clave propia / prueba UI manual en streaming emulator | **No verificado en este entorno** |

---

## 7. Problemas pendientes y recomendaciones

1. **Pruebas manuales en dispositivo real (Moto G52):** probar consentimiento, búsqueda Crossref en vivo, búsqueda OpenAlex con clave opcional, promoción y extracción real de URLs editoriales, y recoger métricas reales de RAM/batería/datos para fijar **`DEC-06`**.
2. **Evaluación posterior de `DEC-08` (solo si procede):** registrar con qué frecuencia los enlaces devueltos por Crossref/OpenAlex caen en `JS_REQUIRED` o PDF no textual antes de decidir si evaluar WebView headless en una acción futura.
3. **Cohesión documental opcional:** `docs/ARQUITECTURA.md` aún menciona «13 suites» de una versión anterior; puede actualizarse cuando el propietario apruebe cerrar la Acción 04.
4. **Limpieza opcional de advertencia previa:** `ImageVisualization0312Test.kt:59` (deprecación de `createComposeRule`).

No se realizaron commits, pushes, tags, releases, cambios de versión/firma/`applicationId`, modificaciones del roadmap ni inicio de la Acción 05.
