# Guía de distribución — Research Hub

- **Repositorio objetivo:** `https://github.com/blueorb14/Investigador` (privado)
- **Ruta directa a Releases:** `https://github.com/blueorb14/Investigador/releases`
- **Paquete (`applicationId`):** `com.aistudio.researchhub.bhxkrn`
- **Versión pública / interna actual:** `0.1.1.2` / `0.1.1.2.0.2026`
- **versionCode:** `4`
- **Archivo generado localmente:** `dist/ResearchHub-v0.1.1.2-debug.apk` (copia verificada de `app/build/outputs/apk/debug/app-debug.apk`)
- **Tamaño exacto:** `22313906` bytes (`21.28 MiB` / `22.3 MB` aprox.)
- **SHA-256:** `2ab76854d44389b6b0680d03d34d3561acf368ad49b0abef592ac26126fad612`
- **Firma:** Debug (`CN=Android Debug, O=Android, C=US`, esquema APK Signature Scheme v2, SHA-256 cert `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`) — **NO es una firma Release de distribución.** *(Idéntica a la de `v0.1`, `v0.1.1` y `v0.1.1.1`: permite actualizar encima sin desinstalar y conservando datos de Room mediante `MIGRATION_1_2`.)*
- **Estado de publicación en GitHub:** **No publicado desde este entorno** (sin `.git`, sin CLI `gh` y sin credenciales/secrets configurados).
- **Nota sobre respaldos en `dist/`:** tras reiniciarse el entorno temporal, `dist/` solo contiene `ResearchHub-v0.1.1.2-debug.apk` (excluido de Git vía `.gitignore`).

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
4. Toca la release **`Research Hub v0.1 (Debug)`**.
5. Despliega la sección **Assets**.
6. Toca **`ResearchHub-v0.1-debug.apk`**.

### Limitación real verificada en repositorios privados
- En **repositorios privados**, la app oficial de GitHub para Android suele fallar al descargar adjuntos (`404 Not Found` o `Access Denied`) porque la descarga redirige a `release-assets.githubusercontent.com` y el webview/intent móvil puede perder las cookies o cabeceras de autorización.
- Los **GitHub Actions Artifacts** tampoco ofrecen descarga cómoda directa desde la pestaña *Actions* de la app móvil.

### Alternativas compatibles con GitHub (sin mantener dos copias manuales del APK)
1. **Navegador móvil autenticado (recomendado inmediato):** abre `https://github.com/blueorb14/Investigador/releases` en Chrome, inicia sesión con `blueorb14` y descarga `ResearchHub-v0.1-debug.apk` desde **Assets**. El navegador conserva correctamente la sesión durante la redirección.
2. **Descarga vía API con PAT (para automatización):** consulta el `ASSET_ID` del archivo en la release y descárgalo con:
   ```bash
   curl -L \
     -H "Authorization: Bearer <TU_TOKEN>" \
     -H "Accept: application/octet-stream" \
     "https://api.github.com/repos/blueorb14/Investigador/releases/assets/<ASSET_ID>" \
     -o ResearchHub-v0.1-debug.apk
   ```
   *(El actualizador interno de la app puede adaptarse en una futura iteración para usar esta descarga autenticada si se aprueba salir del cumplimiento de Creator Program.)*

---

## 3. Nota de seguridad y actualización

- No subas `debug.keystore`, `*.jks`, `.env`, tokens ni archivos dentro de `dist/` o `build/` al repositorio (ya están incluidos en `.gitignore`).
- Para futuras actualizaciones sobre una instalación existente, conserva el mismo `applicationId` (`com.aistudio.researchhub.bhxkrn`), la misma clave de firma y un `versionCode` superior.
