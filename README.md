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

![Estado: BETA](https://img.shields.io/badge/estado-BETA-amber)
![Android minSdk 24](https://img.shields.io/badge/Android-minSdk%2024%20%7C%20targetSdk%2037-3DDC84)

*(No se incluyen badges dinámicos de GitHub Actions o Releases hasta confirmar la visibilidad pública del repositorio.)*

Aplicación Android nativa (**Kotlin + Jetpack Compose + Material 3 + Room**) de almacenamiento local para crear, organizar, importar y exportar investigaciones con extracción estructurada de páginas web, formato propio `.rhub` (ZIP v1.0) y comprobación de actualizaciones en GitHub Releases.

- **Versión actual:** `0.3.0.0.1` (`0.3.0.0.1.0.2026`, `versionCode = 13`)
- **applicationId:** `com.aistudio.researchhub.bhxkrn`
- **Idioma de la interfaz:** Español
- **Repositorio:** [`blueorb14/Investigador`](https://github.com/blueorb14/Investigador) *(la visibilidad depende de la configuración actual en GitHub)*
- **Releases:** [`github.com/blueorb14/Investigador/releases`](https://github.com/blueorb14/Investigador/releases)

---

## Qué hace y qué no hace Research Hub

> **Principio importante:** **extraer contenido de una página web NO equivale a verificar su veracidad.** Research Hub registra el estado técnico de extracción y conserva las fuentes como `UNVERIFIED` (sin verificación factual automática). La revisión crítica y validación de los datos corresponde siempre al usuario.

### Qué hace
- Crea, edita, busca, organiza y elimina investigaciones localmente en SQLite/Room.
- Extrae texto estructurado, encabezados, listas, citas/enlaces (`MAX_LINKS = 25`), tablas (`MAX_TABLE_ROWS = 200`), bloques de código e imágenes (`MAX_IMAGES = 15`, `3 MB`/imagen, `12 MB`/investigación) de páginas HTML estáticas.
- Exporta e importa investigaciones en `.rhub` (ZIP v1.0, máximo `128` entradas y `25 MB` descomprimidos) y exporta/importa Markdown (`.md`) además de importación `.json` y `.txt` (`≤ 5 MB`).
- Comprueba manualmente o cada 24 h si existen nuevas versiones BETA en GitHub Releases por HTTPS público (sin tokens personales).

### Qué no hace
- No verifica automáticamente si una fuente dice la verdad ni reemplaza la revisión humana.
- No utiliza IA, modelos Gemini, chatbots ni servicios en la nube propios para resumir o responder preguntas.
- No procesa PDFs, OCR, archivos multimedia ni aplicaciones web (SPAs) que dependan exclusivamente de JavaScript.
- No sincroniza datos entre dispositivos ni requiere cuenta de usuario.

---

## Estado real de funcionalidades

| Estado | Funcionalidad | Alcance y límites reales |
| --- | --- | --- |
| **Implementada y verificada (JVM/local)** | Base de datos Room v2 | CRUD local y migración no destructiva `MIGRATION_1_2` (`extraction_diagnostics_json`), sin `fallbackToDestructiveMigration()`. |
| **Implementada y verificada (JVM/local)** | Formato `.rhub` (ZIP v1.0) | Empaquetado/lectura con validación Zip Slip, anulación de `localPath` externos, tope de `128` entradas y `25 MB` descomprimidos. |
| **Implementada y verificada (JVM/local)** | Controles de red y SSRF (`NetworkSecurityGuard`) | `SafeDns` y `SafeRedirectInterceptor` activos en `UrlExtractor` e `ImageAssetManager` (`allowLocalAddressesForTesting = false` por defecto); bloquean loopback, RFC 1918, CGNAT, link-local/metadatos (`169.254.169.254`), IPv6 ULA y credenciales embebidas. |
| **Implementada, pendiente de validación en dispositivo** | Interfaz Jetpack Compose y navegación | 5 secciones (`Inicio`, `Nueva`, `Historial`, `Biblioteca`, `Ajustes`) y vista documental en 5 apartados. Requiere comprobación visual y táctil en Moto G52 (Android 13). |
| **Implementada, pendiente de validación en dispositivo** | Extractor web, imágenes, tablas y código | Cobertura automatizada con fixtures locales/sintéticos y snapshots. Falta validación física con descarga de imágenes en Compose, tablas grandes desplazables y captura real de `cppreference` (`HTTP 403` en entorno aislado). |
| **Experimental** | Actualizador integrado (canal BETA) | Configurado para descubrir compilaciones `prerelease: true` (`AppInfo.IS_BETA_CHANNEL = true`) etiquetadas como `(beta)`, ignorar borradores (`draft`) y validar tamaño, SHA-256, `applicationId`, `versionCode` y certificado. Pendiente de validación E2E real en repositorio público y dispositivo físico. |
| **No implementada** | Fase `0.2.2` | No iniciada. |
| **No implementada** | Procesamiento PDF / OCR / JS SPAs | Fuera del alcance actual. |
| **No implementada** | Sincronización en la nube / cuentas | La app es estrictamente local. |

---

## Capturas de pantalla

*Pendiente: actualmente no se incluyen capturas reales del dispositivo físico (Moto G52). No se muestran imágenes simuladas.*

---

## Privacidad y conexiones de red

Research Hub no incluye SDKs de analítica, telemetría, seguimiento de fallos, publicidad ni llamadas a IA/Gemini en `app/src/main`.

Las **únicas** conexiones de red que realiza la aplicación son:
1. **Actualizador integrado (GitHub Releases):** peticiones `HTTPS` sin credenciales hacia `api.github.com`, `github.com` y `githubusercontent.com` (forzado por `network_security_config.xml`) al comprobar manualmente o cada 24 h.
2. **Extracción web:** peticiones a las URLs introducidas explícitamente por el usuario (se permite `http://` únicamente en `<base-config>` para sitios de investigación sin HTTPS).
3. **Recursos externos referenciados:** descarga de imágenes vinculadas desde las páginas HTML que el usuario decide extraer, filtradas por `NetworkSecurityGuard`.

**Respaldo del sistema Android:** el manifiesto mantiene `android:allowBackup="true"` con las reglas estándar del proyecto (`backup_rules.xml` y `data_extraction_rules.xml`).

---

## Guía para usuarios

### Instalación y actualización
1. Descarga el APK y su archivo `.sha256` desde [Releases](https://github.com/blueorb14/Investigador/releases). *(Mientras el repositorio sea privado, usa un navegador autenticado en GitHub.)*
2. Verifica la integridad SHA-256 del archivo descargado antes de instalarlo.
3. Si Android lo solicita, habilita *Instalar aplicaciones desconocidas* para tu navegador o gestor de archivos.
4. Para actualizar conservando tus investigaciones en Room, el APK debe compartir el mismo `applicationId` (`com.aistudio.researchhub.bhxkrn`), la **misma clave de firma** y un `versionCode` superior.

### Permisos declarados
- `INTERNET` y `ACCESS_NETWORK_STATE`: extracción web y comprobación de actualizaciones.
- `REQUEST_INSTALL_PACKAGES`: permite lanzar el instalador nativo de Android tras descargar y verificar un APK (siempre requiere confirmación manual). **Por este permiso, la app no es elegible para Google Play Creator Program.**

---

## Guía para desarrolladores

### Requisitos
- **JDK:** 21 (Temurin recomendado)
- **Gradle Wrapper:** `9.3.1`
- **AGP / Kotlin / KSP:** `9.1.1` / `2.4.21` / `2.3.14`
- **Android SDK:** `compileSdk 37`, `targetSdk 37`, `minSdk 24`

### Pruebas y compilación
```bash
git clone https://github.com/blueorb14/Investigador.git
cd Investigador

# Ejecutar pruebas unitarias y Robolectric
./gradlew :app:testDebugUnitTest --console=plain

# Compilar APK Debug
./gradlew :app:assembleDebug --console=plain
```

### Firma Debug en clonaciones limpias (importante)
`signingConfigs.debugConfig` en `app/build.gradle.kts` espera `${rootDir}/debug.keystore` (alias `androiddebugkey`, contraseña `android`). Ese archivo **no se incluye en Git** (está en `.gitignore`).
- Si clonas el repositorio para probar cambios localmente y no tienes el keystore original, genera uno temporal para compilar:
  ```bash
  keytool -genkeypair -v -keystore debug.keystore -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
  ```
- **Advertencia:** las compilaciones actuales se firman con certificado **Debug** (huella SHA-256 oficial registrada en [docs/CI_CD_GITHUB_ACTIONS.md](docs/CI_CD_GITHUB_ACTIONS.md)). Si compilas con una clave distinta, **no podrás actualizar encima** de una instalación previa sin desinstalar (exporta tus `.rhub` antes).
- La configuración de firma y los Secrets de GitHub Actions se documentan en [docs/CI_CD_GITHUB_ACTIONS.md](docs/CI_CD_GITHUB_ACTIONS.md).

### Estructura principal
- `app/src/main/java/com/example/model/` — Modelos de dominio y `ExtractionDiagnostics`.
- `app/src/main/java/com/example/data/` — Room v2, DAO, `MIGRATION_1_2` y repositorio.
- `app/src/main/java/com/example/engine/` — Extractor HTML, `NetworkSecurityGuard`, `ImageAssetManager` y `CodeLanguageDetector`.
- `app/src/main/java/com/example/io/` — `.rhub`, Markdown, importación acotada y `ShareHelper`.
- `app/src/main/java/com/example/updater/` — Cliente público GitHub Releases, verificador SHA-256/firma y utilidades de actualización.
- `app/src/main/java/com/example/ui/` — Pantallas Compose, `ResearchViewModel` y tema Material 3.
- `.github/workflows/build-release-apk.yml` — Workflow CI/CD con acciones fijadas por SHA de commit.

---

## Contribuir, seguridad e historial

- **Guía de contribución:** [CONTRIBUTING.md](CONTRIBUTING.md)
- **Reporte de vulnerabilidades:** [SECURITY.md](SECURITY.md) *(consulta también cómo usar Private Vulnerability Reporting)*
- **Problemas y sugerencias:** [GitHub Issues](https://github.com/blueorb14/Investigador/issues)
- **Historial de cambios y versiones anteriores:** [CHANGELOG.md](CHANGELOG.md)
- **Especificación `.rhub` y distribución:** [docs/RHUB_FORMAT.md](docs/RHUB_FORMAT.md) · [docs/DISTRIBUCION.md](docs/DISTRIBUCION.md) · [docs/CI_CD_GITHUB_ACTIONS.md](docs/CI_CD_GITHUB_ACTIONS.md)
- **Informes recientes:** [Auditoría de seguridad 0.3](docs/SECURITY_AUDIT_0.3.md) · [Limpieza histórica 0.3.0.0.1](docs/HISTORICAL_CLEANUP_AUDIT_0.3.0.0.1.md) · [Informe 0.3.0.0.1](docs/IMPLEMENTATION_REPORT_0.3.0.0.1.md) *(informes `0.1`–`0.2.1.4.1` disponibles en `docs/`)*

---

## Licencia

**Este repositorio no incluye actualmente un archivo `LICENSE`.**

Por defecto, publicar código en GitHub permite leerlo e inspeccionarlo, **pero no concede derechos de copia, modificación, redistribución ni uso comercial**. Todos los derechos permanecen reservados al propietario (`blueorb14`) hasta que se decida y añada explícitamente una licencia.

---

## English summary

**Research Hub** (`blueorb14/Investigador`, currently **BETA** `0.3.0.0.1`, `versionCode 13`) is a local-first native Android app built with Kotlin, Jetpack Compose, Material 3, and Room. It organizes research notes, extracts structured content (headings, lists, links, tables, code blocks, and images) from static web pages with SSRF protections, packages investigations in the custom `.rhub` (ZIP v1.0) format, and checks GitHub Releases for beta updates without personal tokens. Extracting a page does **not** verify factual accuracy. No analytics, telemetry, ads, or AI APIs are used in `app/src/main`. Builds currently use a Debug certificate and `REQUEST_INSTALL_PACKAGES`, so distribution is via GitHub Releases rather than Google Play. No `LICENSE` file is defined yet.
