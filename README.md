# Research Hub

> ### ⚠️ Estado del proyecto: **BETA**
>
> Research Hub está en desarrollo activo y todavía puede contener errores, comportamientos inesperados o cambios entre versiones. Usa esta aplicación sabiendo que es una versión **beta** y guarda copias de seguridad (`.rhub`) de tus investigaciones importantes.
>
> ### ¿Encontraste un error?
> Si detectas un fallo, un cierre inesperado o algo que no funciona como debería, **por favor repórtalo en [GitHub Issues](https://github.com/blueorb14/Investigador/issues)** indicando:
> - Versión de Research Hub instalada (*Ajustes → Acerca de Research Hub*).
> - Modelo de teléfono y versión de Android.
> - Qué estabas haciendo y los pasos para reproducir el problema.
> - Captura de pantalla o mensaje mostrado (si aplica, **sin datos privados**).

Aplicación Android nativa (**Kotlin + Jetpack Compose + Material 3 + Room**) orientada al uso local para crear, organizar, almacenar, importar y exportar investigaciones con extracción estructurada de páginas web, formato propio `.rhub` y actualizador automático integrado desde GitHub Releases.

- **Propietario:** `blueorb14`
- **Repositorio:** [`blueorb14/Investigador`](https://github.com/blueorb14/Investigador) *(la visibilidad depende de la configuración actual en GitHub; consulta el estado de publicación)*
- **Releases:** [`github.com/blueorb14/Investigador/releases`](https://github.com/blueorb14/Investigador/releases)
- **Versión pública:** `0.3.0.0.1`
- **Versión completa:** `0.3.0.0.1.0.2026`
- **versionCode:** `13`
- **applicationId:** `com.aistudio.researchhub.bhxkrn`
- **Idioma de interfaz:** Español
- **Dispositivo objetivo:** Motorola Moto G52 (Android 13, ARM64, Snapdragon 680, 6 GB RAM)
- **SDK:** `minSdk 24` / `targetSdk 37` / `compileSdk 37`
- **Etapa actual de desarrollo:** **`0.3.0.0.1` — Auditoría histórica y limpieza de residuos** *(sobre `0.3` Seguridad; `0.2.2` no iniciada)*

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
| **Implementada (validación E2E pendiente en repo público)** | Actualizador automático integrado (`0.2.1.4.1`) | Consulta pública HTTPS a GitHub Releases sin solicitar ni incrustar tokens ni configuración manual, comprobación periódica cada 24 h con aviso descartable, descarga con progreso/reanudación (`Range`), validación de tamaño, SHA-256, `applicationId`, `versionCode` y certificado, e invocación del instalador nativo con confirmación del usuario. La prueba real extremo a extremo requiere que el repositorio sea público y se valide en un Moto G52. |
| **Implementada** | Endurecimiento de seguridad (`0.3`) | Protección SSRF (`NetworkSecurityGuard`: `SafeDns` y `SafeRedirectInterceptor`), bloqueo de loopback/RFC 1918/link-local/metadatos/IPv4-mapped IPv6 y credenciales embebidas, lectura acotada en `TextImportManager`, anulación de `localPath` arbitrarios en `.rhub`, confinamiento canónico de imágenes, validación de esquemas HTTP/HTTPS en `ShareHelper`, `network_security_config.xml` HTTPS obligatorio para dominios GitHub y workflow CI con permisos mínimos por job. |
| **Implementada** | Auditoría histórica y limpieza (`0.3.0.0.1`) | Eliminación segura de residuos confirmados (`__pycache__`, `colors.xml` plantilla, `ExampleUnitTest.kt`, `GitHubRepoResponse` y métodos muertos de escritura/cifrado en `SecureTokenStore.kt`), preservando íntegros todos los APK históricos, migraciones Room, formato `.rhub` y la limpieza silenciosa de tokens heredados. |
| **Pendiente** | Fase `0.2.2` y validación física | `0.2.2` no iniciada. La validación física en Moto G52, el escaneo del historial Git y la captura HTML real de `cppreference` continúan pendientes. |

---

## Limitaciones y avisos de seguridad conocidos

1. **Firma Debug:** las compilaciones actuales se firman con certificado **Debug** (`CN=Android Debug, O=Android, C=US`, huella SHA-256 `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`), no con un keystore Release de distribución pública. Cambiar de certificado impide actualizar directamente encima sin desinstalar (exporta `.rhub` antes de hacerlo).
2. **`REQUEST_INSTALL_PACKAGES`:** desde `0.1.2` la app declara este permiso para lanzar el instalador nativo de Android (siempre con confirmación del usuario). Por esta razón **no es elegible para Google Play Creator Program** y se distribuye desde GitHub Releases.
3. **`network_security_config.xml` y `usesCleartextTraffic="true"`:** desde `0.3`, Android bloquea HTTP sin cifrar para `github.com`, `api.github.com` y `githubusercontent.com`. Se conserva `http://` en `<base-config>` únicamente para extraer páginas de investigación introducidas manualmente por el usuario.
4. **Capturas y pruebas físicas pendientes:**
   - `https://en.cppreference.com/w/cpp/language/while` devuelve `HTTP 403` en el entorno de pruebas aislado; la cobertura actual usa fixtures MediaWiki realistas.
   - La instalación sobre versiones previas, la descarga real desde GitHub público, la decodificación visual de bitmaps en Compose, la paginación/desplazamiento táctil de tablas y SAF con `.rhub` deben verificarse en un dispositivo Android físico (Moto G52).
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
- Informes históricos, correctivos y de seguridad:
  - [0.1](docs/IMPLEMENTATION_REPORT_0.1.md) · [0.1.1](docs/IMPLEMENTATION_REPORT_0.1.1.md) · [0.1.1.1](docs/IMPLEMENTATION_REPORT_0.1.1.1.md) · [0.1.1.2](docs/IMPLEMENTATION_REPORT_0.1.1.2.md) · [0.1.2](docs/IMPLEMENTATION_REPORT_0.1.2.md)
  - [0.2.1](docs/IMPLEMENTATION_REPORT_0.2.1.md) · [0.2.1.1](docs/IMPLEMENTATION_REPORT_0.2.1.1.md) · [0.2.1.2](docs/IMPLEMENTATION_REPORT_0.2.1.2.md) · [0.2.1.3](docs/IMPLEMENTATION_REPORT_0.2.1.3.md) · [0.2.1.4](docs/IMPLEMENTATION_REPORT_0.2.1.4.md) · [0.2.1.4.1](docs/IMPLEMENTATION_REPORT_0.2.1.4.1.md)
  - [0.3 — Auditoría de seguridad](docs/SECURITY_AUDIT_0.3.md) · [0.3.0.0.1 — Limpieza histórica](docs/HISTORICAL_CLEANUP_AUDIT_0.3.0.0.1.md) · [Informe 0.3.0.0.1](docs/IMPLEMENTATION_REPORT_0.3.0.0.1.md)
