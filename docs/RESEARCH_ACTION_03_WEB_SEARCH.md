# ACCIÓN 03 — Investigación y preparación técnica del modo de búsqueda web semiautónoma

**Estado:** Investigación completada (implementación **NO autorizada** en esta acción)  
**Rama prevista de implementación futura:** `0.3.1.x`  
**Versión base inspeccionada:** `0.3.0.0.1` (`versionCode = 13`, `FULL_VERSION = 0.3.0.0.1.0.2026`, canal `IS_BETA_CHANNEL = true`)  
**Identificador de aplicación:** `com.aistudio.researchhub.bhxkrn`  
**Fecha de consulta de fuentes externas y pruebas en vivo:** `2026-12-26`  
**Repositorio:** `https://github.com/blueorb14/Investigador`

---

## 0. Alcance, exclusiones y clasificación de evidencias

Este documento entrega únicamente **investigación técnica, evaluación de viabilidad, resultados experimentales aislados y propuesta arquitectónica**. No se modificó código de la aplicación (`app/src/...`), `app/build.gradle.kts`, `gradle/libs.versions.toml`, workflows de CI, roadmap, `versionName`, `versionCode`, `FULL_VERSION`, `applicationId` ni configuraciones de firma; tampoco se añadieron dependencias, stubs de UI, claves de API, commits, pushes, tags ni releases.

Para mantener rigor epistémico, cada afirmación relevante de este informe pertenece a una de estas categorías:

| Categoría | Definición | Ejemplos clave en este informe |
| :--- | :--- | :--- |
| **Hecho verificado** | Comprobado directamente en el repositorio actual. | `ResearchWorker.kt:29` procesa solo `record.sources.firstOrNull()`; `ResearchDatabase` v2; `MAX_DOWNLOAD_BYTES = 2 MB`; `MAX_EXTRACTED_TEXT_CHARS = 50_000`; relación `1:N` en `sources`. |
| **Información de proveedor** | Documentación, precios, límites o términos publicados por terceros (consultados el `2026-12-26`). | Planes y cláusula 3b de Brave Search; retiro del *Polite Pool* `mailto=` de OpenAlex en 2026; tarifas y pools de Crossref; modelo operativo de SearXNG. |
| **Resultado experimental** | Observación real de la sonda independiente ejecutada en vivo (`python3` stdlib, sin tocar el repo). | OpenAlex sin clave: 5/5 `HTTP 429` con `x-ratelimit-remaining-usd: 0` y `retry-after: 27422`; Crossref público: 5/5 `HTTP 200`, 25/25 con DOI y URL, 7/25 (28 %) con abstract, latencia 2,3–11,8 s. |
| **Hipótesis** | Estimación razonable pendiente de validación en dispositivo real o en fase piloto. | Consumo típico HTML de 100–300 KB/página; impacto de batería/RAM/CPU en Moto G52; tasa real de extracción HTML en los dominios editoriales devueltos por Crossref. |
| **Recomendación** | Propuesta técnica derivada del análisis, **no aprobada** aún. | Arquitectura híbrida adaptativa en dos fases (Fase A sin backend con Crossref + BYO keys opcionales; Fase B con proxy propio opcional); no usar WebView headless en `0.3.1.x`. |
| **Decisión pendiente** | Requiere autorización explícita del propietario antes de implementar. | `DEC-04` (backend), `DEC-05` (proveedores y costes), `DEC-06` (límites operativos), `DEC-07` (retención/almacenamiento), `DEC-08` (ejecución headless). |

---

## 1. Resumen ejecutivo

1. **Research Hub ya tiene una base reutilizable sólida** para la fase de descarga y extracción HTML segura (`NetworkSecurityGuard`, `UrlValidator`, `UrlExtractor`, `ImageAssetManager`, `ResearchDatabase` con tabla `sources` `1:N` y consultas ligeras `observeSummaryRows()`).
2. **Los bloqueos reales en el código actual** para soportar búsqueda semiautónoma multi-fuente son: (a) `ResearchWorker` solo procesa la primera fuente (`firstOrNull()`), (b) `ResearchRepository.createInitialRecord` modela `0` o `1` URL manual, (c) `SourceEntity` carece de metadatos de procedencia de descubrimiento (proveedor, consulta origen, DOI, puntaje, estado de candidato vs fuente extraída), y (d) `UrlExtractor` solo admite HTML/texto plano hasta `2 MB` y no ejecuta JavaScript ni parsea PDFs.
3. **Hallazgo crítico de 2026 (confirmado en documentación y prueba en vivo):** **OpenAlex sin clave ya NO es fiable** para una aplicación. El antiguo *Polite Pool* por `mailto=` fue retirado y el presupuesto sin clave (`$0.10/día`) se agota rápidamente en IPs compartidas: nuestra prueba real obtuvo **5/5 `HTTP 429 Too Many Requests`** (`retry-after: 27422` s ≈ 7,6 h). En contraste, **Crossref (pool público)** respondió **5/5 `HTTP 200 OK`** sin clave, aunque con latencias variables (mediana `3,65 s`, máximo `11,76 s`) y solo `28 %` de resúmenes (`abstract`).
4. **Arquitectura recomendada:** **híbrida adaptativa por fases**:
   - **Fase A (sin backend, recomendada para beta privada `0.3.1.x`):** orquestador cliente que reutiliza `okhttp`, `moshi`, `jsoup`, `room` y `work-runtime-ktx` (**cero dependencias nuevas**) usando **Crossref** por defecto (Polite Pool con `User-Agent` de contacto) y soporte opcional de **claves propias del usuario (BYO key)** para **OpenAlex** gratuito (`$1/día`, sin tarjeta) y, si el propietario lo desea, **Brave Search** o una instancia propia de **SearXNG**.
   - **Fase B (opcional, solo si se necesita búsqueda web general sin configuración del usuario o distribución multiusuario):** gateway/proxy HTTPS ligero propio para custodiar claves de API, aplicar cuotas por usuario y caché de TTL corto compatible con ToS.
5. **No se recomienda WebView/Chromium headless (`DEC-08`):** añadiría coste alto de RAM, CPU, batería y superficie de ataque en dispositivos de gama media como Moto G52. Conviene etiquetar honestamente las fuentes `JS_REQUIRED` o no textuales (PDF) y ofrecer apertura manual en navegador.

---

## 2. Fase 1 — Auditoría de la arquitectura actual (Hechos verificados)

### 2.1. Entorno técnico y dependencias ya presentes
Verificado en `app/build.gradle.kts` y `gradle/libs.versions.toml`:
- `minSdk = 24`, `targetSdk = 37`, `compileSdk = 37`, Kotlin `2.4.21`, AGP `9.1.1`.
- Stack ya compilado (listo para reutilizar **sin añadir librerías** en Fase A):
  - `okhttp = 4.10.0` (red y seguridad de transporte)
  - `moshi-kotlin = 1.15.2` + `moshi-kotlin-codegen` (serialización JSON)
  - `jsoup = 1.18.3` (parseo HTML; mantenido en `1.18.3` por `SEC-06` diferido en Acción 02)
  - `room = 2.7.0` (persistencia SQLite local con KSP)
  - `work-runtime-ktx = 2.10.0` (tareas en segundo plano tolerantes a minimización)
  - `kotlinx-coroutines-android / core = 1.10.2`

### 2.2. Componentes reutilizables
| Componente | Qué aporta al modo semiautónomo |
| :--- | :--- |
| `NetworkSecurityGuard` (`SafeDns`, `SafeRedirectInterceptor`) | Bloquea rangos IPv4/IPv6 peligrosos (incluidos transición y mapeados añadidos en Acción 02), rechaza literales con `%`/inválidos y detecta degradaciones HTTPS→HTTP en redirecciones. |
| `UrlValidator` | Normaliza y valida URLs antes de cualquier descarga externa. |
| `UrlExtractor` | Descarga con límite `MAX_DOWNLOAD_BYTES = 2 * 1024 * 1024` (2 MB, línea 507), truncado de texto a `AppInfo.MAX_EXTRACTED_TEXT_CHARS = 50_000` (`AppInfo.kt:13`), timeouts `15 s` conexión / `20 s` lectura / `30 s` llamada, detección de MIME no textual, cancelación vía coroutines (`call.cancel()`), advertencias de downgrade HTTPS→HTTP y diagnóstico de verificación (`factualVerificationState = "NO_VERIFICADA"`). |
| `StructuredContentParser` | Parseo estructural en orden de lectura con límites explícitos (`MAX_LINKS = 25`, `MAX_IMAGES = 15`, `MAX_TABLE_ROWS = 200`) y auditoría de truncamiento. |
| `ImageAssetManager` | Gestión de imágenes descargadas en `filesDir` por `researchId` (si se autoriza descarga opcional). |
| `ResearchDatabase` (`research_hub.db`, v2) | Tabla `sources` con clave foránea `research_id` → `researches.id` (`ON DELETE CASCADE`) e índice `research_id`: el esquema **ya admite relación `1:N`**. Incluye patrón explícito de migración no destructiva (`MIGRATION_1_2`). |
| `ResearchDao.observeSummaryRows()` | Proyección ligera que evita cargar `extracted_content` y `extraction_diagnostics_json` en listados de Home/History/Library incluso cuando crezca el número de fuentes por investigación. |
| `ResearchWorker` | Esqueleto `CoroutineWorker` con progreso (`setProgressAsync`) y soporte de cancelación (`isStopped`). |

### 2.3. Limitaciones reales detectadas en el código
1. **Orquestación de una sola fuente:** `ResearchWorker.kt:29` ejecuta `val targetSource = record.sources.firstOrNull() ?: return Result.success()` y en las líneas `49` y `106` recompone `listOf(updatedSource) + record.sources.drop(1)`. Hoy no existe iteración ni coordinación multi-fuente.
2. **Creación acoplada a URL manual única:** `ResearchRepository.createInitialRecord(...)` (líneas `78–130`) solo recibe un parámetro `url: String` y crea `0` o `1` `ResearchSource`.
3. **Ausencia de metadatos de descubrimiento en `SourceEntity`:** `SourceEntity.kt` guarda `input_type`, `original_url`, `final_url`, `title`, `consulted_at`, `http_status_code`, `extracted_content`, `extraction_status`, `verification_status`, `error_detail`, `local_attachment_path`, `content_mime_type` y `extraction_diagnostics_json`. No dispone de campos para `provider`, `query_origin`, `doi`, `rank_score`, `candidate_status` (descubierto/descartado/seleccionado/extraído) ni `dedup_group`/`duplicate_of`.
4. **Cobertura de extracción limitada:** `UrlExtractor.kt:116–127` rechaza cualquier MIME no textual (p. ej., PDFs académicos) devolviendo `EMPTY_CONTENT`, y no ejecuta JavaScript (SPAs complejas requieren navegador).
5. **Síntesis de registro pensada para una sola extracción:** `ResearchWorker.kt:107–110` llama a `DocumentFormatter.buildSummaryFromExtraction(record, updatedSource)` y asigna `development = extraction.extractedText` sobreescribiendo el campo con la única fuente.

---

## 3. Fase 2 — Comparativa de proveedores (Información de proveedores, consultada el `2026-12-26`)

> **Nota de rigor:** Los precios, cuotas y términos pueden cambiar después del `2026-12-26`. No se debe asumir gratuidad ilimitada en ningún proveedor.

| Criterio | Brave Search API | SearXNG | OpenAlex | Crossref REST API |
| :--- | :--- | :--- | :--- | :--- |
| **Tipo de búsqueda** | Web general, noticias, imágenes, vídeo, contexto LLM | Metabúsqueda web (agrega múltiples motores) | Académica (trabajos, autores, DOIs, citas) | Académica / metadatos editoriales (DOIs, revistas) |
| **Nivel gratuito / coste 2026** | **Sin nivel gratuito sin tarjeta.** Requiere tarjeta al registrarse. Crédito recurrente de **$5,00/mes** (~1.000 consultas). Plan Search/excedente: **$5,00 / 1.000 consultas**. Plan Answers: $4/1.000 + tokens ($5/1M in, $5/1M out). | Software open source ($0 de licencia). **Coste real en autoalojado:** VPS + Docker/Podman + Valkey/Redis + proxy inverso TLS + mantenimiento. | **Sin clave:** `$0,10/día` (~100 búsquedas/día compartidas por IP). **Clave gratuita (solo email, sin tarjeta):** **`$1,00/día`** (~1.000 búsquedas/día o ~10.000 list/filter/día). Lookup por ID/DOI: gratis. PDF en caché: ~$10/1.000. Prepago desde $1. Member: $5.000/año. | **Gratis** en pools Public y Polite. Nivel empresarial de pago: Metadata Plus. |
| **Autenticación** | API key obligatoria | Sin API keys nativas (se protege `/search?format=json` mediante auth/IP en proxy inverso) | **Antiguo *Polite Pool* `mailto=` retirado en 2026.** API key recomendada (gratuita o prepago); paginación por cursor más allá de la página 1 exige clave | Sin clave en Public Pool; `mailto=` o `User-Agent` de contacto para Polite Pool |
| **Límites de tasa (QPS)** | Search: 50 QPS; Answers: 2 QPS | Instancias públicas: límites estrictos y frecuentes `403 Forbidden` para `format=json`. Autoalojado: limitado por CAPTCHAs/bloqueos de motores upstream | Sin clave: 10 req/s (con presupuesto `$0,10/día`). Clave gratuita: 30 req/s (`$1/día`). Member: 50 req/s (`$20/día`). | Public: 5 req/s (single) / **1 req/s** (search). Polite: 10 req/s (single) / **3 req/s** (search). Headers dinámicos `x-rate-limit-*`. |
| **ToS y almacenamiento** | **Restricción clave (cláusula 3b):** prohíbe almacenamiento a largo plazo de resultados crudos (*"other than transient storage"*) y prohíbe entrenamiento/fine-tuning/benchmarking en plan estándar. Grounding/RAG en tiempo real con cita permitido. | Depende de los motores upstream agregados; alto riesgo de CAPTCHAs o bloqueos de IP bajo carga automatizada. | Datos abiertos orientados a reutilización académica (verificar licencia específica de resúmenes/metadatos). | Metadatos abiertos (con restricciones puntuales de terceros en ciertos abstracts). |
| **Fortalezas** | Mejor calidad para web general sin depender de scraping propio; API estable y rápida. | Control total de privacidad si es autoalojado; sin dependencia comercial de un único motor. | Cobertura académica amplia, metadatos ricos, clave gratuita generosa (`$1/día` sin tarjeta). | Fiable, sin clave ni tarjeta, devuelve DOI verificable y URL editorial; ideal como base académica. |
| **Riesgos principales** | Requiere tarjeta; **clave jamás debe ir dentro del APK**; restricción ToS sobre caché/persistencia de SERP crudo. | Instancias públicas inutilizables para producción; carga operativa elevada en autoalojado; bloqueos anti-bot upstream. | **Sin clave falla con `429` en IPs compartidas** (verificado en vivo). Requiere gestionar API key por usuario o proxy. | Latencia alta en búsquedas (2,3–11,8 s observados); pocos abstracts (`28 %` observado); no sirve para web general. |

**Dominios consultados (`2026-12-26`):**
- Brave Search API: `hokai.io`, `scrapegraphai.com`, `implicator.ai`, `scispace.com`, `tinyfish.ai`, `keirolabs.cloud`, `katteb.com`, `llmpulse.ai`.
- SearXNG: `searxng.org`, `bitdoze.com`, `dockup.ai`, `searxncrawl.io`, `contabo.com`, `perlod.com`, `medium.com`.
- OpenAlex: `openalex.org`, `casrai.org`, `mintlify.app`.
- Crossref: `crossref.org`, `postman.com`, `dev.to`, `github.com`.

> **Nota de interpretación sobre ToS de Brave:** Existe una diferencia relevante entre (a) almacenar indefinidamente la respuesta cruda del buscador (SERP) como caché o índice reutilizable, y (b) que el usuario seleccione explícitamente una URL concreta para investigarla con Research Hub y extraiga el contenido directamente de la página destino (sujeto a los términos del sitio destino). Antes de integrar Brave en cualquier versión futura, esta frontera jurídica debe revisarse frente a la redacción vigente de los términos oficiales de Brave.

---

## 4. Fase 3 — Comparativa de arquitecturas posibles

| Dimensión | Opción 1: Backend propio | Opción 2: Sin backend (100 % en cliente) | Opción 3: Híbrida adaptativa *(recomendada)* |
| :--- | :--- | :--- | :--- |
| **Descripción** | Gateway HTTPS propio centraliza proveedores (Brave, SearXNG privado, OpenAlex, Crossref), claves, cuotas y caché. | El dispositivo consulta directamente APIs públicas desde Android (Crossref + BYO keys opcionales). | Arranca sin backend (Fase A) con interfaz abstracta `SearchProvider`, permitiendo acoplar un proxy propio opcional (Fase B) sin reescribir la app. |
| **Complejidad inicial** | Alta (servidor, despliegue, auth, observabilidad, CI/CD backend). | Baja (reutiliza `OkHttp` + `Moshi` + `Room` + `WorkManager`). | Baja en Fase A; incremental en Fase B. |
| **Seguridad de claves API** | **Excelente:** las claves nunca salen del servidor. | Sin claves compartidas: solo segura si **no** hay claves embebidas y cualquier clave adicional es BYO cifrada con Android Keystore. | **Excelente** en ambos modos (nunca se embeben claves en el APK). |
| **Mantenimiento operativo** | Alto (uptime, parches, costes mensuales VPS/serverless, rotación de claves, abusos). | Muy bajo (solo mantener adaptadores API y límites locales). | Bajo inicialmente; solo asume operación backend cuando haya demanda real. |
| **Coste recurrente** | Fijo (hosting/VPS) + variable (cuotas API). | $0 fijo (Crossref gratis; OpenAlex gratis con clave BYO; Brave opcional con tarjeta del usuario). | $0 fijo en Fase A; escalable a costes acotados en Fase B. |
| **Rendimiento en Moto G52** | Ligeramente mejor en red/batería (1 llamada al proxy que agrega y filtra). | Aceptable con concurrencia 1–2, timeouts estrictos y límite de resultados por consulta. | Equilibrado: límites locales estrictos en Fase A y agregación remota opcional en Fase B. |
| **Offline / red intermitente** | Requiere conectividad al backend (debe cachear estado parcial localmente). | Degradación directa por proveedor; resultados ya guardados siguen accesibles en Room. | Resultados guardados/parciales persisten localmente en Room; fallback entre proveedores disponibles. |
| **Dependencia (*vendor lock-in*)** | Baja para la app (cambia en servidor sin actualizar APK). | Media si se acopla UI a esquemas concretos; baja si se aísla tras `SearchProvider`. | **Muy baja:** contrato `SearchProvider` permite añadir/sustituir proveedores locales o remotos. |

---

## 5. Fase 4 — Resultados del prototipo experimental en vivo (Resultados experimentales)

### 5.1. Diseño de la sonda aislada
- Ejecutada el `2026-12-26` entre `09:02` y `09:03` PST mediante script efímero en `python3` stdlib (no se crearon archivos en el repositorio).
- Se lanzaron **5 consultas académicas** contra **OpenAlex (sin clave)** y **Crossref (pool público, `rows=5`, pausa de `1,1 s` entre llamadas)**:
  1. `"Android Jetpack Compose performance"`
  2. `"HTTP redirect SSRF mitigation IPv6"`
  3. `"Room SQLite Android query optimization"`
  4. `"systematic review evidence synthesis methodology"`
  5. `"web content extraction HTML readability"`

### 5.2. Resultados de OpenAlex (sin clave)
- **Estado:** **5/5 `HTTP 429 Too Many Requests`** (fallo total por cuota compartida agotada en la IP de salida).
- **Latencia de rechazo:** `107–308 ms`.
- **Cabeceras reales observadas:**
  - `x-ratelimit-limit-usd: 0.1`
  - `x-ratelimit-remaining-usd: 0`
  - `x-ratelimit-cost-required-usd: 0.001`
  - `x-ratelimit-credits-required: 10`
  - `retry-after: 27422` (~`7,6 horas` de bloqueo)
- **Conclusión experimental:** Queda demostrado empíricamente que **OpenAlex sin clave no es viable como proveedor por defecto** para Research Hub; depende de una cuota compartida de `$0,10/día` fácilmente agotada antes de que el usuario haga su primera consulta.

### 5.3. Resultados de Crossref (pool público)
- **Estado:** **5/5 `HTTP 200 OK`**.
- **Cabeceras de tasa observadas:** `x-rate-limit-limit: 1`, `x-rate-limit-interval: 1s`.

| Consulta | HTTP | Latencia (ms) | Tamaño payload (B) | Resultados |
| :--- | :---: | :---: | :---: | :---: |
| `"Android Jetpack Compose performance"` | 200 | `3.654` | `5.112` | 5 |
| `"HTTP redirect SSRF mitigation IPv6"` | 200 | `11.763` | `6.724` | 5 |
| `"Room SQLite Android query optimization"` | 200 | `2.304` | `3.343` | 5 |
| `"systematic review evidence synthesis methodology"` | 200 | `5.175` | `5.730` | 5 |
| `"web content extraction HTML readability"` | 200 | `3.626` | `3.355` | 5 |

- **Métricas agregadas (25 registros):**
  - **Cobertura DOI:** `25/25` (`100 %`)
  - **Cobertura URL:** `25/25` (`100 %`)
  - **Cobertura de resumen (`abstract`):** `7/25` (`28 %`)
  - **Tamaño medio por consulta (`rows=5`):** `4.854 B` (~`4,7 KB`)
  - **Latencia:** mínima `2.304 ms`, mediana `3.654 ms`, media `5.304 ms`, máxima `11.763 ms`
- **Deduplicación entre proveedores:** `25` recibidos → `25` únicos (`0` duplicados cruzados), **únicamente porque OpenAlex devolvió `429`**. No se comprobó deduplicación cruzada real entre proveedores.

### 5.4. Qué NO se pudo comprobar en esta acción
- **Brave Search API en vivo:** no se dispone de API key ni tarjeta configurada.
- **SearXNG en vivo:** no existe instancia autoalojada; no se consultaron instancias públicas aleatorias para evitar resultados no representativos o abuso de terceros.
- **Deduplicación cruzada real (OpenAlex ↔ Crossref):** no observada debido al `429` en OpenAlex.
- **Tasa de extracción HTML real de las 25 URLs editoriales devueltas por Crossref:** no ejecutada en esta acción (muchos editores académicos usan muros de pago, redirecciones DOI, PDFs o protección anti-bot).
- **Telemetría física en Moto G52** (RAM pico, CPU, temperatura, drenaje de batería): no existe emulador ni dispositivo físico accesible en este entorno.

---

## 6. Fase 5 — Arquitectura recomendada (Híbrida adaptativa por fases)

### 6.1. Diagrama de flujo propuesto

```mermaid
flowchart TD
    U[Usuario define consulta] --> C{Consentimiento explícito<br/>de envío externo}
    C -- No --> L[Cancelado / solo local]
    C -- Sí --> O[SearchOrchestrator<br/>WorkManager]
    O --> B[BudgetController<br/>consultas · páginas · tiempo · MB]
    B --> P1[CrossrefProvider<br/>Polite Pool / sin clave]
    B -. Opcional BYO key .-> P2[OpenAlexProvider<br/>clave gratuita $1/día]
    B -. Opcional Fase A/B .-> P3[BraveProvider /<br/>SearXNGProvider]
    P1 --> N[CandidateNormalizer]
    P2 -.-> N
    P3 -.-> N
    N --> D[CandidateDeduplicator<br/>DOI · URL canónica · título]
    D --> R[CandidateRanker<br/>transparencia de criterios]
    R --> S[(Room v2→v3<br/>candidatos descubiertos)]
    S --> SEL{Usuario revisa/selecciona<br/>o modo semiautónomo acotado}
    SEL --> E[UrlExtractor existente<br/>NetworkSecurityGuard + Jsoup]
    E --> S2[(Room: fuentes extraídas<br/>NO_VERIFICADA por defecto)]
```

Representación compacta en ASCII:
```text
[Consulta] -> [Consentimiento] -> [SearchOrchestrator + BudgetController]
                                         |-> CrossrefProvider (Fase A, sin clave)
                                         |-> OpenAlexProvider (opcional BYO key)
                                         |-> Brave / SearXNG (opcional Fase A/B o proxy)
                                         v
            [Normalizer] -> [Deduplicator (DOI/URL/título)] -> [Ranker]
                                         v
              [Room: candidatos] -> [Selección / límite acotado] -> [UrlExtractor + SecurityGuard]
                                                                              v
                                                                 [Room: fuentes extraídas]
```

### 6.2. Responsabilidades de los componentes futuros
- **`SearchProvider` (interfaz común):** devuelve candidatos normalizados + metadatos de cuota/error (`Ok`, `RateLimited(retryAfter)`, `AuthRequired`, `NetworkError`, `Cancelled`). Permite cambiar de proveedor local a proxy remoto sin tocar la UI.
- **`SearchOrchestrator`:** coordina consultas académicas/web en paralelo acotado (`1–2` en curso) o secuencial, respetando `BudgetController`, `isStopped` de `WorkManager` y cancelación cooperativa.
- **`CandidateNormalizer`:** limpia parámetros de seguimiento (`utm_*`, fragmentos), normaliza DOI en minúsculas (`10.xxxx/...`), unifica esquema HTTPS y normaliza título (lowercase, puntuación, espacios).
- **`CandidateDeduplicator`:** elimina duplicados por orden de fiabilidad: (1) coincidencia exacta de DOI normalizado, (2) URL canónica idéntica tras normalización, (3) similitud léxica alta de título + año/autor (cuando no hay DOI). Registra de qué proveedores provino cada candidato (`is_deduped_from` / `merged_providers`).
- **`CandidateRanker`:** ordena candidatos usando señales transparentes (presencia de DOI/abstract, coincidencia con términos de la consulta, diversidad de dominio, acceso probable sin paywall conocido). Nunca debe presentarse como puntuación de "veracidad".
- **`BudgetController`:** impone topes duros de: consultas externas por sesión, páginas a descargar, tiempo total (`wall-clock`) y bytes acumulados descargados. Al alcanzar cualquier límite, detiene nuevas descargas y conserva todos los resultados ya obtenidos.

### 6.3. Manejo de errores, cancelación y resultados parciales
- **Fallo de un proveedor (p. ej. `429` en OpenAlex o timeout en Crossref):** se registra el error por proveedor, pero el flujo continúa con los demás proveedores disponibles y entrega resultados parciales claramente etiquetados.
- **`Retry-After` respetado sin bucles agresivos:** si un proveedor devuelve `429` con `retry-after` largo (como `27422 s` en OpenAlex), se marca temporalmente en espera (*circuit breaker* local) y no se reintenta en esa sesión.
- **Cancelación:** reutiliza el patrón `suspendCancellableCoroutine` + `call.cancel()` ya existente en `UrlExtractor` y la comprobación `isStopped` de `ResearchWorker`.
- **Fuentes no extraíbles (paywall, `JS_REQUIRED`, PDF, `EMPTY_CONTENT`):** se conservan los metadatos bibliográficos (título, DOI, URL, abstract si existe) con su estado real y opción de abrir en navegador externo.

### 6.4. Estrategia de almacenamiento (evolución no destructiva)
- Mantener la tabla `researches` y las consultas ligeras `observeSummaryRows()` intactas para que Home, History y Library sigan siendo rápidas con muchas fuentes.
- Cuando se autorice la implementación, aplicar una migración explícita no destructiva **`MIGRATION_2_3`** (siguiendo el patrón de `MIGRATION_1_2`) para añadir metadatos de descubrimiento (opción preferible: tabla dedicada `search_candidates` o `search_sessions` + columnas opcionales de procedencia en `sources`, p. ej. `provider`, `query_origin`, `doi`, `rank_score`, `content_kind`), evitando mezclar candidatos descartados/no extraídos con fuentes extraídas reales.
- **Separación de estados:** `DISCOVERED_CANDIDATE` (solo metadatos de búsqueda) → `EXTRACTED_ONLY` (descargada por `UrlExtractor`, texto real guardado) → `VERIFIED` (solo mediante contraste/revisión explícita; nunca automático).

### 6.5. Presupuesto de recursos para Moto G52 (Análisis + Hipótesis)
- **Red y transferencia de datos (evaluación sobre propuesta `DEC-06` de 20 páginas / 10 min / 25 MB):**
  - **Metadatos de búsqueda (medido):** ~`4,7 KB` por consulta de 5 resultados en Crossref (`10` consultas ≈ `47 KB`, despreciable).
  - **Extracción HTML (cálculo con límites verificados):** con `MAX_DOWNLOAD_BYTES = 2 MB/página`, el peor caso teórico para 20 páginas es `40 MB` (sin imágenes). **Hipótesis realista:** con un tamaño medio de `100–300 KB` por página HTML, 20 páginas consumirían ~`2–6 MB`. Un presupuesto global de `25 MB` en `BudgetController` detendría limpiamente cualquier descarga adicional en sesiones pesadas antes de exceder el límite.
  - **Imágenes:** descargar imágenes automáticamente en modo multi-fuente puede disparar el uso de RAM, almacenamiento y datos; se recomienda desactivar la descarga automática de imágenes en lotes multi-fuente o dejarla bajo confirmación explícita.
- **RAM y CPU:** procesando **1 página a la vez** (o máximo `2` en paralelo) y liberando el DOM de `Jsoup` tras cada extracción, la memoria pico permanece acotada (~una página de `≤ 2 MB` parseada en tránsito por trabajador).
- **Batería y ejecución en segundo plano:** ejecutar bajo `WorkManager` con restricciones configurables (p. ej. solo Wi-Fi opcional, timeout duro de `10 min`, sin polling periódico).
- **Headless WebView / Chromium (`DEC-08`):** **NO recomendado** en `0.3.1.x`. Añadir un WebView oculto eleva significativamente el consumo de RAM/CPU/batería, introduce riesgos adicionales de seguridad (ejecución JS de terceros, rastreadores) y complica la reproducibilidad en pruebas.

---

## 7. Fase 6 — Evaluación de seguridad, privacidad y cumplimiento

1. **Cero claves API embebidas en el APK:** ni en `BuildConfig`, ni en código Kotlin, ni en recursos. Todo APK distribuido en un repositorio público es trivialmente inspeccionable. Si se autoriza el modo BYO key (OpenAlex gratuito, Brave o URL/token de SearXNG propio), las credenciales deben introducirse por el usuario en Ajustes y cifrarse en reposo mediante **Android Keystore (AES-GCM)** (disponible nativamente en `minSdk 24`, cero dependencias nuevas) y excluirse de backups.
2. **Consentimiento explícito antes de enviar consultas:** antes de transmitir texto de búsqueda a Crossref, OpenAlex, Brave o SearXNG, informar al usuario **qué proveedor recibirá la consulta** y qué datos se envían (texto de búsqueda y, si se activa Polite Pool en Crossref, cabecera `User-Agent` sin datos personales del usuario salvo que él decida configurarlos).
3. **Defensa SSRF y redirecciones:** toda URL devuelta por un proveedor externo **es entrada no confiable**. Debe pasar obligatoriamente por `UrlValidator` + `NetworkSecurityGuard` (`SafeDns`, `SafeRedirectInterceptor`, detección de downgrade HTTPS→HTTP) antes de conectarse. El gateway opcional de Fase B también tendría que aplicar validación equivalente de red en servidor.
4. **Higiene frente a Brave ToS (cláusula 3b):** si en el futuro se integra Brave Search, no cachear ni persistir resultados crudos del SERP a largo plazo, ni usarlos para entrenamiento/benchmarking. Solo persistir las referencias seleccionadas por el usuario y, cuando corresponda, el contenido extraído directamente de las páginas fuente destino.
5. **Integridad epistémica (no confundir estados):** la interfaz y el modelo de datos deben distinguir visual y estructuralmente entre:
   - **Resultado encontrado (candidato):** solo título/URL/snippet/abstract reportado por un buscador.
   - **Contenido extraído:** texto obtenido realmente de la página destino con `UrlExtractor` (conservando advertencias de truncamiento/parcialidad).
   - **Información verificada:** afirmación contrastada o validada manualmente; ningún resultado de búsqueda se marca como verificado automáticamente.

---

## 8. Dependencias futuras potenciales

| Fase | Dependencia nueva necesaria | Motivo | Validación pendiente |
| :--- | :---: | :--- | :--- |
| **Fase A (Crossref + BYO keys opcionales + `BudgetController` + Android Keystore)** | **Ninguna (`0`)** | `okhttp 4.10.0`, `moshi-kotlin 1.15.2`, `jsoup 1.18.3`, `room 2.7.0`, `work-runtime-ktx 2.10.0` y `coroutines 1.10.2` ya están compilados; Android Keystore es del SDK. | No requiere acción de `dependency-advisor` mientras no se añadan librerías. |
| **Opcional (preferencias cifradas / DataStore)** | `androidx-datastore-preferences` (ya en catálogo, comentada) | Guardar ajustes de canal/proveedores/límites (las claves seguirían protegidas con Android Keystore). | Si se activa en implementación futura, validar compatibilidad con `dependency-advisor`. |
| **Fase B (si se añade proxy backend)** | N/A en Android (reutiliza `OkHttp` + `Moshi`) | La app solo añadiría un `SearchProvider` HTTP apuntando al proxy. | Stack del backend se decidiría si se aprueba `DEC-04`. |
| **Extracción de PDF académicos (fuera de alcance actual)** | Pendiente de estudio aparte | `UrlExtractor` hoy no procesa `application/pdf`. | Evaluar en una acción independiente y validar con `dependency-advisor` / Play policy. |

> **Nota sobre `SEC-06` (Jsoup):** se mantiene `jsoup = 1.18.3` sin cambios conforme a la decisión diferida de Acción 02 (requiere Core Library Desugaring en `minSdk 24` para saltar a `1.23.x`/`1.24.1`).

---

## 9. Decisiones pendientes del propietario (`DEC-04` a `DEC-08`)

Ninguna de estas decisiones está aprobada todavía. Se presentan con opciones y recomendación técnica para desbloquear la siguiente acción:

| ID | Decisión | Opciones evaluadas | Recomendación técnica |
| :--- | :--- | :--- | :--- |
| **`DEC-04`** | ¿Backend propio o sin backend? | (a) Sin backend en Fase A + interfaz lista para proxy en Fase B; (b) Backend propio desde el inicio; (c) Solo cliente permanente. | **(a) Híbrida por fases:** empezar sin backend (`$0` fijo, rápido de probar en beta privada) dejando `SearchProvider` listo para proxy opcional después. |
| **`DEC-05`** | ¿Qué proveedores habilitar y con qué política de costes? | (a) Solo Crossref por defecto + OpenAlex opcional con clave BYO gratuita (`$1/día`); (b) Añadir Brave Search (tarjeta + ToS 3b); (c) Autoalojar SearXNG (VPS + mantenimiento). | **(a) para Fase A.** Evaluar (b) solo si la búsqueda web general es imprescindible y se revisa ToS 3b + proxy; evitar instancias públicas de SearXNG. |
| **`DEC-06`** | Límites operativos por sesión (consultas, páginas, tiempo, datos) | Propuesta de evaluación inicial (NO aprobada): hasta `20` URLs / `10` consultas académicas, `20` páginas extraídas, `10 min`, `25 MB` totales. | Adoptar inicialmente valores conservadores configurables (p. ej. `5–10` consultas, `10–20` páginas, `10 min`, `15–25 MB`, descarga de imágenes desactivada en lote) y medir en Moto G52 antes de ampliar. |
| **`DEC-07`** | Política de almacenamiento y conservación | (a) Separar `search_candidates` de `sources` extraídas con opción de purga/TTL de candidatos descartados; (b) Guardar todo en `sources` sin distinción; (c) No persistir candidatos tras cerrar la sesión. | **(a) Separación explícita mediante migración no destructiva `v2 -> v3`**, manteniendo `observeSummaryRows()` ligero y alineado con futuras restricciones ToS. |
| **`DEC-08`** | ¿Ejecución headless (WebView/Chromium) para SPAs/JS? | (a) No en `0.3.1.x` (etiquetar `JS_REQUIRED` y abrir en navegador manual); (b) WebView oculto bajo opt-in estricto. | **(a) NO en `0.3.1.x`:** protege RAM, batería, seguridad y predictibilidad en Moto G52. |

---

## 10. Propuesta de secuencia futura (NO aprobada ni iniciada)

Solo si el propietario aprueba `DEC-04`..`DEC-08`, la implementación podría dividirse en unidades pequeñas, verificables y reversibles en la rama `0.3.1.x`:

1. **Unidad A — Contrato y motores de descubrimiento puro (sin UI ni BD):** `SearchProvider`, `CandidateNormalizer`, `CandidateDeduplicator`, `CandidateRanker`, `BudgetController`, `CrossrefProvider` (y pruebas unitarias con `MockWebServer`/fixtures JSON).
2. **Unidad B — Migración Room `v2 -> v3` y soporte multi-fuente en `ResearchWorker`:** separar candidatos descubiertos de fuentes extraídas sin romper la extracción por URL manual existente.
3. **Unidad C — UI de consentimiento, progreso, resultados parciales y revisión manual de candidatos:** selector explícito de fuentes antes de extracción masiva y distinción visual entre *encontrado*, *extraído* y *no verificado*.
4. **Unidad D (opcional) — Proveedor BYO key para OpenAlex (`$1/día`)** cifrado con Android Keystore, y validación real de batería/RAM/latencia en Moto G52.

---

## 11. Verificación de cumplimiento del alcance de Acción 03

- [x] Se inspeccionó el código real de Research Hub (`ResearchWorker.kt`, `SourceEntity.kt`, `ResearchDatabase.kt`, `ResearchDao.kt`, `ResearchRepository.kt`, `UrlExtractor.kt`, `StructuredContentParser.kt`, `AppInfo.kt`, `app/build.gradle.kts`, `gradle/libs.versions.toml`).
- [x] Se investigaron condiciones 2026 de Brave Search API, SearXNG, OpenAlex y Crossref con fecha `2026-12-26`.
- [x] Se ejecutó una prueba real independiente contra OpenAlex sin clave (5/5 `429`) y Crossref público (5/5 `200`).
- [x] Se documentaron explícitamente las pruebas no ejecutadas y la distinción entre hechos, datos de proveedores, experimentos, hipótesis, recomendaciones y decisiones pendientes.
- [x] No se modificó ningún archivo de código (`app/src/...`), Gradle, versión, firma, workflow, roadmap, tag ni release.
- [x] No se ejecutaron commits ni pushes, ni se inició la siguiente acción.
