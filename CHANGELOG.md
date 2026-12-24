# Historial de cambios (CHANGELOG)

Esquema de versionado: `principal.subversion.agregados.correcciones.pruebas.año`

## [0.1.0.0.0.2026] — Versión pública `0.1` (versionCode `1`)

### Añadido
- Base funcional completa de **Research Hub** en Kotlin + Jetpack Compose + Material 3.
- Persistencia local con **Room** (`researches` y `sources`) sin migración destructiva.
- Navegación en 5 secciones (`Inicio`, `Nueva`, `Historial`, `Biblioteca`, `Ajustes`) y pantalla de detalle en 5 apartados obligatorios.
- Validador y extractor real de URLs HTTP/HTTPS (`OkHttp` + `Jsoup`) con detección honesta de errores (red, tiempo de espera, HTTP 401/403/404/429/5xx, contenido vacío, protecciones, autenticación y SPA que requieren JavaScript) y cancelación.
- Formato contenedor propio `.rhub` (ZIP) con `manifest.json`, `investigation.md`, `sources.json` y `metadata/info.json`, más validación contra Zip Slip y límites de descompresión.
- Exportación `.md` y `.rhub`, copia al portapapeles, Android Sharesheet con `FileProvider` e importación `.rhub`, `.md`, `.json` y `.txt` mediante Storage Access Framework (sin permisos de almacenamiento).
- Comprobador de actualizaciones para el repositorio privado `blueorb14/Research-Hub` con token cifrado mediante **Android Keystore (AES-256-GCM)** y comparador de versión de 6 segmentos.
- Icono adaptativo personalizado y recursos tipográficos locales (`Source Serif 4`, `Plus Jakarta Sans`, `JetBrains Mono`).
- Pruebas unitarias y de integración Robolectric (`ResearchHubCoreTest.kt` y `ResearchHubPersistenceTest.kt`).

### Decisiones técnicas y cumplimiento
- Se omitió `REQUEST_INSTALL_PACKAGES` y la instalación automática de APKs dentro de la app para cumplir con las políticas del Google Play Creator Program; el actualizador abre la página oficial de la release con `Intent.ACTION_VIEW`.
- Se deshabilitaron dependencias pesadas no utilizadas de la plantilla (Firebase, Retrofit, logging-interceptor) para reducir tamaño de APK y consumo de recursos en Moto G52.
- Se excluyó el archivo de preferencias del token cifrado (`research_hub_secure_token.xml`) en `backup_rules.xml` y `data_extraction_rules.xml`.
