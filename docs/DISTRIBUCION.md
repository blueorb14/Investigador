# Guía de distribución — Research Hub

- **Repositorio objetivo:** `https://github.com/blueorb14/Investigador` *(visibilidad verificable en GitHub; no accesible sin autenticar desde este entorno)*
- **Ruta directa a Releases:** `https://github.com/blueorb14/Investigador/releases`
- **Paquete (`applicationId`):** `com.aistudio.researchhub.bhxkrn`
- **Versión pública / interna actual:** `0.2.1.4` / `0.2.1.4.0.2026`
- **versionCode:** `10`
- **Archivo generado localmente:** `dist/ResearchHub-v0.2.1.4-debug.apk` (copia verificada de `app/build/outputs/apk/debug/app-debug.apk`)
- **Tamaño exacto:** `22494206` bytes (`21.45 MiB` / `22.5 MB` aprox.)
- **SHA-256:** `49618956f92cd36068c7a4cf1343b51e73c7480820472b95fd0dccddf71d1d5f`
- **Firma:** Debug (`CN=Android Debug, O=Android, C=US`, esquema APK Signature Scheme v2, SHA-256 cert `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`) — **NO es una firma Release de distribución.** *(Idéntica a la de `v0.1`–`v0.2.1.3`: permite actualizar encima sin desinstalar y conservando datos de Room.)*
- **Estado de publicación en GitHub:** **No publicado desde este entorno** (sin `.git`, sin CLI `gh` y sin credenciales/secrets configurados).
- **Nota sobre compilaciones locales:** `dist/` contiene artefactos locales temporales cuando se generan en sesión (excluido de Git vía `.gitignore`). En este contenedor tras reinicio solo permanece `.build-outputs/app-debug.apk` (copia antigua `v0.1`, `versionCode 1`, excluida en `.gitignore`). Los metadatos de `0.2.1.4` anteriores corresponden al último registro en `docs/IMPLEMENTATION_REPORT_0.2.1.4.md`.

---

## 1. Publicación automática con GitHub Actions (sin duplicar el APK en Git)

El proyecto incluye `.github/workflows/build-release-apk.yml` y `.github/scripts/extract_release_meta.py`. Consulta la guía completa en [docs/CI_CD_GITHUB_ACTIONS.md](CI_CD_GITHUB_ACTIONS.md).

Una vez configurado el secret `ANDROID_DEBUG_KEYSTORE_BASE64` (y opcionalmente `ANDROID_EXPECTED_CERT_SHA256`):
1. Cada `push` a `main` ejecuta automáticamente pruebas (`:app:testDebugUnitTest`), verifica la firma permanente, compila `:app:assembleDebug`, valida con `aapt2`/`apksigner`, genera `build-metadata.json` + `.sha256` + notas dinámicas y publica una GitHub Release con tag único (`v<FULL_VERSION>-vc<versionCode>-<shortSha>`).
2. Si alguna prueba falla o falta el secret de firma, el flujo se detiene sin publicar nada.
3. No sobrescribe Releases ni etiquetas previas y conserva los reportes y artefactos durante 30 días.

---

## 2. Cómo localizar y descargar el APK desde Android

### En la aplicación oficial de GitHub para Android
1. Abre **GitHub** e inicia sesión con `blueorb14`.
2. Entra al repositorio `blueorb14/Investigador`.
3. En la página principal del repositorio, desplázate hasta la sección **Releases**.
4. Toca la release más reciente publicada (p. ej., **`Research Hub 0.2.1.4.0.2026 (vc10 · Debug)`**).
5. Despliega la sección **Assets**.
6. Toca el archivo `.apk` correspondiente y su archivo `.sha256`.

### Limitación real verificada en repositorios privados
- En **repositorios privados**, la app oficial de GitHub para Android suele fallar al descargar adjuntos (`404 Not Found` o `Access Denied`) porque la descarga redirige a `release-assets.githubusercontent.com` y el webview/intent móvil puede perder las cookies o cabeceras de autorización.
- Los **GitHub Actions Artifacts** tampoco ofrecen descarga cómoda directa desde la pestaña *Actions* de la app móvil.

### Alternativas compatibles con GitHub (sin mantener dos copias manuales del APK)
1. **Navegador móvil autenticado (recomendado en repositorios privados):** abre `https://github.com/blueorb14/Investigador/releases` en Chrome, inicia sesión con `blueorb14` y descarga el APK desde **Assets**. En un repositorio público, el enlace funciona directamente sin autenticación.
2. **Actualizador interno de la app (desde `0.1.2`):** Research Hub incluye descarga autenticada vía API de GitHub con verificación SHA-256 e invocación del instalador nativo (`REQUEST_INSTALL_PACKAGES`, siempre con confirmación manual del usuario). *Nota:* por este permiso no es elegible para Google Play Creator Program.
3. **Descarga vía API con PAT (para automatización):** consulta el `ASSET_ID` del archivo en la release y descárgalo con:
   ```bash
   curl -L \
     -H "Authorization: Bearer <TU_TOKEN>" \
     -H "Accept: application/octet-stream" \
     "https://api.github.com/repos/blueorb14/Investigador/releases/assets/<ASSET_ID>" \
     -o ResearchHub-debug.apk
   ```

---

## 3. Nota de seguridad y actualización

- No subas `debug.keystore`, `debug.keystore.base64`, `*.jks`, `.env`, tokens ni archivos dentro de `dist/`, `.build-outputs/`, `backups/` o `build/` al repositorio (excluidos en `.gitignore`).
- Para futuras actualizaciones sobre una instalación existente, conserva el mismo `applicationId` (`com.aistudio.researchhub.bhxkrn`), la misma clave de firma y un `versionCode` superior.
