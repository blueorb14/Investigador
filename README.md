# Research Hub

Aplicación Android nativa (Kotlin + Jetpack Compose + Room) orientada al uso local para crear, organizar, almacenar, importar y exportar investigaciones.

- **Propietario:** `blueorb14`
- **Repositorio privado:** `blueorb14/Investigador` (`https://github.com/blueorb14/Investigador`)
- **Versión pública:** `0.2.1.4`
- **Versión completa:** `0.2.1.4.0.2026`
- **versionCode:** `10`
- **applicationId:** `com.aistudio.researchhub.bhxkrn`
- **Idioma de interfaz:** Español
- **Dispositivo prioritario:** Motorola Moto G52 (Android 13, ARM64, Snapdragon 680, 6 GB RAM)
- **minSdk / targetSdk / compileSdk:** 24 / 37 / 37

## Funcionalidades implementadas (0.1.1)

1. **Interfaz de 5 secciones** (`Inicio` como panel principal con tarjeta de última investigación y actividad reciente, `Nueva` exclusivamente para crear desde cero, `Historial`, `Biblioteca`, `Ajustes`) + vista detallada del documento estructurado en 5 apartados (`Resumen breve`, `Fuentes`, `Desarrollo`, `Material complementario`, `Síntesis final provisional`).
2. **Creación y almacenamiento local con Room (esquema v2)**: crear, consultar, editar, filtrar, eliminar con confirmación y recuperar investigaciones tras cerrar la aplicación. Incluye migración explícita no destructiva `MIGRATION_1_2` (`extraction_diagnostics_json` en `sources`). Sin `fallbackToDestructiveMigration()`.
3. **Extracción real y estructurada de URLs HTTP/HTTPS** (`OkHttp` + `Jsoup` + `ContentContainerSelector` + `StructuredContentParser`): selección de contenedor principal (MediaWiki/`cppreference`, documentación técnica, `article`/`main`), limpieza de ruido de navegación/cuenta, preservación de encabezados, listas anidadas, bloques de código con indentación, tablas estándar y tablas de sintaxis MediaWiki, detección honesta de errores (red, tiempo de espera, 401/403/404/429/5xx, contenido vacío, protecciones, autenticación y SPA dependientes de JavaScript) y cancelación real.
4. **Diagnóstico verificable y distinción entre extracción y verificación**: conteo real de elementos extraídos, descartados y no procesables, más advertencias de encabezados vacíos o extracción potencialmente incompleta. Ninguna fuente descargada se marca como verificada automáticamente.
5. **Formato propio `.rhub` (ZIP)** con `manifest.json`, `investigation.md`, `sources.json` (con `diagnostics` opcional compatible con paquetes v1.0) y `metadata/info.json`. Importación protegida contra **Zip Slip**, rutas absolutas y descompresión excesiva.
6. **Exportación e importación**: exportar `.md` y `.rhub` (SAF sin permisos de almacenamiento), copiar al portapapeles, compartir mediante Android Sharesheet (`FileProvider`), e importar `.rhub`, `.md`, `.json` y `.txt`.
7. **Actualizador interno desde GitHub Releases (0.1.2)**: almacenamiento cifrado del token personal con **Android Keystore (AES-256-GCM)**, validación real contra `blueorb14/Investigador`, descarga autenticada con progreso y reanudación (`Range`), verificación **SHA-256** del `.sha256` adjunto, inspección previa de compatibilidad (`applicationId`, `versionCode`, certificado) e invocación del instalador nativo de Android mediante `FileProvider` (siempre con confirmación del usuario).
   - *Nota de distribución:* al declarar `REQUEST_INSTALL_PACKAGES` para instalación privada desde GitHub, esta compilación **no es elegible para Google Play Creator Program**.
8. **Auditoría y reparación integral del extractor y visualizador (0.2.1 → 0.2.1.4):** preservación de `<header>` interno, contenedores institucionales, citas `#ref-*`, truncamientos explícitos y diagnóstico de 6 niveles; **imágenes de extremo a extremo (0.2.1.2)** con `<picture>`/`srcset`/carga diferida, descarga local validada por magic bytes (`ImageAssetManager`), empaquetado `.rhub` en `images/` y renderizado real en Compose; **tablas de extremo a extremo (0.2.1.3)** incluyendo tablas dentro de `<figure>`, `thead`/`tbody`/`tfoot`/`rowspan`/`colspan`/alineación/anidadas, sin recorte silencioso de 8 columnas y rejilla visual `StructuredTableView`; **código y lenguajes (0.2.1.4)** con `CodeLanguageDetector` (C vs C++, estándares `c++11..23`, PowerShell, contexto de página en tablas MediaWiki) y conservación multi-bloque en `div.t-example`. *Rama `0.2.1.x` completada en pruebas JVM (56/56); no se ha iniciado `0.2.2`.*

## Estructura del proyecto

- `app/src/main/java/com/example/model/` — Modelos de dominio, estados y `ExtractionDiagnostics`.
- `app/src/main/java/com/example/data/` — Entidades Room, DAO, base de datos (v2 + `MIGRATION_1_2`) y repositorio.
- `app/src/main/java/com/example/engine/` — `UrlValidator`, `ContentContainerSelector`, `StructuredContentParser`, `UrlExtractor` y `ResearchWorker` (WorkManager).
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
- [docs/IMPLEMENTATION_REPORT_0.1.1.md](docs/IMPLEMENTATION_REPORT_0.1.1.md)
- [docs/CI_CD_GITHUB_ACTIONS.md](docs/CI_CD_GITHUB_ACTIONS.md)
- [docs/IMPLEMENTATION_REPORT_0.1.1.1.md](docs/IMPLEMENTATION_REPORT_0.1.1.1.md)
- [docs/IMPLEMENTATION_REPORT_0.1.1.2.md](docs/IMPLEMENTATION_REPORT_0.1.1.2.md)
- [docs/IMPLEMENTATION_REPORT_0.1.2.md](docs/IMPLEMENTATION_REPORT_0.1.2.md)
- [docs/IMPLEMENTATION_REPORT_0.2.1.md](docs/IMPLEMENTATION_REPORT_0.2.1.md)
- [docs/IMPLEMENTATION_REPORT_0.2.1.1.md](docs/IMPLEMENTATION_REPORT_0.2.1.1.md)
