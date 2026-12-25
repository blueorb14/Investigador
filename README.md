# Research Hub

Aplicación Android nativa (**Kotlin + Jetpack Compose + Material 3 + Room**) de almacenamiento local para crear, organizar, importar y exportar investigaciones, con extracción estructurada de páginas web, formato propio `.rhub` (ZIP v1.0) y comprobación de actualizaciones desde GitHub Releases.

![Estado: BETA](https://img.shields.io/badge/estado-BETA-amber)
![Android minSdk 24](https://img.shields.io/badge/Android-minSdk%2024%20%7C%20targetSdk%2037-3DDC84)
[![CI](https://img.shields.io/github/actions/workflow/status/blueorb14/Investigador/build-release-apk.yml?branch=main&label=CI)](https://github.com/blueorb14/Investigador/actions/workflows/build-release-apk.yml)
[![Release](https://img.shields.io/github/v/release/blueorb14/Investigador?include_prereleases&label=release)](https://github.com/blueorb14/Investigador/releases)
[![Issues](https://img.shields.io/github/issues/blueorb14/Investigador)](https://github.com/blueorb14/Investigador/issues)

- **Repositorio público:** [`blueorb14/Investigador`](https://github.com/blueorb14/Investigador)
- **Releases:** [`github.com/blueorb14/Investigador/releases`](https://github.com/blueorb14/Investigador/releases)
- **Versión actual de la aplicación:** `0.3.0.0.1` (`0.3.0.0.1.0.2026`, `versionCode = 13`)
- **Última Release BETA publicada:** [`v0.3.0.0.1.0.2026-vc13-9ea17c3`](https://github.com/blueorb14/Investigador/releases/tag/v0.3.0.0.1.0.2026-vc13-9ea17c3) *(commit `9ea17c3`, CI run [`51862849809`](https://github.com/blueorb14/Investigador/actions/runs/51862849809), `prerelease: true`, `make_latest: false`)*
- **Cierre documental:** revisión `0.3.0.0.2` *(este ajuste modifica únicamente documentación)*
- **applicationId:** `com.aistudio.researchhub.bhxkrn`
- **Idioma de la interfaz:** Español

---

## Estado actual del proyecto: **BETA**

> ### ⚠️ Versión **BETA**
>
> Research Hub se encuentra en desarrollo activo y todavía puede presentar errores, comportamientos inesperados o cambios entre versiones. Utiliza esta aplicación teniendo en cuenta su estado **beta** y conserva respaldos (`.rhub`) de tus investigaciones importantes.
>
> ### ¿Encontraste un error?
> Repórtalo en [GitHub Issues](https://github.com/blueorb14/Investigador/issues) indicando:
> - Versión instalada (*Ajustes → Acerca de Research Hub*).
> - Versión de Android (sin incluir datos personales innecesarios).
> - Pasos para reproducir el problema y resultado esperado.
> - Mensaje mostrado o captura de pantalla (**sin datos privados ni identificativos**).

---

## Características principales

> **Principio fundamental:** **extraer contenido de una página web NO equivale a verificar su veracidad.** Research Hub registra el estado técnico de extracción y conserva las fuentes como `UNVERIFIED` (sin verificación factual automática). La revisión crítica de la información corresponde siempre al usuario.

### Estado real de funcionalidades

| Estado | Funcionalidad | Alcance y límites actuales |
| --- | --- | --- |
| **Implementada y verificada (JVM/local)** | Base de datos Room v2 | CRUD local y migración explícita no destructiva `MIGRATION_1_2` (`extraction_diagnostics_json`), sin `fallbackToDestructiveMigration()`. |
| **Implementada y verificada (JVM/local)** | Formato `.rhub` (ZIP v1.0) | Exportación/importación con validación Zip Slip, anulación de `localPath` externos, degradación/normalización coherente de imágenes omitidas o heredadas, límites de `128` entradas, `25 MB` descomprimidos y `12 MB` de imágenes (`3 MB`/imagen). |
| **Implementada y verificada (JVM/local)** | Controles de red y SSRF (`NetworkSecurityGuard`) | `SafeDns` y `SafeRedirectInterceptor` activos en `UrlExtractor` e `ImageAssetManager` (`allowLocalAddressesForTesting = false` por defecto); bloquean loopback, RFC 1918, CGNAT, link-local/metadatos (`169.254.169.254`), IPv6 ULA y credenciales embebidas. |
| **Implementada, pendiente de validación en dispositivo** | Interfaz Jetpack Compose y navegación | 5 secciones (`Inicio`, `Nueva`, `Historial`, `Biblioteca`, `Ajustes`) y vista documental en 5 apartados. Pendiente de verificación visual y táctil en un dispositivo Android físico. |
| **Implementada, pendiente de validación en dispositivo** | Extractor web, imágenes, tablas y código | `MAX_LINKS = 25`, `MAX_IMAGES = 15` (`3 MB`/imagen, `12 MB`/investigación), `MAX_TABLE_ROWS = 200` e importación `.md`/`.json`/`.txt`/`.rhub` (`≤ 5 MB`). Cobertura con fixtures y snapshots HTML; pendiente de validación física y de captura real de `cppreference` (`HTTP 403` en entorno aislado). |
| **Experimental** | Actualizador integrado (canal BETA) | Configurado para descubrir compilaciones `prerelease: true` (`AppInfo.IS_BETA_CHANNEL = true`) etiquetadas como `(beta)`, ignorar borradores (`draft`), acotar lecturas en streaming (`4 MB` JSON Releases, `64 KB` `.sha256`, `150 MB` APK) y verificar tamaño, SHA-256, `applicationId`, `versionCode` y certificado. Pendiente de validación extremo a extremo en un dispositivo Android físico. |
| **No implementada actualmente** | Fase `0.2.2`, PDF/OCR/SPAs JS y sincronización en la nube | No forman parte del alcance actual; la aplicación guarda los datos localmente. |

---

## Capturas de pantalla

*Pendiente: todavía no se incluyen capturas reales obtenidas en un dispositivo Android de prueba. No se publican imágenes simuladas.*

---

## Privacidad y conexiones de red

**Research Hub no integra actualmente SDKs de analítica, telemetría, seguimiento de fallos ni publicidad.**

En su estado actual, la aplicación tampoco incluye funciones de generación o resumen de contenido mediante IA; esta descripción refleja el comportamiento de la versión vigente y no implica una restricción definitiva para futuras etapas del proyecto.

La aplicación **no es completamente offline** cuando se utilizan sus funciones de red. Las conexiones que realiza el código actual son:
1. **GitHub Releases (actualizador):** peticiones **HTTPS** sin tokens ni credenciales personales hacia `api.github.com`, `github.com` y `githubusercontent.com` (forzado mediante `network_security_config.xml`) al comprobar manualmente o cada 24 horas.
2. **URLs introducidas por el usuario (extractor web):** descargas HTML iniciadas explícitamente por el usuario (`http://` permanece permitido únicamente en `<base-config>` para sitios de investigación sin HTTPS).
3. **Imágenes y recursos externos:** descarga de imágenes vinculadas desde las páginas HTML que el usuario decide extraer, filtradas por `NetworkSecurityGuard`.

**Copia de seguridad del sistema Android:** `AndroidManifest.xml` mantiene `android:allowBackup="true"` con las reglas definidas en `backup_rules.xml` y `data_extraction_rules.xml`.

---

## Requisitos e instalación

- **Sistema operativo:** Android `minSdk 24` (Android 7.0) o superior (`targetSdk 37`).
- **Origen de descarga:** el repositorio es **público**, por lo que los APKs y sus archivos `.sha256` pueden descargarse directamente desde [GitHub Releases](https://github.com/blueorb14/Investigador/releases) sin necesidad de iniciar sesión.

### Pasos de instalación
1. Descarga el archivo `.apk` y su correspondiente `.sha256` desde [Releases](https://github.com/blueorb14/Investigador/releases).
2. Verifica la integridad SHA-256 del APK antes de instalarlo.
3. Si Android lo solicita, habilita *Instalar aplicaciones desconocidas* para tu navegador o gestor de archivos.

### Permisos declarados
- `INTERNET` y `ACCESS_NETWORK_STATE`: extracción de URLs, imágenes y comprobación de actualizaciones.
- `REQUEST_INSTALL_PACKAGES`: permite lanzar el instalador nativo de Android tras descargar y verificar un APK (siempre con confirmación manual del usuario). Debido a este permiso, la app no es elegible para Google Play Creator Program y se distribuye desde GitHub Releases.

---

## Actualizaciones

- Research Hub consulta periódicamente (cada 24 h) o de forma manual las Releases públicas de `blueorb14/Investigador`.
- Mientras el proyecto esté en fase **BETA** (`AppInfo.IS_BETA_CHANNEL = true`), el actualizador detecta las compilaciones publicadas con `prerelease: true`, ignora borradores (`draft`) y etiquetas inválidas, y muestra explícitamente el aviso con la etiqueta **`(beta)`**.
- Antes de invocar el instalador del sistema, comprueba tamaño exacto, SHA-256, `applicationId`, `versionCode` y compatibilidad del certificado.
- Para actualizar conservando tus investigaciones en Room, el APK debe mantener el mismo `applicationId` (`com.aistudio.researchhub.bhxkrn`), la **misma firma** y un `versionCode` superior.

---

## Compilación para desarrolladores

### Requisitos
- **JDK:** 21 (Temurin recomendado)
- **Gradle Wrapper:** `9.3.1`
- **AGP / Kotlin / KSP:** `9.1.1` / `2.4.21` / `2.3.14`
- **Android SDK:** `compileSdk 37`, `targetSdk 37`, `minSdk 24`

### Clonar, probar y compilar

```bash
git clone https://github.com/blueorb14/Investigador.git
cd Investigador
```

**Windows:**
```cmd
gradlew.bat :app:testDebugUnitTest --console=plain
gradlew.bat :app:assembleDebug --console=plain
```

**Linux / macOS:**
```bash
./gradlew :app:testDebugUnitTest --console=plain
./gradlew :app:assembleDebug --console=plain
```

> Ambos scripts de Gradle Wrapper (`gradlew` para Linux/macOS y `gradlew.bat` para Windows) corresponden a la versión `9.3.1` y utilizan `gradle/wrapper/gradle-wrapper.jar`.

### Firma Debug y compatibilidad de actualizaciones
- `signingConfigs.debugConfig` en `app/build.gradle.kts` espera `${rootDir}/debug.keystore` (alias `androiddebugkey`, contraseña `android`). Ese archivo está excluido de Git mediante `.gitignore`.
- Las compilaciones actuales se firman con certificado **Debug** (`CN=Android Debug, O=Android, C=US`, SHA-256 `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`), **no** con una clave Release de distribución.
- Si compilas localmente sin el keystore original, puedes generar uno temporal propio para pruebas (un certificado distinto **impide actualizar encima** de una build oficial sin desinstalar antes; exporta tus `.rhub` si vas a cambiar de firma):
  ```bash
  keytool -genkeypair -v -keystore debug.keystore -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
  ```
- Los Secrets requeridos por CI/CD (`ANDROID_DEBUG_KEYSTORE_BASE64`, `ANDROID_EXPECTED_CERT_SHA256`, `ANDROID_DEBUG_KEYSTORE_PASS`, `ANDROID_DEBUG_KEY_ALIAS`) y el detalle completo de la firma se documentan en [docs/CI_CD_GITHUB_ACTIONS.md](docs/CI_CD_GITHUB_ACTIONS.md).

---

## Estructura y documentación técnica relacionada

La aplicación sigue una separación por paquetes bajo `app/src/main/java/com/example/` (`model`, `data`, `engine`, `io`, `updater`, `ui`) con **13 suites** (**89 pruebas `@Test`**) JVM/Robolectric en `app/src/test/` (también superadas en CI en el run [`51862849809`](https://github.com/blueorb14/Investigador/actions/runs/51862849809)). El desglose completo de directorios, clases, responsabilidades, seguridad de red, actualizador y relación entre capas se encuentra en [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md).

- **Arquitectura del código:** [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md)
- **Pipeline CI/CD y firma:** [docs/CI_CD_GITHUB_ACTIONS.md](docs/CI_CD_GITHUB_ACTIONS.md)
- **Distribución e instalación:** [docs/DISTRIBUCION.md](docs/DISTRIBUCION.md)
- **Especificación del formato `.rhub`:** [docs/RHUB_FORMAT.md](docs/RHUB_FORMAT.md)
- **Historial de cambios:** [CHANGELOG.md](CHANGELOG.md)
- **Política de seguridad:** [SECURITY.md](SECURITY.md)
- **Informes recientes:** [Auditoría de seguridad 0.3](docs/SECURITY_AUDIT_0.3.md) · [Limpieza histórica 0.3.0.0.1](docs/HISTORICAL_CLEANUP_AUDIT_0.3.0.0.1.md) · [Informe 0.3.0.0.1](docs/IMPLEMENTATION_REPORT_0.3.0.0.1.md) *(informes anteriores disponibles en `docs/`)*

---

## Contribución

Consulta [CONTRIBUTING.md](CONTRIBUTING.md) antes de abrir Pull Requests y [SECURITY.md](SECURITY.md) para reportar vulnerabilidades. Para errores o sugerencias usa [GitHub Issues](https://github.com/blueorb14/Investigador/issues). No incluyas información personal ni capturas con datos identificativos en issues, Pull Requests o documentación.

---

## Licencia y condiciones actuales

**Este repositorio no incluye actualmente un archivo `LICENSE`.**

Al ser un repositorio público en GitHub sin licencia explícita, cualquier persona puede leer e inspeccionar el código, **pero esto no concede derechos de copia, modificación, redistribución ni uso comercial**. Todos los derechos permanecen reservados al propietario (`blueorb14`) hasta que se decida y añada formalmente una licencia.

---

## English summary

**Research Hub** (`blueorb14/Investigador`, public repository, **BETA**, app version `0.3.0.0.1` / `versionCode 13`, latest BETA release `v0.3.0.0.1.0.2026-vc13-9ea17c3`, 89 JVM/Robolectric tests passing in CI run `51862849809`) is a local-first native Android app built with Kotlin, Jetpack Compose, Material 3, and Room. It organizes research notes, extracts structured content from static web pages with SSRF protections, packages investigations in `.rhub` (ZIP v1.0), and checks public GitHub Releases for beta updates without personal tokens. Extracting a web page does **not** verify factual accuracy. Research Hub does not currently integrate analytics, telemetry, crash-tracking, or advertising SDKs, nor AI generation/summarization features (subject to future evolution). Builds currently use a Debug certificate and `REQUEST_INSTALL_PACKAGES`, so distribution is via GitHub Releases rather than Google Play. No `LICENSE` file is defined yet.
