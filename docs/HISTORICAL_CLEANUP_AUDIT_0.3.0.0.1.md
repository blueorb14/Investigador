# Auditoría histórica y limpieza de residuos — Research Hub `0.3.0.0.1`

- **Versión anterior:** `0.3` (`0.3.0.0.0.2026`, `versionCode = 12`)
- **Versión nueva:** `0.3.0.0.1` (`0.3.0.0.1.0.2026`, `versionCode = 13`)
- **Repositorio objetivo:** `blueorb14/Investigador`
- **applicationId:** `com.aistudio.researchhub.bhxkrn`
- **Respaldo previo verificable:** `backups/research_hub_0.3_pre_03001_backup.zip` (`129` entradas, `1,330,563` bytes, SHA-256 `99040c0240fba4be3ac6dd344ffaa90320cc80a3feaa9e94997af69559a39bde`, `testzip=OK`)

---

## 1. Versiones históricas examinadas
A partir de los informes en `docs/`, `CHANGELOG.md`, los respaldos locales en `backups/` y los APK presentes en disco:
`0.1` (`vc1`), `0.1.1`, `0.1.1.1`, `0.1.1.2`, `0.1.2`, `0.2.1`, `0.2.1.1`, `0.2.1.2`, `0.2.1.3`, `0.2.1.4` (`vc10`), `0.2.1.4.1` (`vc11`) y `0.3` (`vc12`).

## 2. Commits, ramas y tags revisados
- **Limitación del entorno:** el contenedor actual **no incluye directorio `.git`, CLI `gh` ni acceso autenticado a GitHub** (`HTTP 404` sin autenticar).
- Por tanto, **no fue posible inspeccionar commits, ramas remotas, tags, Releases ni Actions Artifacts alojados en GitHub**. No se afirma que el historial Git esté limpio.

## 3. Cantidad de archivos inspeccionados
- **`132` archivos** del proyecto analizados (excluyendo cachés de compilación `.gradle/` y `build/`), más inspección interna de:
  - `2` respaldos ZIP históricos (`111` y `122` entradas respectivamente, `testzip=OK`).
  - `3` APK históricos preservados + `1` APK nuevo `0.3.0.0.1`.
  - Referencias cruzadas en Kotlin, XML, Gradle, Markdown, YAML y Python.
  - `16` dependencias activas en `app/build.gradle.kts` (`16/16` en uso real).

## 4. Clasificación de hallazgos y residuos encontrados

### Categoría C — Residuos eliminables confirmados
| Elemento | Antes | Después | Justificación verificada |
| --- | --- | --- | --- |
| `.github/scripts/__pycache__/extract_release_meta.cpython-311.pyc` | Presente (`16,447` B) y no ignorado en `.gitignore` | **Eliminado** (junto con el directorio vacío `__pycache__/`) y añadido `__pycache__/`, `*.pyc`, `*.pyo` a `.gitignore` | Caché de bytecode Python generada localmente; innecesaria para CI/CD y reproducción. |
| `GitHubRepoResponse` en `GitHubReleaseModels.kt` | Presente (6 líneas + adaptador Moshi generado por KSP) | **Eliminado** | Modelo heredado del antiguo endpoint de validación PAT; `0` referencias en todo el proyecto. |
| Métodos de escritura/cifrado en `SecureTokenStore.kt` (`saveToken`, `getToken`, `getOrCreateSecretKey`, `getExistingSecretKey`, `TRANSFORMATION`, `GCM_TAG_BITS`) | Presentes (`116` líneas totales) | **Eliminados** (archivo reducido a `47` líneas) | Nunca se invocan desde `0.2.1.4.1`. Se conservan intactos `hasToken()` y `clearToken()` para borrar silenciosamente tokens y claves Keystore heredados (`<= 0.2.1.4`). |
| `app/src/main/res/values/colors.xml` | Presente (`7` colores plantilla Material 2: `purple_*`, `teal_*`, `black`, `white`) | **Eliminado** | `0` referencias en XML o Kotlin (`themes.xml` usa `android:Theme.DeviceDefault.NoActionBar`; la UI usa Material 3 Compose `Color.kt`). |
| `app/src/test/java/com/example/ExampleUnitTest.kt` | Presente (`assertEquals(4, 2 + 2)`) | **Eliminado** | Test de plantilla inicial sin cobertura real ni referencias. |

### Categoría A — Necesarios (conservados)
- Todo el código de producción en `app/src/main/java/**` (incl. `SecureTokenStore.hasToken()`/`clearToken()`, `NetworkSecurityGuard`, `MIGRATION_1_2` de Room v2, `.rhub` v1.0, `CodeLanguageDetector`, `StructuredContentParser`, `ImageAssetManager`, `StructuredTableView`, `GitHubUpdateClient`, `ApkUpdateDownloader`, `UpdatePreferences`).
- Todos los drawables referenciados: `ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `ic_research_hub_icon_1798084627066.jpg` (referenciado por `ic_launcher_foreground.xml`), `img_research_banner_1798084626504.jpg` (referenciado por `HomeScreen.kt`).
- Fuentes locales: `jetbrains_mono.ttf`, `plus_jakarta_sans.ttf`, `source_serif_4.ttf`.
- XML activos: `backup_rules.xml`, `data_extraction_rules.xml` (aún protegen `research_hub_secure_token.xml` hasta el primer arranque tras actualizar), `file_paths.xml`, `network_security_config.xml`.
- Fixtures HTML reales (`mdn_img.html`, `nist_pqc.html`, `owasp_pqc.html`, `rwth_intro.html`), `ExampleRobolectricTest.kt` (valida `R.string.app_name`), y todas las pruebas de regresión.
- `.github/workflows/build-release-apk.yml` y `.github/scripts/extract_release_meta.py`.

### Categoría B — Obsoletos pero necesarios conservar
- Todos los informes históricos `docs/IMPLEMENTATION_REPORT_*.md`, `docs/SECURITY_AUDIT_0.3.md` y entradas previas en `CHANGELOG.md`.
- Todos los respaldos ZIP históricos:
  - `backups/research_hub_0.2.1.1_baseline_backup.zip` (`22,826,003` B, SHA-256 `8b3a98b77086ea290565d84c5af5a7417362ea5abba3e2ca8327eebae68d731e`, `111` entradas, `testzip=OK`).
  - `backups/research_hub_0.2.1.4_pre_02141_backup.zip` (`1,308,737` B, SHA-256 `be415102750af601d1f3c033c0f4e8956cc4ff433b926d8f7d546241b24cd58e`, `122` entradas, `testzip=OK`).
  - `backups/research_hub_0.3_pre_03001_backup.zip` (`1,330,563` B, SHA-256 `99040c0240fba4be3ac6dd344ffaa90320cc80a3feaa9e94997af69559a39bde`, `129` entradas, `testzip=OK`).
- Todos los APK históricos preservados (tabla en sección 8).

### Categoría D — Sensibles locales (ignorados en `.gitignore`, nunca mostrados ni incluidos en backups nuevos)
- `.env` (`1` B, excluido en `.gitignore`).
- `debug.keystore` (`2,650` B, excluido en `.gitignore`).
- `debug.keystore.base64` (`3,536` B, excluido en `.gitignore`).
- *Nota:* en los archivos rastreables del código, pruebas y documentación se confirmó **`0` tokens reales (`ghp_`/`github_pat_`), `0` claves privadas, `0` correos personales reales y `0` rutas de usuario locales.** (La única coincidencia del regex de correo fue el literal sintético de prueba `pass@github.com` dentro de `https://user:pass@github.com/app.apk` en `Security03Test.kt`.)

### Categoría E — Dudosos (conservados sin eliminar)
- `app/src/main/java/com/example/engine/ResearchWorker.kt` (`CoroutineWorker` completo y válido, actualmente sin llamadas `enqueue` desde `ResearchViewModel`; se conserva porque mantiene viva la opción de extracción en segundo plano con WorkManager y `work.runtime.ktx`).
- `app/src/androidTest/java/com/example/ExampleInstrumentedTest.kt` (plantilla instrumentada no ejecutable en este entorno sin emulador, útil si se corre fuera de AI Studio).
- Dependencias comentadas de plantilla en `app/build.gradle.kts` / `gradle/libs.versions.toml` (se dejan comentadas según convención del entorno).
- `.env.example` (plantilla comentada inocua usada por Secrets Gradle Plugin).

## 5. Archivos eliminados y modificados (resumen antes/después)
- **Eliminados (3 archivos + 1 carpeta vacía):**
  1. `.github/scripts/__pycache__/extract_release_meta.cpython-311.pyc` (+ carpeta `__pycache__/`)
  2. `app/src/main/res/values/colors.xml`
  3. `app/src/test/java/com/example/ExampleUnitTest.kt`
- **Limpiados quirúrgicamente (3 archivos):**
  1. `app/src/main/java/com/example/updater/GitHubReleaseModels.kt` (retirado `GitHubRepoResponse`)
  2. `app/src/main/java/com/example/updater/SecureTokenStore.kt` (retirado código muerto de cifrado/lectura; conservado borrado heredado)
  3. `.gitignore` (añadidos `__pycache__/`, `*.pyc`, `*.pyo`)

## 6. Archivos conservados por compatibilidad histórica
- `ResearchDatabase.kt` (`MIGRATION_1_2` v1 → v2), `RhubFormatManager.kt` / `RhubModels.kt` (formato `.rhub` v1.0), `StructuredTableView.kt` (`parseMarkdownTable()` para registros previos a `0.2.1.3`), `SecureTokenStore.hasToken()`/`clearToken()`, `backup_rules.xml`, `data_extraction_rules.xml`, todos los respaldos y todos los APK históricos.

## 7. Posibles exposiciones sensibles y estado
- **Archivos locales actuales:** `0` credenciales reales expuestas en código fuente, pruebas, documentación ni APKs. Los archivos `debug.keystore*` y `.env` permanecen exclusivamente locales e ignorados por `.gitignore`.
- **Backup `0.2.1.1`:** contiene `.build-outputs/app-debug.apk` (APK v0.1) y `.env.example` (solo comentarios), sin secretos ni keystores privados.
- **Historial Git:** no auditable desde este entorno (sin `.git`). Sigue pendiente ejecutar `gitleaks detect --source . --verbose` en el equipo del propietario antes de hacer público el repositorio.

## 8. Inventario verificable de APK preservados y nuevo APK

| Archivo | Estado | `versionName` | `versionCode` | Tamaño (bytes) | SHA-256 | Certificado V2 SHA-256 |
| --- | --- | --- | --- | ---: | --- | --- |
| `.build-outputs/app-debug.apk` | **Preservado (UNCHANGED)** | `0.1` | `1` | `22,248,366` | `ef7af8c679cfeee89c4235ca6d18c53e6a4fa58921a10053d37feeb2dcc37589` | `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7` |
| `dist/ResearchHub-v0.2.1.4.1-debug.apk` | **Preservado (UNCHANGED)** | `0.2.1.4.1` | `11` | `22,494,206` | `ba446240bfb1eda9d1182bfb9075c748848958e3650a26dc624ef3efc0906914` | `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7` |
| `dist/ResearchHub-v0.3-debug.apk` | **Preservado (UNCHANGED)** | `0.3` | `12` | `22,511,135` | `0e633ce2fff45d9e293a9259c24b90bd8c2c7978d3e064d4f5a4282827d175e6` | `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7` |
| `dist/ResearchHub-v0.3.0.0.1-debug.apk` | **Nueva compilación** | `0.3.0.0.1` | `13` | `22,494,491` | `ac4114369b5f41a227a29a3c312ffbb7a318781c6b69f6455a284ce016fd9b8a` | `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7` |

- Todos comparten `applicationId = com.aistudio.researchhub.bhxkrn` y la misma firma Debug V2 (`CN=Android Debug, O=Android, C=US`).
- El APK `0.3.0.0.1` pesa **`16,644` bytes menos** que `0.3` y contiene `0` entradas sospechosas.

## 9. Cambios en dependencias y configuraciones
- **Dependencias:** sin eliminaciones ni adiciones; las `16` dependencias activas en `app/build.gradle.kts` tienen uso confirmado.
- **Versionado (`app/build.gradle.kts`):** `versionCode = 13`, `versionName = "0.3.0.0.1"`, `FULL_VERSION = "0.3.0.0.1.0.2026"`, `PUBLIC_VERSION = "0.3.0.0.1"`.
- **`.gitignore`:** añadidas reglas `__pycache__/`, `*.pyc`, `*.pyo`.

## 10. Pruebas ejecutadas (`./gradlew :app:testDebugUnitTest :app:assembleDebug`)
- **Resultado global:** **`80/80` pruebas exitosas (`0` fallos, `0` errores, `0` omitidas)** — `ExampleUnitTest` (`2 + 2 = 4`) fue sustituido por el nuevo test real `16 - legacy token cleaner removes stored token prefs safely` en `Updater02141Test`.
- **Desglose por suite:**
  - `ApkUpdateDownloaderTest`: `9/9`
  - `CodeAndRegression0214Test`: `3/3`
  - `CodeBlockExtraction0211Test`: `7/7`
  - `ExampleRobolectricTest`: `1/1`
  - `ExtractionAudit021Test`: `9/9`
  - `ExtractionUpgradeTest`: `8/8`
  - `ImageExtraction0212Test`: `4/4`
  - `ResearchHubCoreTest`: `5/5`
  - `ResearchHubPersistenceTest`: `2/2`
  - `Security03Test`: `9/9`
  - `TableExtraction0213Test`: `4/4`
  - `Updater02141Test`: `16/16`
  - `UpdaterWorkflowTest`: `3/3`

## 11. Errores o riesgos pendientes
- **`ResearchWorker.kt` (Categoría E):** implementado pero actualmente no encolado desde la UI; decidir si se reactiva para extracciones en segundo plano o se retira en una versión futura.
- **Fijación de SHA en GitHub Actions:** etiquetas mutables `@v4`/`@v2` pendientes de fijación desde GitHub.
- **Política `prerelease: true` en CI:** sigue pendiente decisión del propietario respecto al filtro estable del actualizador.
- **`LICENSE`:** ausente por política (no se creó ninguna licencia).
- **Validación física pendiente:** pruebas en dispositivo Android físico y descarga E2E tras publicar el repositorio.

## 12. Limitaciones de la auditoría
- Sin `.git`, sin CLI `gh`, sin acceso autenticado a GitHub (no se auditaron commits, ramas, tags, Releases ni artifacts remotos).
- Sin dispositivo físico ni ADB (no se ejecutaron pruebas instrumentadas ni validación táctil/visual en un dispositivo Android físico).
