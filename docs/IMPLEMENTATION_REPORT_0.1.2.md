# Informe de implementación — Research Hub `0.1.2.0.0.2026`

1. **Versión:** `0.1.2` (`FULL_VERSION = "0.1.2.0.0.2026"`, `versionCode = 5`, `applicationId = "com.aistudio.researchhub.bhxkrn"`).
2. **Objetivo de esta etapa:** reparar el sistema de actualización interna implementando descarga autenticada directa desde GitHub Releases privados, progreso/pausa/reanudación, verificación `.sha256` local, inspección previa de compatibilidad de paquete/versión/firma y lanzamiento del instalador nativo de Android mediante `FileProvider` (siempre con confirmación del usuario).
3. **Archivos creados/modificados:**
   - `app/build.gradle.kts` — actualización a `versionCode = 5`, `versionName = "0.1.2"`, `PUBLIC_VERSION = "0.1.2"`, `FULL_VERSION = "0.1.2.0.0.2026"` (sin tocar `applicationId` ni `signingConfigs`).
   - `app/src/main/AndroidManifest.xml` — añadido `<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />`.
   - `app/src/main/res/xml/file_paths.xml` — añadida ruta `<cache-path name="updates" path="updates/" />` para `FileProvider`.
   - `app/src/main/java/com/example/updater/GitHubReleaseModels.kt` — campos `sha256AssetId`, `sha256AssetName`, `sha256DownloadUrl`.
   - `app/src/main/java/com/example/updater/GitHubUpdateClient.kt` — detección del asset `.sha256` adjunto y actualización de documentación.
   - `app/src/main/java/com/example/updater/ApkUpdateModels.kt` — estados sellados (`UpdateDownloadState`, `ApkCompatibilityReport`, `Sha256VerificationResult`, `LaunchInstallResult`).
   - `app/src/main/java/com/example/updater/ApkUpdateDownloader.kt` — descarga autenticada vía API de GitHub (`Accept: application/octet-stream`), progreso, cancelación, reanudación por `Range` (`206`), respaldo `200 OK` / `416`, verificación `.sha256` (o notas de release), eliminación de archivos inválidos y limpieza de temporales.
   - `app/src/main/java/com/example/updater/ApkInstallerHelper.kt` — validación de `PackageInfo` (`applicationId`, `longVersionCode`, certificado SHA-256), `canRequestPackageInstalls()`, intent de ajustes de fuentes desconocidas e intent nativo `Intent.ACTION_VIEW` (`application/vnd.android.package-archive`) con `FileProvider`.
   - `app/src/main/java/com/example/ui/ResearchViewModel.kt` — integración de descarga, reanudación, pausa, descarte, refresh de permisos e instalación.
   - `app/src/main/java/com/example/MainActivity.kt` — conexión de callbacks a `SettingsScreen`.
   - `app/src/main/java/com/example/ui/screens/SettingsScreen.kt` — panel de progreso, pausa/reanudar, verificación SHA-256, diagnóstico de compatibilidad, permiso de apps desconocidas, botón **`Instalar actualización`**, enlace alternativo a GitHub y aviso de distribución.
   - `app/src/test/java/com/example/ApkUpdateDownloaderTest.kt` — 9 pruebas unitarias del flujo completo.
   - `CHANGELOG.md`, `README.md`, `docs/DISTRIBUCION.md`.
4. **Pruebas verificadas (`./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain`):** **`BUILD SUCCESSFUL` — 29/29 pruebas superadas (0 fallos, 0 errores, 0 omitidas):**
   - `ApkUpdateDownloaderTest`: **9/9 OK**
   - `ExtractionUpgradeTest`: **8/8 OK**
   - `ResearchHubCoreTest`: **5/5 OK**
   - `UpdaterWorkflowTest`: **3/3 OK**
   - `ResearchHubPersistenceTest`: **2/2 OK**
   - `ExampleRobolectricTest`: **1/1 OK**
   - `ExampleUnitTest`: **1/1 OK**
5. **Verificación del APK generado:**
   - **Ruta:** `dist/ResearchHub-v0.1.2-debug.apk` (**Debug**, no Release)
   - **Tamaño:** `22363134` bytes (`21.33 MiB`)
   - **SHA-256 del archivo:** `fbf5f7b449371a386f3197518f5268f39835c8749c871f36fa6f6af5482710e1`
   - **Metadatos (`aapt2 dump badging`):** `package='com.aistudio.researchhub.bhxkrn'`, `versionCode='5'`, `versionName='0.1.2'`, `minSdkVersion='24'`, `targetSdkVersion='37'`
   - **Permisos fusionados (`aapt2 dump permissions`):** `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`
   - **Firma (`apksigner verify --print-certs`):** V2 Signer `CN=Android Debug, O=Android, C=US`, SHA-256 **`19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`** (idéntica a `v0.1` y `v0.1.1.2`).
6. **Limitaciones y avisos pendientes:**
   - **Google Play Creator Program:** declarar `REQUEST_INSTALL_PACKAGES` e implementar descarga/instalación de APKs hace que esta compilación **no sea elegible para Google Play Creator Program**; su propósito es distribución privada en GitHub Releases.
   - **Pruebas en dispositivo real:** no se ejecutó instalación ni actualización física en un dispositivo Android físico (no hay dispositivo/emulador disponible en este entorno).
   - **GitHub Releases:** no se realizó `push`, `tag` ni publicación desde este entorno (sin `.git`, `gh` ni credenciales).
   - **Siguiente etapa del roadmap (`0.1.3`):** importación y extracción de PDF (evaluar dependencias y memoria antes de añadir librerías).
