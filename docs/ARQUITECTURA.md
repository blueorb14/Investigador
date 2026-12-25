# Arquitectura — Research Hub

Este documento describe la arquitectura real del código fuente de **Research Hub** (`com.aistudio.researchhub.bhxkrn`, versión de aplicación `0.3.0.0.1` / `0.3.0.0.1.0.2026`, `versionCode = 13`). No incluye módulos ni responsabilidades planificadas que no existan en el repositorio.

---

## 1. Estructura de directorios

```text
.
├── app/
│   ├── build.gradle.kts                  # Configuración Android, versión, BuildConfig, signingConfigs y dependencias
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml       # Permisos, FileProvider y networkSecurityConfig
│       │   ├── java/com/example/
│       │   │   ├── AppInfo.kt            # Metadatos de aplicación y constante IS_BETA_CHANNEL
│       │   │   ├── MainActivity.kt       # Punto de entrada Compose y launcher SAF de importación
│       │   │   ├── model/                # Modelos de dominio y diagnósticos de extracción
│       │   │   ├── data/                 # Base de datos Room v2, entidades, DAO y repositorio
│       │   │   ├── engine/               # Validación URL, SSRF, extracción HTML, imágenes y WorkManager
│       │   │   ├── io/                   # Formato .rhub, Markdown, importación de texto y compartido
│       │   │   ├── updater/              # Cliente GitHub Releases, descarga/SHA-256, firma e instalador
│       │   │   └── ui/                   # ViewModel, navegación, tema Material 3, componentes y pantallas
│       │   └── res/
│       │       ├── drawable/             # Recursos vectoriales e imágenes de launcher/banner
│       │       ├── font/                 # Fuentes locales: source_serif_4, plus_jakarta_sans, jetbrains_mono
│       │       ├── mipmap-*/             # Iconos de aplicación por densidad
│       │       ├── values/               # strings.xml y themes.xml
│       │       └── xml/                  # backup_rules, data_extraction_rules, file_paths, network_security_config
│       └── test/
│           ├── java/com/example/         # 13 suites JVM/Robolectric + helper de pruebas de red
│           └── resources/
│               ├── robolectric.properties
│               └── regressions/          # Instantáneas HTML reales para pruebas de regresión
├── .github/
│   ├── ISSUE_TEMPLATE/bug_report.md      # Plantilla de reporte de errores
│   ├── PULL_REQUEST_TEMPLATE.md          # Plantilla de Pull Requests
│   ├── scripts/extract_release_meta.py   # Lectura de configuración y generación de metadatos/notas de Release
│   └── workflows/build-release-apk.yml   # Pipeline único de pruebas, compilación, validación y publicación
├── docs/                                 # Arquitectura, CI/CD, distribución, formato .rhub e informes por versión
├── README.md
├── CONTRIBUTING.md
├── SECURITY.md
└── CHANGELOG.md
```

---

## 2. Organización de la aplicación y navegación

- **`AppInfo.kt`**: centraliza constantes derivadas de `BuildConfig` (`PUBLIC_VERSION`, `FULL_VERSION`, `VERSION_CODE`, `REPO_OWNER`, `REPO_NAME`, `REPO_URL`), `RHUB_FORMAT_VERSION = "1.0"`, `MAX_EXTRACTED_TEXT_CHARS = 50_000` e `IS_BETA_CHANNEL = true`.
- **`MainActivity.kt`**: aloja `ResearchHubApp`, configura Material 3 (`ResearchTheme`) y gestiona el selector de documentos del sistema (Storage Access Framework) para importación.
- **`ui/navigation/AppDestination.kt`**: define las 5 secciones principales (`TopLevelDestination`: `HOME`, `NEW`, `HISTORY`, `LIBRARY`, `SETTINGS`) y la ruta de detalle `AppRoutes.DETAIL` (`research_detail/{researchId}`).
- **`ui/ResearchViewModel.kt`**: coordina las operaciones de interfaz sobre `AndroidViewModel`, exponiendo `StateFlow` reactivos para investigaciones (`researches`), tarea activa (`activeTask`) y estado del actualizador (`updaterState`). Gestiona la ejecución en primer plano y la delegación a `ResearchWorker` (WorkManager) cuando corresponde.
- **`ui/screens/`**:
  - `HomeScreen.kt`: panel principal, accesos rápidos y aviso descartable de actualización disponible.
  - `NewResearchScreen.kt`: creación de investigaciones y lanzamiento de extracción web.
  - `HistoryScreen.kt`: listado cronológico y filtrado.
  - `LibraryScreen.kt`: biblioteca de investigaciones guardadas.
  - `ResearchDetailScreen.kt`: vista documental en 5 apartados, imágenes locales, bloques de código, tablas y diagnóstico de extracción.
  - `SettingsScreen.kt`: comprobación/descarga/instalación de actualizaciones, permisos de orígenes desconocidos e información *Acerca de Research Hub*.
- **`ui/components/`**: `ResearchComponents.kt` (tarjetas y elementos reutilizables) y `StructuredTableView.kt` (renderizado paginado y desplazable de tablas estructuradas).
- **`ui/theme/`**: `Color.kt`, `Type.kt` y `Theme.kt` (Material 3 con fuentes locales `.ttf`).

---

## 3. Modelos de dominio (`model/`)

- **`ResearchModels.kt`**: define estados (`ResearchStatus`, `SourceInputType`, `SourceExtractionStatus`, `VerificationStatus`) y entidades de dominio (`ResearchSource`, `ResearchRecord`). Las fuentes extraídas no se marcan como verificadas factualmente de forma automática (`UNVERIFIED`).
- **`ExtractionDiagnostics.kt`**: modelos serializables con Moshi (`AuditDecision`, `LinkKind`, `ElementAuditEntry`, `TruncationInfo`, `ExtractedLink`, `ImageDownloadStatus`, `ExtractedImage`, `TableSection`, `TableCellAlign`, `TableCellData`, `TableRowData`, `StructuredTable`, `ExtractionDiagnostics`).

---

## 4. Persistencia y almacenamiento (`data/` e `io/`)

### Base de datos local (Room v2)
- **`ResearchDatabase.kt`**: base SQLite llamada `research_hub.db`, `version = 2`, `exportSchema = false`. Declara la migración explícita no destructiva **`MIGRATION_1_2`** (`ALTER TABLE sources ADD COLUMN extraction_diagnostics_json TEXT DEFAULT NULL`). No utiliza `fallbackToDestructiveMigration()`.
- **`ResearchEntity.kt` y `SourceEntity.kt`**: tablas locales de investigaciones y fuentes asociadas.
- **`ResearchWithSources.kt`**: relación Room y funciones de mapeo bidireccional (`toDomain()` / `toEntity()`).
- **`ResearchDao.kt`**: consultas reactivas (`Flow`), inserción, actualización y borrado en transacciones (`upsertWithSources`).
- **`ResearchRepository.kt`**: fachada entre `ResearchDao` y las capas `ui/` y `engine/`.

### Almacenamiento de archivos y preferencias
- **Imágenes locales:** guardadas bajo `applicationContext.filesDir/<RHUB_IMAGES_DIR_NAME>`.
- **Descargas temporales de APK:** almacenadas en `applicationContext.cacheDir/updates`.
- **Preferencias del actualizador (`UpdatePreferences.kt`):** `SharedPreferences` para intervalo de comprobación automática (24 h) y etiqueta de aviso descartada.
- **Limpieza de tokens heredados (`SecureTokenStore.kt`):** conserva únicamente comprobación y limpieza silenciosa de credenciales almacenadas por versiones anteriores (`hasToken()` / `clearToken()`).

### Entrada, salida y formato `.rhub` (`io/`)
- **`DocumentFormatter.kt`**: generación de Markdown estructurado y saneado de nombres de archivo.
- **`RhubModels.kt`**: modelos JSON de `manifest.json`, `entries`, `sources.json` y `metadata/info.json`.
- **`RhubFormatManager.kt`**: exportación e importación de archivos `.rhub` (ZIP v1.0) con validación de Zip Slip, anulación de rutas `localPath` externas, degradación coherente de `downloadStatus` y recálculo de contadores cuando una imagen no puede empaquetarse (o en `.rhub` heredados con `localPath = null`), y límites `MAX_ZIP_ENTRIES = 128`, `MAX_TOTAL_UNCOMPRESSED_BYTES = 25 MB` y `MAX_TOTAL_IMAGES_ARCHIVE_BYTES = 12 MB`.
- **`TextImportManager.kt`**: importación de `.rhub`, `.md`, `.json` y `.txt` con lectura incremental acotada (`MAX_IMPORT_BYTES = 5 MB`).
- **`ShareHelper.kt`**: copia al portapapeles, hoja de compartido del sistema vía `FileProvider`, resolución de nombres de URI y apertura de enlaces externos restringida a `http`/`https` (`isAllowedExternalScheme`).

---

## 5. Extracción de contenido (`engine/`)

- **`UrlValidator.kt`**: valida URLs introducidas por el usuario y devuelve resultados tipados (`UrlValidationResult`).
- **`UrlExtractor.kt`**: descarga HTML con `OkHttp` (protegido con `SafeDns` y `SafeRedirectInterceptor`) y coordina la selección y el parseo con `Jsoup`, devolviendo `ExtractionResult`.
- **`ContentContainerSelector.kt`**: identifica el contenedor principal del artículo y elimina ruido global preservando encabezados internos relevantes.
- **`StructuredContentParser.kt`**: extrae encabezados, párrafos, listas, enlaces/citas (`MAX_LINKS = 25`), tablas estructuradas (`MAX_TABLE_ROWS = 200`), bloques de código e imágenes (`MAX_IMAGES = 15`), registrando truncamientos y auditoría por elemento.
- **`CodeLanguageDetector.kt`**: detecta lenguajes de bloques de código basado en evidencia explícita y heurísticas estrictas, usando categoría neutral cuando no hay evidencia suficiente.
- **`ResearchWorker.kt`**: `CoroutineWorker` de WorkManager que ejecuta extracciones de URL y descarga de imágenes locales en segundo plano si la aplicación se minimiza.

---

## 6. Gestión de imágenes (`engine/ImageAssetManager.kt`)

- Solo admite URLs HTTP/HTTPS validadas mediante `NetworkSecurityGuard`.
- Comprueba `Content-Type` y magic bytes antes de aceptar imágenes raster y rechaza SVG u otros formatos no soportados.
- Aplica límites explícitos: **`MAX_IMAGE_BYTES = 3 MB`** por imagen y **`MAX_TOTAL_IMAGES_BYTES = 12 MB`** por investigación.
- Utiliza un cliente `OkHttp` configurado con `SafeDns` y `SafeRedirectInterceptor` (`allowLocalAddressesForTesting = false` por defecto).
- Las imágenes descargadas se empaquetan bajo `images/` al exportar a `.rhub` mediante `RhubFormatManager`.

---

## 7. Seguridad de red y transporte

- **`engine/NetworkSecurityGuard.kt`**: bloquea por defecto loopback (`127.0.0.0/8`, `::1`, `localhost`), direcciones no especificadas (`0.0.0.0/8`, `::`), redes privadas RFC 1918 (`10/8`, `172.16/12`, `192.168/16`), CGNAT (`100.64.0.0/10`), link-local/metadatos cloud (`169.254.0.0/16`, `fe80::/10`), IPv6 ULA (`fc00::/7`), multicast, IPv4 mapeadas en IPv6, hostnames numéricos/hexadecimales y credenciales embebidas en URL. Proveedor de `SafeDns` y `SafeRedirectInterceptor`.
- **`res/xml/network_security_config.xml`**: exige exclusivamente HTTPS (`cleartextTrafficPermitted="false"`) para `github.com`, `api.github.com` y `githubusercontent.com`. Mantiene `cleartextTrafficPermitted="true"` en `<base-config>` (junto con `usesCleartextTraffic="true"` en `AndroidManifest.xml`) únicamente para extraer páginas HTTP introducidas manualmente por el usuario.
- **`updater/GitHubUpdateClient.kt` (`GitHubHttpsRedirectInterceptor`)**: restringe las redirecciones de descarga del actualizador a dominios GitHub sobre HTTPS.
- **`io/ShareHelper.kt`**: `openExternalUrl()` admite únicamente los esquemas `http` y `https`.

---

## 8. Actualizador (`updater/`)

- **`GitHubReleaseModels.kt`**: modelos Moshi (`GitHubReleaseResponse`, `GitHubReleaseAsset`), `AvailableReleaseInfo`, `UpdateErrorKind` y `UpdateCheckResult`.
- **`GitHubUpdateClient.kt`**: consulta pública HTTPS a `api.github.com/repos/blueorb14/Investigador/releases?per_page=30` sin cabeceras `Authorization`, con lectura acotada en streaming (`MAX_RELEASES_JSON_BYTES = 4 MB` vía `readLimitedBodyText()`). Filtra `draft`, tags inválidos y URLs ajenas al repositorio. Su constructor mantiene `allowPrereleases = false` por defecto; `ResearchViewModel` pasa `allowPrereleases = AppInfo.IS_BETA_CHANNEL` (`true`) para descubrir builds BETA publicadas con `prerelease: true`.
- **`VersionComparator.kt`**: compara versiones de 6 y 7 segmentos y genera etiquetas de visualización (`displayVersionLabel`).
- **`ApkUpdateModels.kt`**: estados sellados y enumeraciones (`CompatibilityStatus`, `ApkCompatibilityReport`, `Sha256VerificationResult`, `UpdateDownloadState`, `LaunchInstallResult`).
- **`ApkUpdateDownloader.kt`**: descarga en `cacheDir/updates` con progreso, cancelación, soporte de reanudación, verificación de tamaño (`MAX_APK_BYTES = 150 MB`) y SHA-256 (descarga `.sha256` acotada a `MAX_SHA256_BYTES = 64 KB`).
- **`ApkInstallerHelper.kt`**: inspecciona `applicationId`, `versionCode` y certificado del APK descargado, comprueba `canRequestPackageInstalls()` y lanza el instalador nativo vía `FileProvider` (siempre con confirmación manual).
- **`SigningInfoHelper.kt`**: obtiene la huella SHA-256 del certificado instalado.
- **`UpdatePreferences.kt`**: gestiona el intervalo automático de 24 h y el aviso descartado.
- **`SecureTokenStore.kt`**: utilidad de compatibilidad dedicada únicamente a detectar y eliminar tokens heredados.

---

## 9. Relación entre capas principales

```text
  MainActivity / Compose Screens (ui/screens, ui/components, ui/navigation)
                       │
                       ▼
              ResearchViewModel (ui/)
      ┌────────────────┼────────────────┬────────────────────┐
      ▼                ▼                ▼                    ▼
ResearchRepository   engine/           io/               updater/
   (data/)      UrlExtractor      RhubFormatManager   GitHubUpdateClient
      │         Parser / Code     TextImportManager   ApkUpdateDownloader
      ▼         ImageAssetMgr     DocumentFormatter   ApkInstallerHelper
ResearchDatabase NetSecurityGuard ShareHelper         VersionComparator
 (Room v2 SQLite) ResearchWorker                      UpdatePreferences
      │              │                                SecureTokenStore
      └──────┬───────┘
             ▼
          model/ (ResearchModels, ExtractionDiagnostics)
```

---

## 10. Pruebas automatizadas (`app/src/test/`)

Existen **13 suites** (**89 pruebas `@Test`**) JVM/Robolectric (sin ejecución de pruebas instrumentadas ni emulador en este entorno):

- `ResearchHubCoreTest.kt`, `ResearchHubPersistenceTest.kt`, `ExampleRobolectricTest.kt`
- `ExtractionUpgradeTest.kt`, `ExtractionAudit021Test.kt`
- `CodeBlockExtraction0211Test.kt`, `ImageExtraction0212Test.kt`, `TableExtraction0213Test.kt`, `CodeAndRegression0214Test.kt`
- `UpdaterWorkflowTest.kt`, `ApkUpdateDownloaderTest.kt`, `Updater02141Test.kt`
- `Security03Test.kt`
- Utilidad compartida: `engine/UrlExtractionTestHelper.kt`
- Instantáneas HTML de regresión: `resources/regressions/` (`mdn_img.html`, `nist_pqc.html`, `owasp_pqc.html`, `rwth_intro.html`).
