# Informe de implementación — Research Hub `0.1.1.2.0.2026`

1. **Versión final:** `0.1.1.2` (`FULL_VERSION = "0.1.1.2.0.2026"`).
2. **`versionCode`:** `4` (el proyecto ya estaba en `3` tras `0.1.1.1`; no se redujo nunca y supera a `v0.1` que tenía `versionCode = 1`).
3. **`applicationId`:** `com.aistudio.researchhub.bhxkrn` (conservado; `namespace = "com.example"` sin cambios).
4. **Funciones recuperadas/verificadas tras inspección:** el árbol de código conservaba íntegras todas las implementaciones de `v0.1`, `v0.1.1` y `v0.1.1.1` (Room v2 + `MIGRATION_1_2`, `ContentContainerSelector`, `StructuredContentParser`, `ExtractionDiagnostics`, `.rhub`, Zip Slip, `SecureTokenStore`, `GitHubUpdateClient`, CI/CD y pruebas). Se completó la verificación real del certificado de firma en el dispositivo (`SigningInfoHelper`), la etiqueta legible de versión (`displayVersionLabel`), la captura de `apkAssetId` en GitHub Releases y el soporte exacto de etiquetas `v0.1.1.2` en `extract_release_meta.py`.
5. **Funciones conservadas:** interfaz Compose Material 3 en español, 5 secciones principales, vista de investigación en 5 apartados, Room v2 no destructivo, Historial y Biblioteca, extracción real con OkHttp + Jsoup, cancelación y diagnóstico, importación/exportación `.rhub`/`.md`/`.json`/`.txt`, protección Zip Slip, SAF + `FileProvider`, fuentes locales, icono adaptativo y actualizador cifrado con Android Keystore (AES-256-GCM).
6. **Problemas corregidos / decisiones técnicas y causas:**
   - El actualizador no comprobaba si el certificado de la Release coincidía con el de la APK instalada (`SigningInfoHelper` + verificación en `ReleaseMetadataParser.evaluateCompatibilityWarning`).
   - El actualizador mostraba el tag técnico completo en lugar de la versión legible (`VersionComparator.displayVersionLabel()`).
   - `extract_release_meta.py` ignoraba el nombre exacto de la etiqueta cuando se disparaba por `push` de tag (`GITHUB_REF_TYPE == "tag"`).
   - **No existe keystore Release (`.jks`)** en el entorno; se mantuvo la firma Debug existente (`debug.keystore`) porque generar una firma nueva rompería la actualización directa sobre `v0.1`.
   - **`minSdk`:** el proyecto mantiene `minSdk = 24` (Android 7.0) de la base verificada y `targetSdk = 37` (compatible con Android 13 y versiones recientes). No se elevó a API 33 para no alterar la configuración base ya probada.
7. **Resultado de pruebas (`./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain`):** **`BUILD SUCCESSFUL` — 20/20 pruebas superadas (0 fallos, 0 errores, 0 omitidas):**
   - `UpdaterWorkflowTest`: **3/3 OK** (tags `v0.1.1.2` y CI únicos, `displayVersionLabel`, `apkAssetId`, detección `v0.1 -> v0.1.1.2`, compatibilidad/incompatibilidad de certificado, allow-list de URL y cabecera `Authorization: Bearer`).
   - `ExtractionUpgradeTest`: **8/8 OK**.
   - `ResearchHubCoreTest`: **5/5 OK** (incluye URL, HTML, `.rhub`, Zip Slip y comparador).
   - `ResearchHubPersistenceTest`: **2/2 OK** (incluye CRUD y `MIGRATION_1_2` real de Room).
   - `ExampleRobolectricTest`: **1/1 OK**.
   - `ExampleUnitTest`: **1/1 OK**.
   - Validación `extract_release_meta.py` con `GITHUB_REF_TYPE=tag GITHUB_REF_NAME=v0.1.1.2`: **OK** (`release_tag: "v0.1.1.2"`, `apk_name: "ResearchHub-v0.1.1.2-debug.apk"`).
   - *No ejecutadas:* pruebas en dispositivo Android físico (no disponible en este entorno) ni descarga real de Release privada desde GitHub (sin credenciales ni repo publicado).
8. **Tipo de APK generada:** **Debug** (`BUILD_TYPE = "debug"`, **NO es una APK Release**). Motivo: no existe `my-upload-key.jks` ni variables `STORE_PASSWORD`/`KEY_PASSWORD`, y la `v0.1` instalada también fue firmada con `debug.keystore`.
9. **Ubicación y verificación de la APK:** `dist/ResearchHub-v0.1.1.2-debug.apk` (`22313906` bytes / `21.28 MiB`, SHA-256 `2ab76854d44389b6b0680d03d34d3561acf368ad49b0abef592ac26126fad612`). Permisos fusionados (`aapt2 dump permissions`): `INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE` (los tres últimos añadidos transitivamente por WorkManager) — **sin `REQUEST_INSTALL_PACKAGES`**.
10. **Resultado de la comparación de certificados:**
    - `v0.1` original (`.build-outputs/app-debug.apk` inspeccionado al inicio de la sesión: `versionCode='1'`, `versionName='0.1'`, SHA-256 `ef7af8c679cfeee89c4235ca6d18c53e6a4fa58921a10053d37feeb2dcc37589`): **`19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`** (`CN=Android Debug, O=Android, C=US`).
    - `v0.1.1.2` nueva (`dist/ResearchHub-v0.1.1.2-debug.apk`, `versionCode='4'`, `versionName='0.1.1.2'`): **`19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`** (`CN=Android Debug, O=Android, C=US`).
    - **Coincidencia exacta: SÍ (`CERT MATCH: YES`).**
11. **¿Puede actualizar directamente la `v0.1` instalada?:** **SÍ, a nivel de metadatos y firma** (mismo `applicationId`, mismo certificado v2 SHA-256, `versionCode 4 > 1`, y migración no destructiva Room `MIGRATION_1_2`). *Condición:* la `v0.1` instalada en el dispositivo de prueba debe ser esa misma compilación Debug (`19de4a917d35...`); no se ha probado físicamente la actualización en el dispositivo porque no hay dispositivo ni emulador conectado.
12. **URL de la GitHub Release:** **No publicada todavía.** No hay `.git`, CLI `gh` ni credenciales de GitHub en este entorno.
13. **Estado del repositorio privado (`blueorb14/Investigador`):** sin sincronizar desde este contenedor (pendiente de push y configuración de `ANDROID_DEBUG_KEYSTORE_BASE64`).
14. **Limitaciones pendientes:**
    - **Google Play Creator Program (`REQUEST_INSTALL_PACKAGES`):** prohíbe incondicionalmente `REQUEST_INSTALL_PACKAGES`, `PackageInstaller`, `Intent.ACTION_INSTALL_PACKAGE` y la descarga/instalación de APKs dentro de la app. Por ello el botón **`Actualizar`** abre la Release oficial en GitHub (`Intent.ACTION_VIEW`) para que el usuario descargue el APK y confirme la instalación manualmente. Si deseas una compilación fuera del Creator Program con descarga autenticada e invocación directa de `ACTION_INSTALL_PACKAGE`, indícalo explícitamente para implementarla en el siguiente turno.
    - Sin APK firmada en modo Release (`my-upload-key.jks` ausente).
    - Pruebas reales en dispositivo Android físico pendientes por parte del propietario.
    - Publicación de tag/release `v0.1.1.2` en GitHub pendiente de push del propietario.
