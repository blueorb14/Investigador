# Informe de Implementación — Research Hub `0.2.1.4.1`

- **Versión pública:** `0.2.1.4.1`
- **Versión completa:** `0.2.1.4.1.0.2026`
- **versionCode:** `11`
- **applicationId:** `com.aistudio.researchhub.bhxkrn`
- **Base de partida:** `0.2.1.4.0.2026` (`versionCode = 10`)
- **Respaldo previo:** `backups/research_hub_0.2.1.4_pre_02141_backup.zip` (`122` entradas, `1,308,737` bytes, SHA-256 `be415102750af601d1f3c033c0f4e8956cc4ff433b926d8f7d546241b24cd58e`)

## A. Estado
`IMPLEMENTADO Y VERIFICADO` en pruebas JVM/Robolectric y compilación local Debug. `VALIDACIÓN E2E EN REPO PÚBLICO Y DISPOSITIVO ANDROID FÍSICO PENDIENTE` (el repositorio sigue siendo privado desde este entorno sin autenticación y no hay ADB/dispositivo físico disponible).

## B. Cambios principales
- Eliminación total de configuración manual de tokens/PATs en la interfaz de usuario (`SettingsScreen.kt`, `ResearchViewModel.kt`). En el arranque, cualquier token heredado guardado previamente se elimina de forma silenciosa.
- Actualizador automático público HTTPS integrado (`GitHubUpdateClient.kt`, `ApkUpdateDownloader.kt`, `GitHubReleaseModels.kt`) con cero cabeceras `Authorization`.
- `UpdatePreferences.kt`: comprobación periódica cada `24 h` y persistencia del aviso descartado (`"Ahora no"`).
- `VersionComparator.kt`: comparación precisa entre versiones de 6 segmentos (`0.2.1.4.0.2026`) y 7 segmentos (`0.2.1.4.1.0.2026`).
- `GitHubHttpsRedirectInterceptor`: validación HTTPS y dominios oficiales de GitHub en cada redirección.
- Selección determinista de APK principal y `.sha256` acompañante, rechazo de `draft`/`prerelease`/tags inválidos por defecto, comprobación de tamaño exacto e integridad SHA-256 obligatoria antes de instalar.
- Banner descartable en `HomeScreen.kt` y tarjeta simplificada de `"Actualizaciones"` + `"Acerca de Research Hub"` en `SettingsScreen.kt` con mensajes claros en español (sin códigos HTTP, JSON, excepciones, rutas locales ni nombres de clase).
- Aviso prominente **BETA** añadido en `README.md`.

## C. Pruebas y artefacto verificado
- **Pruebas automatizadas:** `71/71` exitosas (`0` fallos, `0` errores, `0` omitidas), incluyendo `Updater02141Test` (15 escenarios obligatorios), `UpdaterWorkflowTest` y `ApkUpdateDownloaderTest`.
- **APK:** `dist/ResearchHub-v0.2.1.4.1-debug.apk`
- **Tamaño:** `22,494,206` bytes
- **SHA-256:** `ba446240bfb1eda9d1182bfb9075c748848958e3650a26dc624ef3efc0906914`
- **Certificado V2 SHA-256:** `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7` (idéntico al certificado Debug original)
- **Permisos sensibles:** `REQUEST_INSTALL_PACKAGES` (necesario para lanzar el instalador nativo con confirmación del usuario).
- **Entradas sospechosas en APK:** ninguna.

## D. Notas de compatibilidad
- **CI prerelease vs. filtro estable:** `GitHubUpdateClient` filtra `prerelease = true` por defecto para no confundir compilaciones previas con versiones estables. El flujo `.github/workflows/build-release-apk.yml` continúa publicando builds Debug con `prerelease: true` hasta que el propietario decida cambiar esa política.
- Se conservan `applicationId`, esquema Room v2, formato `.rhub` y firma Debug original.
