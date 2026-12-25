# Research Hub

Aplicación Android nativa (**Kotlin + Jetpack Compose + Material 3 + Room**) orientada al uso local para crear, organizar, almacenar, importar y exportar investigaciones con extracción estructurada de páginas web, formato propio `.rhub` y comprobación/actualización desde GitHub Releases.

- **Propietario:** `blueorb14`
- **Repositorio:** [`blueorb14/Investigador`](https://github.com/blueorb14/Investigador) *(la visibilidad depende de la configuración actual en GitHub; consulta el estado de publicación)*
- **Releases:** [`github.com/blueorb14/Investigador/releases`](https://github.com/blueorb14/Investigador/releases)
- **Versión pública:** `0.2.1.4`
- **Versión completa:** `0.2.1.4.0.2026`
- **versionCode:** `10`
- **applicationId:** `com.aistudio.researchhub.bhxkrn`
- **Idioma de interfaz:** Español
- **Dispositivo objetivo:** Motorola Moto G52 (Android 13, ARM64, Snapdragon 680, 6 GB RAM)
- **SDK:** `minSdk 24` / `targetSdk 37` / `compileSdk 37`
- **Rama actual de desarrollo:** correctiva `0.2.1.x` *(no se ha iniciado `0.2.2`)*

---

## Estado de funcionalidades

| Estado | Funcionalidad | Detalle |
| --- | --- | --- |
| **Implementada** | Navegación de 5 secciones y documento estructurado | `Inicio` (panel principal), `Nueva` (creación desde cero), `Historial`, `Biblioteca` y `Ajustes`, más vista de detalle en 5 apartados (`Resumen breve`, `Fuentes`, `Desarrollo`, `Material complementario`, `Síntesis final provisional`). |
| **Implementada** | Persistencia local con Room (v2) | CRUD completo, filtrado, confirmación de borrado y migración explícita no destructiva `MIGRATION_1_2` (`extraction_diagnostics_json`). Sin `fallbackToDestructiveMigration()`. |
| **Implementada** | Extracción web estructurada (`OkHttp` + `Jsoup`) | Selección de contenedor (`ContentContainerSelector`), limpieza de ruido, preservación de `<header>` interno de artículo, encabezados, listas anidadas, citas `#ref-*`, enlaces externos vs. referencias internas y diagnóstico verificable de 6 niveles (sin marcar fuentes como verificadas automáticamente). |
| **Implementada** | Imágenes de extremo a extremo (`0.2.1.2`) | Extracción de `<img>`/`<picture>`/`<source>`/`srcset`/atributos diferidos, descarga local validada por `Content-Type` y magic bytes (`ImageAssetManager`), límites de 3 MB/imagen y 12 MB/investigación, detección de SVG como formato no raster, empaquetado bajo `images/` en `.rhub` y renderizado muestreado en Compose. |
| **Implementada** | Tablas de extremo a extremo (`0.2.1.3`) | Modelo `StructuredTable` para tablas estándar y dentro de `<figure>`, soporte de `<thead>`/`<tbody>`/`<tfoot>`/`<caption>`/`rowspan`/`colspan`/alineación/tablas anidadas (sin recorte silencioso de 8 columnas; tope explícito `MAX_TABLE_ROWS = 200`) y rejilla `StructuredTableView` con desplazamiento horizontal y paginación. |
| **Implementada** | Bloques de código y lenguajes (`0.2.1.4`) | `CodeLanguageDetector` basado en evidencia (sin asignación errónea a `bash`, categoría neutral `CÓDIGO`), distinción C vs. C++, alias `c89..c23`/`cpp11..23`/`pwsh`/etc., contexto de página (`page:context`) para tablas MediaWiki y conservación multi-bloque en `div.t-example`. |
| **Implementada** | Formato propio `.rhub` (ZIP v1.0) | Exportación/importación con `manifest.json`, `investigation.md`, `sources.json`, `metadata/info.json` e `images/`. Protección contra Zip Slip, rutas absolutas y descompresión excesiva (`128` entradas, `25 MB` totales, `12 MB` de imágenes). |
| **Implementada** | Exportación, importación y compartido | Exportación `.md` y `.rhub` (Storage Access Framework sin permisos de almacenamiento), portapapeles, Android Sharesheet (`FileProvider`) e importación `.rhub`, `.md`, `.json` y `.txt`. |
| **Parcial / Experimental** | Actualizador interno desde GitHub Releases (`0.1.2`) | Almacena el token personal cifrado con Android Keystore (AES-256-GCM), descarga autenticada con progreso/reanudación (`Range`), validación SHA-256, comprobación previa de `applicationId`/`versionCode`/firma e invocación del instalador nativo. Requiere token personal en repositorios privados y no se ha probado extremo a extremo contra un Moto G52 desde este entorno aislado. |
| **Pendiente** | Fase `0.2.2` y posteriores del roadmap | No iniciadas. La validación física en dispositivo y la captura HTML real de `cppreference` continúan pendientes. |

---

## Limitaciones y avisos de seguridad conocidos

1. **Firma Debug:** las compilaciones actuales se firman con certificado **Debug** (`CN=Android Debug, O=Android, C=US`, huella SHA-256 `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`), no con un keystore Release de distribución pública. Cambiar de certificado impide actualizar directamente encima sin desinstalar (exporta `.rhub` antes de hacerlo).
2. **`REQUEST_INSTALL_PACKAGES`:** desde `0.1.2` la app declara este permiso para lanzar el instalador nativo de Android (siempre con confirmación del usuario). Por esta razón **no es elegible para Google Play Creator Program** y se distribuye desde GitHub Releases.
3. **`usesCleartextTraffic="true"`:** habilitado en `AndroidManifest.xml` para permitir extraer URLs `http://` introducidas manualmente por el usuario. Las consultas a la API de GitHub y las descargas de actualizaciones utilizan exclusivamente `https://`.
4. **Capturas y pruebas físicas pendientes:**
   - `https://en.cppreference.com/w/cpp/language/while` devuelve `HTTP 403` en el entorno de pruebas aislado; la cobertura actual usa fixtures MediaWiki realistas.
   - La instalación sobre versiones previas, la decodificación visual de bitmaps en Compose, la paginación/desplazamiento táctil de tablas y SAF con `.rhub` deben verificarse en un dispositivo Android físico (Moto G52).
5. **No se procesan PDF, OCR ni SPAs dependientes exclusivamente de JavaScript.**

---

## Estructura del proyecto

- `app/src/main/java/com/example/model/` — Modelos de dominio, estados y `ExtractionDiagnostics`.
- `app/src/main/java/com/example/data/` — Entidades Room, DAO, base de datos (v2 + `MIGRATION_1_2`) y repositorio.
- `app/src/main/java/com/example/engine/` — `UrlValidator`, `ContentContainerSelector`, `StructuredContentParser`, `CodeLanguageDetector`, `ImageAssetManager`, `UrlExtractor` y `ResearchWorker`.
- `app/src/main/java/com/example/io/` — `DocumentFormatter`, `RhubModels`, `RhubFormatManager`, `TextImportManager` y `ShareHelper`.
- `app/src/main/java/com/example/updater/` — `VersionComparator`, `SecureTokenStore`, `SigningInfoHelper`, `GitHubReleaseModels`, `GitHubUpdateClient`, `ApkUpdateDownloader` y `ApkInstallerHelper`.
- `app/src/main/java/com/example/ui/` — Tema Material 3 (`Source Serif 4`, `Plus Jakarta Sans`, `JetBrains Mono`), `ResearchViewModel`, navegación y pantallas Compose.
- `app/src/test/` — Pruebas unitarias, Robolectric y snapshots HTML de regresión (`resources/regressions/`).
- `.github/workflows/build-release-apk.yml` y `.github/scripts/extract_release_meta.py` — Pipeline de CI/CD para pruebas, compilación Debug y publicación en GitHub Releases.
- `docs/` — Especificación `.rhub`, guía de distribución, CI/CD e informes por versión.

---

## Requisitos, compilación y pruebas

### Requisitos verificados
- **JDK:** 21 (Temurin)
- **Gradle Wrapper:** `9.3.1`
- **AGP / Kotlin / KSP:** `9.1.1` / `2.4.21` / `2.3.14`
- **Android SDK:** `compileSdk 37`, `targetSdk 37`, `minSdk 24`

### Clonar, compilar y ejecutar pruebas

```bash
git clone https://github.com/blueorb14/Investigador.git
cd Investigador

# Ejecutar pruebas unitarias y Robolectric
./gradlew :app:testDebugUnitTest

# Compilar APK Debug
./gradlew :app:assembleDebug
```

> **Nota sobre la firma local:** `signingConfigs.debugConfig` espera `debug.keystore` en la raíz del proyecto. Nunca subas keystores privados (`debug.keystore`, `debug.keystore.base64`, `*.jks`, `*.keystore`), `.env` ni tokens personales al repositorio. Para CI/CD consulta [docs/CI_CD_GITHUB_ACTIONS.md](docs/CI_CD_GITHUB_ACTIONS.md).

### Instalación y actualización en Android
1. Descarga el APK y su archivo `.sha256` desde [Releases](https://github.com/blueorb14/Investigador/releases).
2. Verifica la integridad SHA-256 antes de instalar.
3. Para instalar en Android, habilita *Instalar aplicaciones desconocidas* para tu navegador o gestor de archivos.
4. Para actualizar sin perder datos locales en Room, conserva el mismo `applicationId` (`com.aistudio.researchhub.bhxkrn`), la misma clave de firma y un `versionCode` superior.

---

## Contribuir y seguridad

- Lee [CONTRIBUTING.md](CONTRIBUTING.md) antes de enviar cambios o abrir incidencias.
- Para reportar vulnerabilidades o exposiciones de datos, consulta [SECURITY.md](SECURITY.md).

---

## Licencia

**Este repositorio no incluye actualmente un archivo `LICENSE`.**

Por defecto, hacer público un repositorio en GitHub permite leer e inspeccionar el código, **pero no concede derechos de copia, modificación, redistribución ni uso comercial**. Todos los derechos permanecen reservados al propietario (`blueorb14`) hasta que se decida y añada explícitamente una licencia.

---

## Documentación adicional

- [CHANGELOG.md](CHANGELOG.md)
- [CONTRIBUTING.md](CONTRIBUTING.md)
- [SECURITY.md](SECURITY.md)
- [docs/RHUB_FORMAT.md](docs/RHUB_FORMAT.md)
- [docs/DISTRIBUCION.md](docs/DISTRIBUCION.md)
- [docs/CI_CD_GITHUB_ACTIONS.md](docs/CI_CD_GITHUB_ACTIONS.md)
- Informes históricos y correctivos:
  - [0.1](docs/IMPLEMENTATION_REPORT_0.1.md) · [0.1.1](docs/IMPLEMENTATION_REPORT_0.1.1.md) · [0.1.1.1](docs/IMPLEMENTATION_REPORT_0.1.1.1.md) · [0.1.1.2](docs/IMPLEMENTATION_REPORT_0.1.1.2.md) · [0.1.2](docs/IMPLEMENTATION_REPORT_0.1.2.md)
  - [0.2.1](docs/IMPLEMENTATION_REPORT_0.2.1.md) · [0.2.1.1](docs/IMPLEMENTATION_REPORT_0.2.1.1.md) · [0.2.1.2](docs/IMPLEMENTATION_REPORT_0.2.1.2.md) · [0.2.1.3](docs/IMPLEMENTATION_REPORT_0.2.1.3.md) · [0.2.1.4](docs/IMPLEMENTATION_REPORT_0.2.1.4.md)
