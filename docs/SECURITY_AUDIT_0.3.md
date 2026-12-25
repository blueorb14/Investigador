# Auditoría y Endurecimiento de Seguridad — Research Hub `0.3`

- **Versión pública:** `0.3`
- **Versión completa:** `0.3.0.0.0.2026`
- **versionCode:** `12`
- **applicationId:** `com.aistudio.researchhub.bhxkrn`
- **Base de partida:** `0.2.1.4.1.0.2026` (`versionCode = 11`)

## 1. Alcance de la auditoría
Revisión estática y pruebas de regresión sobre:
- Capa de red (`UrlValidator`, `UrlExtractor`, `ImageAssetManager`, `GitHubUpdateClient`, `ApkUpdateDownloader`).
- Configuración Android (`AndroidManifest.xml`, `network_security_config.xml`, permisos, `FileProvider`).
- Importación y almacenamiento local (`TextImportManager`, `RhubFormatManager`, `ShareHelper`, `ResearchDatabase`).
- Flujo CI/CD (`.github/workflows/build-release-apk.yml`, `.github/scripts/extract_release_meta.py`).
- Búsqueda estática de secretos en `112` archivos de texto y contenido ZIP del APK.

## 2. Hallazgos confirmados y correcciones implementadas

| ID | Área | Riesgo confirmado | Estado en `0.3` | Corrección y evidencia |
| --- | --- | --- | --- | --- |
| `SEC-01` | Red (`UrlValidator`, `UrlExtractor`, `ImageAssetManager`) | Solo validaba prefijo `http://`/`https://`; permitía loopback, RFC 1918, `169.254.169.254`, credenciales embebidas y redirecciones internas. | **Corregido** | Nuevo `NetworkSecurityGuard` con bloqueo IPv4/IPv6 (incl. `::ffff:*`, CGNAT, ULA, multicast, `localhost`, enteros/hex), `SafeDns` y `SafeRedirectInterceptor`. Bandera `allowLocalAddressesForTesting` en `false` por defecto. |
| `SEC-02` | Importación (`TextImportManager`) | `inputStream.readBytes()` leía el flujo completo en RAM antes de comprobar el tope de `5 MB`. | **Corregido** | Lectura incremental acotada en bloques de `8 KB` que aborta al superar `MAX_IMPORT_BYTES`. |
| `SEC-03` | Paquetes `.rhub` (`RhubFormatManager`) | Un archivo `.rhub` manipulado podía conservar un `localPath` externo si el archivo existía en el dispositivo. | **Corregido** | Se anula siempre todo `localPath` que no provenga del prefijo seguro `rhub-zip:`. Se añadió comprobación canónica `ImageAssetManager.isInsideDirectory(...)` antes de escribir imágenes restauradas. |
| `SEC-04` | Caché de imágenes (`ImageAssetManager`) | Reutilizaba `existingLocal` sin verificar confinamiento dentro de `researchDir`; `User-Agent` fijo en `0.2.1.2`. | **Corregido** | Confinamiento canónico obligatorio con `isInsideDirectory(...)` y `User-Agent` dinámico (`AppInfo.PUBLIC_VERSION`). |
| `SEC-05` | Intents externos (`ShareHelper`) | `openExternalUrl()` abría cualquier esquema recibido en `Uri.parse(url)` (`intent://`, `file://`, `javascript:`). | **Corregido** | Validación estricta `isAllowedExternalScheme(...)` que admite exclusivamente `http` y `https`. |
| `SEC-06` | Transporte Android (`network_security_config.xml`) | No existía restricción a nivel de sistema operativo para dominios de GitHub. | **Corregido** | Nuevo `res/xml/network_security_config.xml` con `cleartextTrafficPermitted="false"` para `github.com`, `api.github.com` y `githubusercontent.com`, enlazado en `AndroidManifest.xml`. |
| `SEC-07` | CI/CD (`build-release-apk.yml`) | Permiso `contents: write` global a nivel de workflow, interpolación directa `${{ github.repository }}` dentro de `run:` y entrada `skip_existing_check` no honrada. | **Corregido** | `permissions: contents: read` por defecto (escritura limitada al job), variable de entorno `GH_REPO` y condición `if:` conectada a `skip_existing_check`. |
| `SEC-08` | Textos obsoletos (`UrlExtractor`) | Mensaje de error mencionaba `"Esta versión 0.1"`. | **Corregido** | Texto actualizado sin versión rígida. |

## 3. Verificación y artefacto `0.3`
- **Pruebas automatizadas:** `80/80` exitosas (`0` fallos, `0` errores, `0` omitidas), incluyendo la suite `Security03Test` (incluye prueba con ZIP `.rhub` malicioso artesanal, flujo infinito >5 MB, `SafeDns`, redirecciones hacia loopback/HTTP y bloqueo de esquemas).
- **APK:** `dist/ResearchHub-v0.3-debug.apk`
- **Tamaño:** `22,511,135` bytes
- **SHA-256:** `0e633ce2fff45d9e293a9259c24b90bd8c2c7978d3e064d4f5a4282827d175e6`
- **Certificado V2 SHA-256:** `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`
- **`network_security_config.xml` incluido en APK:** `true`
- **Escaneo estático de secretos:** `0` hallazgos en `112` archivos de texto y `0` entradas sospechosas en el APK.
- **`LICENSE`:** ausente (no se creó ninguna licencia sin autorización del propietario).

## 4. Riesgos residuales y verificaciones pendientes del propietario
1. **Historial de Git no auditado aquí:** este entorno no contiene `.git` ni `gh`. Antes de publicar el repositorio, ejecuta `gitleaks detect --source . --verbose` o revisa todo el historial en GitHub.
2. **Fijación por SHA en GitHub Actions:** `actions/checkout@v4`, `actions/setup-java@v4`, `gradle/actions/setup-gradle@v4`, `actions/upload-artifact@v4` y `softprops/action-gh-release@v2` usan etiquetas mutables. No se inventaron hashes SHA; conviene fijarlos a SHA verificados desde GitHub.
3. **Política de `prerelease: true` en CI:** el actualizador `0.2.1.4.1+` ignora `prerelease = true` por defecto; el workflow sigue marcando compilaciones Debug como `prerelease: true`. Decide explícitamente si las próximas compilaciones verificadas se publicarán como estables o bajo un canal separado.
4. **`usesCleartextTraffic="true"` en `<base-config>`:** se conserva exclusivamente para permitir extraer URLs `http://` introducidas manualmente por el usuario; los dominios de GitHub exigen HTTPS a nivel de SO.
5. **Firma Debug y `REQUEST_INSTALL_PACKAGES`:** siguen vigentes para conservar compatibilidad de actualización en dispositivos de prueba y habilitar el instalador nativo fuera de Google Play.
6. **`SecureTokenStore.kt`:** permanece únicamente para limpiar de forma silenciosa cualquier token heredado guardado antes de `0.2.1.4.1` durante el arranque.
7. **Validación física pendiente:** pruebas en dispositivo Android físico y prueba extremo a extremo del actualizador tras hacer público el repositorio.
