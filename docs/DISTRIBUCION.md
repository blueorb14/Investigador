# Guía de distribución — Research Hub

- **Repositorio público:** `https://github.com/blueorb14/Investigador`
- **Releases públicas:** `https://github.com/blueorb14/Investigador/releases`
- **Paquete (`applicationId`):** `com.aistudio.researchhub.bhxkrn`
- **Versión actual de la aplicación:** `0.3.0.0.1` (`0.3.0.0.1.0.2026`, `versionCode = 13`)
- **Estado:** **BETA** (compilaciones publicadas con `prerelease: true` y `make_latest: false`)
- **Firma actual:** Debug (`CN=Android Debug, O=Android, C=US`, esquema APK Signature Scheme v2, SHA-256 `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`) — **no** es una firma Release de distribución. *(Idéntica entre `v0.1` y `v0.3.0.0.1` para permitir actualizaciones conservando los datos locales de Room.)*
- **Artefactos excluidos de Git (`.gitignore`):** `dist/`, `.build-outputs/`, `backups/`, `release-out/`, `*.apk` y `*.aab`.

---

## 1. Publicación automática con GitHub Actions

El proyecto incluye `.github/workflows/build-release-apk.yml` y `.github/scripts/extract_release_meta.py`. Consulta el detalle completo de permisos, secrets, firma y SHAs en [docs/CI_CD_GITHUB_ACTIONS.md](CI_CD_GITHUB_ACTIONS.md).

Cuando se publica desde CI en GitHub Actions:
1. Se ejecutan las pruebas unitarias/Robolectric (`:app:testDebugUnitTest`).
2. Se restaura `debug.keystore` desde el secret `ANDROID_DEBUG_KEYSTORE_BASE64` y se verifica su huella SHA-256.
3. Se compila `:app:assembleDebug` y se comprueba con `aapt2` y `apksigner`.
4. Se publican el APK, su archivo `.sha256` y `build-metadata.json` como adjuntos de la GitHub Release con tag único (`v<FULL_VERSION>-vc<versionCode>-<shortSha>`), sin sobrescribir etiquetas ni Releases previas.

---

## 2. Cómo descargar el APK desde Android

Al ser un repositorio **público**, las descargas no requieren iniciar sesión:

1. **Navegador web:** abre `https://github.com/blueorb14/Investigador/releases`, localiza la Release BETA más reciente (p. ej., `Research Hub 0.3.0.0.1.0.2026 (vc13 · Debug)`), despliega **Assets** y descarga el `.apk` y su archivo `.sha256`.
2. **Aplicación de GitHub:** abre el repositorio `blueorb14/Investigador` → **Releases** → **Assets** y descarga el APK y el `.sha256`.
3. **Actualizador integrado (canal BETA):** Research Hub consulta las Releases públicas por HTTPS sin tokens personales, detecta compilaciones `prerelease: true` etiquetadas como `(beta)`, comprueba tamaño, SHA-256, `applicationId`, `versionCode` y certificado, e invoca el instalador nativo (`REQUEST_INSTALL_PACKAGES`, siempre con confirmación manual del usuario). Por este permiso no es elegible para Google Play Creator Program.

---

## 3. Nota de seguridad y actualización

- Verifica la integridad SHA-256 antes de instalar un APK descargado manualmente.
- No subas `debug.keystore`, `debug.keystore.base64`, `*.jks`, `.env`, tokens ni archivos dentro de `dist/`, `.build-outputs/`, `backups/` o `build/` al repositorio.
- Para futuras actualizaciones sobre una instalación existente, conserva el mismo `applicationId` (`com.aistudio.researchhub.bhxkrn`), la misma clave de firma y un `versionCode` superior.
- **Estado de publicación desde este entorno:** la etapa documental `0.3.0.0.2` no compila, no publica ningún APK ni crea ninguna Release.
