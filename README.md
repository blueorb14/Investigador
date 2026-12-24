# Research Hub

Aplicación Android nativa (Kotlin + Jetpack Compose + Room) orientada al uso local para crear, organizar, almacenar, importar y exportar investigaciones.

- **Propietario:** `blueorb14`
- **Repositorio privado:** `blueorb14/Investigador` (`https://github.com/blueorb14/Investigador`)
- **Versión pública:** `0.1`
- **Versión completa:** `0.1.0.0.0.2026`
- **versionCode:** `1`
- **applicationId:** `com.aistudio.researchhub.bhxkrn`
- **Idioma de interfaz:** Español
- **Dispositivo prioritario:** Motorola Moto G52 (Android 13, ARM64, Snapdragon 680, 6 GB RAM)
- **minSdk / targetSdk / compileSdk:** 24 / 37 / 37

## Funcionalidades implementadas (0.1)

1. **Interfaz de 5 secciones** (`Inicio`, `Nueva`, `Historial`, `Biblioteca`, `Ajustes`) + vista detallada del documento estructurado en 5 apartados obligatorios.
2. **Creación y almacenamiento local con Room**: crear, consultar, editar, filtrar, eliminar con confirmación y recuperar investigaciones tras cerrar la aplicación. Sin `fallbackToDestructiveMigration()`.
3. **Extracción real de URLs HTTP/HTTPS** (`OkHttp` + `Jsoup`): validación estricta de esquema, redirecciones, código HTTP, detección honesta de errores (red, tiempo de espera, 401/403/404/429/5xx, contenido vacío, páginas protegidas y SPA que requieren JavaScript) y cancelación real.
4. **Distinción entre extracción y verificación**: ninguna fuente descargada se marca como verificada automáticamente; la síntesis se etiqueta siempre como provisional.
5. **Formato propio `.rhub` (ZIP)** con `manifest.json`, `investigation.md`, `sources.json` y `metadata/info.json`. Importación protegida contra **Zip Slip**, rutas absolutas y descompresión excesiva.
6. **Exportación e importación**: exportar `.md` y `.rhub` (SAF sin permisos de almacenamiento), copiar al portapapeles, compartir mediante Android Sharesheet (`FileProvider`), e importar `.rhub`, `.md`, `.json` y `.txt`.
7. **Comprobador de actualizaciones en GitHub Releases**: almacenamiento cifrado del token personal con **Android Keystore (AES-256-GCM)**, validación real contra `blueorb14/Investigador`, comparador de versión de 6 segmentos y borrado de credenciales.
   - *Nota de cumplimiento (Google Play Creator Program):* no se declara `REQUEST_INSTALL_PACKAGES` ni se instalan APKs desde dentro de la app; al detectar una versión más reciente se abre el enlace oficial de la release con `Intent.ACTION_VIEW`.

## Estructura del proyecto

- `app/src/main/java/com/example/model/` — Modelos de dominio y estados.
- `app/src/main/java/com/example/data/` — Entidades Room, DAO, base de datos y repositorio.
- `app/src/main/java/com/example/engine/` — `UrlValidator`, `UrlExtractor` y `ResearchWorker` (WorkManager).
- `app/src/main/java/com/example/io/` — `DocumentFormatter`, `RhubModels`, `RhubFormatManager`, `TextImportManager`, `ShareHelper`.
- `app/src/main/java/com/example/updater/` — `VersionComparator`, `SecureTokenStore`, `GitHubReleaseModels`, `GitHubUpdateClient`.
- `app/src/main/java/com/example/ui/` — Tema Material 3 (`Source Serif 4`, `Plus Jakarta Sans`, `JetBrains Mono`), `ResearchViewModel`, navegación y pantallas Compose.

## Compilación y pruebas

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

### Requisitos verificados del entorno

- JDK 21 (Temurin `21.0.13.1`)
- Gradle `9.3.1` / AGP `9.1.1` / Kotlin `2.4.21` / KSP `2.3.14`
- Android SDK `android-36`, `android-36.1`, `android-37.0`

## Instalación y actualización

1. Para instalar una compilación de depuración o release, habilita "Instalar aplicaciones desconocidas" en tu navegador o gestor de archivos.
2. Para actualizar sin perder investigaciones locales: conserva siempre el mismo `applicationId` (`com.aistudio.researchhub.bhxkrn`), la misma clave de firma y un `versionCode` superior.
3. **Firma de distribución:** nunca subas keystores privados (`.jks`, `.keystore`) ni tokens al repositorio. Configura `KEYSTORE_PATH`, `STORE_PASSWORD` y `KEY_PASSWORD` como variables de entorno seguras o GitHub Actions Secrets.

## Documentación adicional

- [CHANGELOG.md](CHANGELOG.md)
- [docs/RHUB_FORMAT.md](docs/RHUB_FORMAT.md)
- [docs/DISTRIBUCION.md](docs/DISTRIBUCION.md)
- [docs/IMPLEMENTATION_REPORT_0.1.md](docs/IMPLEMENTATION_REPORT_0.1.md)
