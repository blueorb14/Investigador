# Informe de implementación — Research Hub `0.1.1.1.0.2026`

- **Versión interna completa:** `0.1.1.1.0.2026`
- **Versión pública:** `0.1.1.1`
- **versionCode:** `3` (incrementado desde `2`)
- **applicationId:** `com.aistudio.researchhub.bhxkrn` (sin cambios)
- **Repositorio objetivo:** `blueorb14/Investigador` (privado)
- **Base de datos Room y formato RHUB:** sin cambios.
- **Informes previos preservados:** `docs/IMPLEMENTATION_REPORT_0.1.md` y `docs/IMPLEMENTATION_REPORT_0.1.1.md`.

---

## 1. Auditoría de firma y compatibilidad

- `debug.keystore` presente localmente (`2650` bytes; excluido de Git; `debug.keystore.base64` añadido también a `.gitignore`).
- **Certificado verificado (`androiddebugkey`):**
  - DN: `CN=Android Debug, O=Android, C=US`
  - SHA-256: `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`
  - SHA-1: `f45ee176f1e8845ea1d95c34a0e0a615bbce682b`
  - Vigencia: `23 Dec 2026` → `11 May 2054`
- **APKs auditados:** `dist/ResearchHub-v0.1-debug.apk`, `dist/ResearchHub-v0.1.1-debug.apk` y el nuevo `dist/ResearchHub-v0.1.1.1-debug.apk` comparten **exactamente** la misma huella SHA-256.
- **Fallo crítico encontrado en el workflow anterior:** generaba un `debug.keystore` aleatorio con `keytool -genkeypair` en cada ejecución de CI, lo cual producía APKs incompatibles con las instalaciones existentes (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). Corregido: ahora exige `ANDROID_DEBUG_KEYSTORE_BASE64`, verifica opcionalmente `ANDROID_EXPECTED_CERT_SHA256` y **aborta** si falta el secret en lugar de crear una clave nueva.

## 2. Archivos creados y modificados

- **Creados:**
  - `.github/scripts/extract_release_meta.py` (lector dinámico de `app/build.gradle.kts`, generador de tag único, `build-metadata.json`, `.sha256` y `release-notes.md`).
  - `app/src/test/java/com/example/UpdaterWorkflowTest.kt` (3 pruebas del flujo CI/CD y actualizador).
  - `docs/CI_CD_GITHUB_ACTIONS.md` (guía exacta de configuración de Secrets, permisos y alternativa Release permanente).
  - `docs/IMPLEMENTATION_REPORT_0.1.1.1.md`.
- **Modificados:**
  - `.github/workflows/build-release-apk.yml` (`push` a `main`, pruebas antes de compilar, firma persistente desde Secrets, verificación `aapt2`/`apksigner`, tag único no sobrescribible, notas dinámicas, Artifacts por 30 días, limpieza del keystore temporal).
  - `app/build.gradle.kts` (`versionCode = 3`, `versionName = "0.1.1.1"`, `FULL_VERSION = "0.1.1.1.0.2026"`, `PUBLIC_VERSION = "0.1.1.1"`; `signingConfigs` y dependencias intactas).
  - `app/src/main/java/com/example/updater/GitHubReleaseModels.kt` (campos opcionales `apkSha256`, `releaseVersionCode`, `releaseApplicationId`, `certSha256`, `compatibilityWarning`).
  - `app/src/main/java/com/example/updater/GitHubUpdateClient.kt` (`ReleaseMetadataParser`, `per_page=30`, allow-list de URL del repositorio, desempate determinista por `versionCode` y `published_at`, detección de `versionCode` superior aunque coincida `FULL_VERSION`).
  - `app/src/main/java/com/example/ui/screens/SettingsScreen.kt` (líneas informativas de `versionCode`, SHA-256 abreviado y alerta de compatibilidad dentro de la tarjeta existente).
  - `.gitignore` (`debug.keystore.base64` añadido).
  - `CHANGELOG.md`, `README.md`, `docs/DISTRIBUCION.md`.

## 3. Pruebas y validación ejecutadas

- **`compile_applet`:** `BUILD SUCCESSFUL`.
- **`./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain`:** `BUILD SUCCESSFUL` (**20/20 pruebas superadas, 0 fallos, 0 errores, 0 omitidas**):
  - `UpdaterWorkflowTest`: **3/3 OK** (tags únicos CI, parser de metadatos dinámicos + compatibilidad + allow-list URL, Bearer header + desempate por `versionCode` + detección con misma `FULL_VERSION`).
  - `ExtractionUpgradeTest`: **8/8 OK**.
  - `ResearchHubCoreTest`: **5/5 OK**.
  - `ResearchHubPersistenceTest`: **2/2 OK** (incluye `MIGRATION_1_2`).
  - `ExampleRobolectricTest`: **1/1 OK**.
  - `ExampleUnitTest`: **1/1 OK**.
- **Dry-run local de `.github/scripts/extract_release_meta.py`:** `read-config` y `generate-release` ejecutados correctamente contra `dist/ResearchHub-v0.1.1.1-debug.apk`, produciendo tag `v0.1.1.1.0.2026-vc3-local`, `build-metadata.json`, `.sha256` y `release-notes.md` sin valores escritos de forma fija (con el conteo real `20/20 superadas`).
- **APK verificado:**
  - Ruta: `dist/ResearchHub-v0.1.1.1-debug.apk` (respaldos `v0.1` y `v0.1.1` conservados).
  - Tamaño: `22297522` bytes (`21.26 MiB` aprox.).
  - SHA-256: `cea13ed2c92dde924fb3c47730a584bb1fb334f5c193ae3218fc9748fde69232`.
  - `aapt2`: `package='com.aistudio.researchhub.bhxkrn'`, `versionCode='3'`, `versionName='0.1.1.1'`, `minSdkVersion='24'`, `targetSdkVersion='37'`, único permiso `android.permission.INTERNET`.
  - `apksigner`: APK Signature Scheme v2 verificada, DN `CN=Android Debug, O=Android, C=US`, cert SHA-256 `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`.
  - `BuildConfig.java`: `VERSION_CODE = 3`, `VERSION_NAME = "0.1.1.1"`, `FULL_VERSION = "0.1.1.1.0.2026"`, `PUBLIC_VERSION = "0.1.1.1"`.

## 4. Limitaciones reales y pasos pendientes para el propietario

1. **No se ejecutó un `push` ni una corrida real de GitHub Actions** en `blueorb14/Investigador` porque este entorno aislado carece de `.git`, CLI `gh` y credenciales/secrets de GitHub. **Por tanto, la automatización de extremo a extremo está implementada y probada localmente, pero aún NO demostrada en una ejecución real de GitHub.**
2. **No estaba instalado el módulo Python `yaml` (`PyYAML`)**, por lo que no se ejecutó validación automática de sintaxis YAML en el contenedor (se revisó manualmente la indentación y estructura).
3. **Configuración manual requerida por el propietario en GitHub** (ver `docs/CI_CD_GITHUB_ACTIONS.md`):
   - Crear secret `ANDROID_DEBUG_KEYSTORE_BASE64` con el Base64 de su `debug.keystore` actual.
   - Crear secret recomendado `ANDROID_EXPECTED_CERT_SHA256` = `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`.
   - Habilitar **Read and write permissions** en *Settings → Actions → General → Workflow permissions*.
   - Subir los archivos del proyecto a la rama `main` y confirmar en *Actions* y *Releases* la primera ejecución real.
4. **Cumplimiento Google Play Creator Program:** el actualizador sigue sin declarar `REQUEST_INSTALL_PACKAGES` y abre la release en el navegador con `Intent.ACTION_VIEW` tras mostrar SHA-256, `versionCode` y avisos de compatibilidad.
