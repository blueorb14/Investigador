# Guía de CI/CD con GitHub Actions — Research Hub

Documentación técnica del flujo automatizado del repositorio público **`blueorb14/Investigador`**.

---

## 1. Propósito

El pipeline de CI/CD definido en:
- `.github/workflows/build-release-apk.yml`
- `.github/scripts/extract_release_meta.py`

automatiza la verificación mediante pruebas unitarias/Robolectric, la restauración de la firma permanente Debug, la compilación del APK, su validación técnica (`aapt2` y `apksigner`), la generación de metadatos/SHA-256 y la publicación en GitHub Releases (más archivo temporal como Artifact de Actions).

---

## 2. Disparadores del workflow

El workflow se ejecuta en:
- **`push` de etiquetas `v*`** (siempre como canal `beta`, `prerelease=true`, `make_latest=false`).
- **Ejecución manual (`workflow_dispatch`)** con los parámetros:
  - `channel` (`beta` o `stable`, por defecto `beta`; `stable` falla explícitamente mientras se compile variante Debug).
  - `publish_release` (booleano, por defecto `false` para compilación de verificación sin publicar Release).
  - `skip_existing_check` (booleano, por defecto `false` para impedir sobrescribir tags o Releases existentes).

Se define control de concurrencia global (`group: research-hub-release-global`, `cancel-in-progress: false`) independiente de la etiqueta para evitar condiciones de carrera sobre `versionCode`.

---

## 3. Permisos y seguridad

En `.github/workflows/build-release-apk.yml`:
- **Nivel global del workflow:** `permissions: contents: read`.
- **Job `test-build-release`:** `permissions: contents: write`.

**Alcance real del permiso:** el workflow contiene **un único job** (`test-build-release`) que ejecuta las pruebas, la compilación, la validación del APK y la publicación de la Release. Por lo tanto, el permiso `contents: write` **se aplica al job completo**, no a un job ni a una fase independiente de publicación.

*(Nota documental / propuesta separada: si en el futuro se desea aplicar mínimo privilegio estricto a nivel de job, sería necesario dividir el pipeline en dos jobs —uno de pruebas/compilación con `contents: read` y otro de publicación con `contents: write`—. Esta tarea documental no modifica el workflow.)*

Otras salvaguardas presentes en el workflow:
- Todas las acciones de terceros están fijadas a un SHA de commit de 40 caracteres (ver sección 10).
- El paso de verificación de tag existente utiliza variables de entorno (`GH_TOKEN`, `GH_REPO`, `TARGET_TAG`) sin interpolar `github.repository` directamente en shell.
- El archivo `debug.keystore` restaurado se elimina al final con `if: always()`.
- No se suben keystores privados, `.env` ni tokens personales al repositorio (excluidos en `.gitignore`).

---

## 4. Secrets y firma

Las compilaciones actuales (`0.1`–`0.3.0.0.1`) comparten el mismo certificado **Debug** para permitir actualizaciones encima sin perder datos de Room:

- **Alias:** `androiddebugkey`
- **DN del certificado:** `CN=Android Debug, O=Android, C=US`
- **SHA-256:** `19:DE:4A:91:7D:35:89:99:72:83:0F:39:05:51:3B:12:44:20:0D:82:6D:CB:BD:77:45:B6:A7:1F:18:AD:17:A7`
  *(compacto: `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`)*
- **SHA-1:** `F4:5E:E1:76:F1:E8:84:5E:A1:D9:5C:34:A0:E0:A6:15:BB:CE:68:2B`
- **Vigencia:** `23 Dec 2026` → `11 May 2054`

Si el secret de firma falta, **el workflow se detiene explícitamente** y no genera una clave aleatoria (una clave distinta impediría actualizar instalaciones existentes y provocaría `INSTALL_FAILED_UPDATE_INCOMPATIBLE`).

### Secrets de repositorio (GitHub → Settings → Secrets and variables → Actions)

| Secret | Obligatorio | Uso |
| --- | --- | --- |
| `ANDROID_DEBUG_KEYSTORE_BASE64` | **Sí** | Contenido Base64 en una sola línea de `debug.keystore`. |
| `ANDROID_DEBUG_KEYSTORE_PASS` | **Sí** | Contraseña del keystore (sin valores predeterminados en CI). |
| `ANDROID_DEBUG_KEY_ALIAS` | **Sí** | Alias de la clave (sin valores predeterminados en CI). |
| `ANDROID_EXPECTED_CERT_SHA256` | **Sí** | Huella esperada (`19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`); aborta la compilación y publicación si falta o no coincide (tanto en `build-release-apk.yml` como en `test-build-apk.yml`). |

### Alternativa futura: firma Release
`app/build.gradle.kts` declara también `signingConfigs.release`, que lee `KEYSTORE_PATH` (o `${rootDir}/my-upload-key.jks`), `STORE_PASSWORD` y `KEY_PASSWORD`. Pasar de Debug a una clave Release distinta impedirá actualizar encima de instalaciones Debug: habrá que exportar investigaciones a `.rhub`, desinstalar, instalar la nueva build e importar el respaldo.

### Permiso general en GitHub
En **Settings → Actions → General → Workflow permissions**, el repositorio debe permitir permisos de lectura y escritura para que `GITHUB_TOKEN` obtenga el permiso `contents: write` declarado en el job `test-build-release` y pueda publicar Releases y etiquetas.

---

## 5. Flujo de ejecución

En orden exacto, el único job `test-build-release` (`ubuntu-latest`) ejecuta:
1. Checkout completo del código (`fetch-depth: 0`).
2. Configuración de JDK 21 (Temurin) y Gradle (`gradle/actions/setup-gradle`).
3. Lectura dinámica de metadatos desde `app/build.gradle.kts` mediante `.github/scripts/extract_release_meta.py read-config` (construye tag único `v<FULL_VERSION>-vc<versionCode>-<shortSha>`).
4. Comprobación de que el tag y la Release no existan todavía en remoto (salvo `workflow_dispatch` con `skip_existing_check=false`).
5. Ejecución obligatoria de pruebas `:app:testDebugUnitTest`.
6. Archivo de reportes XML de pruebas (`if: always()`, retención de 30 días).
7. Restauración de `debug.keystore` desde `ANDROID_DEBUG_KEYSTORE_BASE64` y validación de su huella SHA-256.
8. Compilación de `:app:assembleDebug`.
9. Verificación del APK con `aapt2 dump badging` y `apksigner verify --verbose --print-certs`.
10. Generación de `build-metadata.json`, `<apk>.sha256` y `release-notes.md` con `extract_release_meta.py generate-release`.
11. Publicación de la GitHub Release, archivo de Artifacts (30 días) y borrado del `debug.keystore` temporal (`if: always()`).

---

## 6. Pruebas

- En CI se ejecuta `./gradlew :app:testDebugUnitTest --no-daemon --console=plain` **antes** de restaurar la firma o compilar el APK. Si cualquier prueba falla, el job aborta sin compilar ni publicar.
- Los reportes XML (`app/build/test-results/testDebugUnitTest/`) se archivan durante 30 días incluso en caso de fallo (`if: always()`).
- **Distinción de verificación:**
  - *Pruebas locales (JVM/Robolectric):* se pueden verificar en el entorno de desarrollo mediante `./gradlew :app:testDebugUnitTest --console=plain` (Linux/macOS) o `gradlew.bat :app:testDebugUnitTest --console=plain` (Windows).
  - *Pruebas en CI:* deben comprobarse en la pestaña **Actions** del repositorio público `https://github.com/blueorb14/Investigador/actions`.
  - *Pruebas en dispositivo Android físico:* no se ejecutan en CI ni en JVM/Robolectric.

---

## 7. Compilación y validación del APK

- El workflow compila exclusivamente la variante Debug (`./gradlew :app:assembleDebug --no-daemon --console=plain`).
- Copia el resultado a `release-out/<APK_NAME>`.
- Valida mediante `aapt2 dump badging` que `applicationId`, `versionCode` y `versionName` coincidan exactamente con los leídos de `app/build.gradle.kts`.
- Valida la firma con `apksigner verify --verbose --print-certs` y extrae `cert_sha256` y `cert_dn`.
- Genera con `extract_release_meta.py generate-release`:
  - `build-metadata.json`
  - `<apk>.sha256`
  - notas dinámicas (`notes_file`) basadas en los metadatos y resultados reales de pruebas.

---

## 8. Publicación de Releases

El repositorio **`blueorb14/Investigador` es público**: las Releases y sus adjuntos se pueden consultar y descargar directamente desde `https://github.com/blueorb14/Investigador/releases` sin necesidad de autenticación.

Parámetros configurados en `softprops/action-gh-release`:
- `tag_name`: tag único `v<FULL_VERSION>-vc<versionCode>-<shortSha>`.
- `target_commitish`: `${{ github.sha }}`.
- `name`: `"Research Hub <full_version> (vc<versionCode> · Debug)"`.
- `prerelease: true` (coherente con el estado **BETA** actual).
- `make_latest: false` (no marca una compilación Debug/BETA como Release estable).
- `fail_on_unmatched_files: true`.
- Adjuntos publicados: APK, `.sha256` y `build-metadata.json`.
- Además se guarda un Artifact de GitHub Actions (APK, `.sha256`, `build-metadata.json` y notas) durante 30 días.

### Estado verificable del repositorio remoto
- **Rama `main` (`git ls-remote`):** `9ea17c34718170ea57e157280cf5da98e9960efc`.
- **Etiquetas publicadas (`git ls-remote --tags`):** desde `v0.1` hasta `v0.3.0.0.1.0.2026-vc13-9ea17c3` (incluyendo `v0.1.1.2.0.2026-vc4-a795aff`, `v0.1.2.0.0.2026-vc5-94b5299`, `v0.2.1.0.0.2026-vc6-05ecf84`, `v0.2.1.1.0.2026-vc7-5a97a01`, `v0.2.1.4.0.2026-vc10-a2bf448`, `v0.2.1.4.0.2026-vc10-f98b0f2`, `v0.3.0.0.0.2026-vc12-7771384`, `v0.3.0.0.1.0.2026-vc13-0869293`, `v0.3.0.0.1.0.2026-vc13-4f92e9d` y `v0.3.0.0.1.0.2026-vc13-9ea17c3`).
- **Última ejecución CI confirmada (API pública de GitHub Actions):** run [`51862849809`](https://github.com/blueorb14/Investigador/actions/runs/51862849809) sobre `9ea17c3` (`event: push`, `status: completed`, `conclusion: success`, `2026-12-25T23:15:35Z`), ya con las 5 acciones fijadas por SHA y `make_latest: false`.
- **Última Release BETA confirmada (API pública de Releases):** [`v0.3.0.0.1.0.2026-vc13-9ea17c3`](https://github.com/blueorb14/Investigador/releases/tag/v0.3.0.0.1.0.2026-vc13-9ea17c3) (`prerelease: true`, `draft: false`, publicada `2026-12-25T23:17:27Z`, adjuntos APK, `.sha256` y `build-metadata.json`). El `build-metadata.json` publicado registra `89/89` pruebas superadas (`0` fallos, `0` errores, `0` omitidas) y certificado SHA-256 `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`. El endpoint `/releases/latest` devuelve HTTP `404`, confirmando que ninguna pre-release está marcada como estable.
- **Pendiente de verificación:** los logs internos completos del runner, la ejecución de `gradlew.bat` en Windows real, la validación extremo a extremo del actualizador en dispositivo Android físico y las pruebas visuales/táctiles en hardware real no se han verificado desde este entorno.

---

## 9. Canal BETA y comportamiento del actualizador

- `GitHubUpdateClient` consulta `GET /repos/blueorb14/Investigador/releases?per_page=30` por HTTPS público sin cabeceras `Authorization`.
- Descarta siempre borradores (`draft`), tags inválidos y URLs que no pertenezcan a `https://github.com/blueorb14/Investigador/`.
- `AppInfo.IS_BETA_CHANNEL` vale `true`; `ResearchViewModel` pasa `allowPrereleases = AppInfo.IS_BETA_CHANNEL` al cliente para detectar las builds publicadas con `prerelease: true`.
- La interfaz (`HomeScreen`, `SettingsScreen` y mensaje manual en `ResearchViewModel`) añade explícitamente la etiqueta **`(beta)`** cuando `release.isPrerelease == true`.
- El constructor de `GitHubUpdateClient` mantiene `allowPrereleases = false` como valor por defecto para permitir pruebas estrictas de canal estable.
- `VersionComparator` admite tags de 6 y 7 segmentos; si dos compilaciones comparten `FULL_VERSION`, desempata por `versionCode` y después por `published_at`.
- La app declara `REQUEST_INSTALL_PACKAGES` desde `0.1.2` para lanzar el instalador nativo (tras verificar tamaño, SHA-256, `applicationId`, `versionCode` y certificado, y siempre con confirmación del usuario). Por este permiso no es elegible para Google Play Creator Program.

---

## 10. Acciones fijadas por SHA

Todas las referencias `uses:` de `.github/workflows/build-release-apk.yml` coinciden con sus SHAs de commit de 40 caracteres verificados contra `git ls-remote`:

| Línea(s) en workflow | Acción | Versión de referencia | SHA fijado |
| --- | --- | --- | --- |
| L30 | `actions/checkout` | `v4.4.0` | `11d5960a326750d5838078e36cf38b85af677262` |
| L35 | `actions/setup-java` | `v4.9.1` | `cf277c60eb25467037889841efdb72551f06f6c3` |
| L41 | `gradle/actions/setup-gradle` | `v4.4.4` | `748248ddd2a24f49513d8f472f81c3a07d4d50e1` |
| L69, L171 | `actions/upload-artifact` | `v4.6.2` | `ea165f8d65b6e75b540449e92b4886f43607fa02` |
| L156 | `softprops/action-gh-release` | `v2.6.2` | `3bb12739c298aeb8a4eeaf626c5b8d85266b0e65` |

---

## 11. Diagnóstico de errores

| Síntoma / error en Actions | Causa probable | Acción recomendada |
| --- | --- | --- |
| `Falta el secret ANDROID_DEBUG_KEYSTORE_BASE64` | El secret no está configurado o quedó vacío. | Añadir `ANDROID_DEBUG_KEYSTORE_BASE64` en *Settings → Secrets and variables → Actions*. |
| `No se pudo leer la huella SHA-256 de debug.keystore` | Base64 truncado/corrupto o alias/contraseña incorrectos. | Regenerar el Base64 en una sola línea y comprobar `ANDROID_DEBUG_KEYSTORE_PASS` / `ANDROID_DEBUG_KEY_ALIAS`. |
| `Incompatibilidad de firma` | La huella del keystore restaurado difiere de `ANDROID_EXPECTED_CERT_SHA256`. | Verificar que se cargó el keystore correcto; **no** omitir la verificación si se pretende actualizar instalaciones previas. |
| `La release/etiqueta '...' ya existe` | Se relanzó el workflow sobre la misma `FULL_VERSION`, `versionCode` y commit. | Incrementar versión/`versionCode` cuando corresponda publicar una nueva build, o usar un nuevo commit. |
| Fallo en `:app:testDebugUnitTest` | Una prueba JVM o Robolectric no pasó. | Descargar el Artifact `test-reports-<tag>` y corregir la regresión antes de volver a compilar. |
| Error de permisos al crear Release/tag | Permiso de escritura deshabilitado en *Workflow permissions*. | Comprobar *Settings → Actions → General → Workflow permissions*. |
| Error en `aapt2` / `apksigner` | Discrepancia de metadatos o firma ausente en el APK generado. | Revisar `app/build.gradle.kts` y la salida del paso de compilación en el log de Actions. |
