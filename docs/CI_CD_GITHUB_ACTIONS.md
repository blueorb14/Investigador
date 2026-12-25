# Guía de CI/CD con GitHub Actions — Research Hub

Flujo automatizado configurado en:
- `.github/workflows/build-release-apk.yml`
- `.github/scripts/extract_release_meta.py`

Se activa automáticamente con cada **`push` a la rama `main`**, con etiquetas `v*` o manualmente mediante `workflow_dispatch`.

---

## 1. Auditoría de firma actual (crítica para actualizar sin perder datos)

Los APKs generados en la serie `0.1`–`0.3` comparten el mismo certificado `debug.keystore`:
- **Alias:** `androiddebugkey`
- **DN del certificado:** `CN=Android Debug, O=Android, C=US`
- **SHA-256:** `19:DE:4A:91:7D:35:89:99:72:83:0F:39:05:51:3B:12:44:20:0D:82:6D:CB:BD:77:45:B6:A7:1F:18:AD:17:A7`
  *(formato compacto: `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`)*
- **SHA-1:** `F4:5E:E1:76:F1:E8:84:5E:A1:D9:5C:34:A0:E0:A6:15:BB:CE:68:2B`
- **Vigencia:** `23 Dec 2026` → `11 May 2054`

> **Problema corregido del workflow anterior:** antes, GitHub Actions generaba un `debug.keystore` aleatorio nuevo con `keytool -genkeypair` en cada ejecución. Ese APK **no podía actualizar** las instalaciones existentes (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). El nuevo flujo **se detiene explícitamente** si falta el secret de firma permanente.

---

## 2. Configuración obligatoria de GitHub Secrets (propietario)

Ve a **GitHub → `blueorb14/Investigador` → Settings → Secrets and variables → Actions → New repository secret**:

| Secret | Obligatorio | Valor |
| --- | --- | --- |
| `ANDROID_DEBUG_KEYSTORE_BASE64` | **Sí** | Contenido Base64 en una sola línea de tu `debug.keystore` actual (en Linux/macOS: `base64 -w 0 debug.keystore`, en PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("debug.keystore"))`). |
| `ANDROID_EXPECTED_CERT_SHA256` | Recomendado | `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7` (verifica automáticamente que el keystore restaurado coincide antes de publicar). |
| `ANDROID_DEBUG_KEYSTORE_PASS` | Opcional | Contraseña del keystore (por defecto `android`). |
| `ANDROID_DEBUG_KEY_ALIAS` | Opcional | Alias de la clave (por defecto `androiddebugkey`). |

> **Seguridad:** nunca subas `debug.keystore`, `debug.keystore.base64`, `*.jks`, tokens ni `.env` al repositorio. Ya están excluidos en `.gitignore`.

### Alternativa futura: clave Release permanente
Si deseas pasar a compilaciones **Release** firmadas con tu propia clave permanente:
1. Genera un `.jks` dedicado una sola vez fuera del repo (`keytool -genkeypair ... -alias upload`).
2. Configura `KEYSTORE_PATH`, `STORE_PASSWORD` y `KEY_PASSWORD` en GitHub Secrets (ya referenciados en `signingConfigs.release` de `app/build.gradle.kts`).
3. **Consecuencia obligatoria:** cambiar de certificado Debug a Release impide actualizar directamente encima de la app Debug. Deberás exportar tus investigaciones a `.rhub`, desinstalar la versión Debug, instalar la Release e importar el `.rhub`.

---

## 3. Permisos requeridos del repositorio

En **Settings → Actions → General → Workflow permissions**:
- Selecciona **Read and write permissions** (desde `0.3`, el workflow declara `permissions: contents: read` por defecto y eleva `contents: write` únicamente en el job de publicación).

---

## 4. Qué hace automáticamente cada `push` a `main`

1. Lee `applicationId`, `versionCode`, `versionName`, `FULL_VERSION`, `PUBLIC_VERSION`, `minSdk` y `targetSdk` directamente desde `app/build.gradle.kts` (sin valores fijos).
2. Construye un identificador/tag **único** compatible con `VersionComparator`: `v<FULL_VERSION>-vc<versionCode>-<shortSha>`.
3. Verifica que no exista ya una Release ni etiqueta remota con ese nombre (evita sobrescribir publicaciones anteriores).
4. Ejecuta `:app:testDebugUnitTest` **antes** de compilar. Archiva los reportes XML aunque fallen las pruebas (`if: always()`). Si una prueba falla, **no compila ni publica**.
5. Restaura `debug.keystore` desde `ANDROID_DEBUG_KEYSTORE_BASE64` y valida su huella SHA-256.
6. Compila `:app:assembleDebug`.
7. Comprueba el APK con `aapt2 dump badging` y `apksigner verify --verbose --print-certs`.
8. Genera `build-metadata.json`, `<apk>.sha256` y `release-notes.md` con datos reales de la compilación, commit, fecha UTC y resumen de pruebas.
9. Publica una **GitHub Release** con el APK, su `.sha256` y `build-metadata.json`.
10. Archiva todo como **Artifact de Actions** durante 30 días y elimina el `debug.keystore` temporal del runner (`if: always()`).

---

## 5. Cómo detecta la nueva versión el actualizador interno

- `GitHubUpdateClient` consulta `GET /repos/blueorb14/Investigador/releases?per_page=30` por HTTPS público **sin** enviar ni solicitar tokens personales (`Authorization`).
- Filtra borradores (`draft`), tags inválidos y URLs que no pertenezcan a `https://github.com/blueorb14/Investigador/`.
- **Canal BETA alineado:** `AppInfo.IS_BETA_CHANNEL` es `true`, y `ResearchViewModel` pasa `allowPrereleases = AppInfo.IS_BETA_CHANNEL` al cliente para descubrir las compilaciones BETA publicadas por CI con `prerelease: true`. El workflow publica con `prerelease: true` y `make_latest: false` (para no marcar una build Debug/BETA como Release estable). La interfaz etiqueta explícitamente estas actualizaciones como `(beta)`. El constructor de `GitHubUpdateClient` conserva `allowPrereleases = false` como valor por defecto para permitir pruebas estrictas de canal estable.
- `VersionComparator` soporta tanto tags de 6 segmentos (`0.2.1.4.0.2026`) como de 7 segmentos (`0.2.1.4.1.0.2026`, `0.3.0.0.1.0.2026`).
- Si dos compilaciones comparten la misma `FULL_VERSION`, desempata por `versionCode` (parseado de las notas) y después por `published_at`.
- Muestra avisos claros en español sin exponer detalles técnicos internos.
- A partir de `0.1.2`, la app declara `REQUEST_INSTALL_PACKAGES`, verifica tamaño, SHA-256, `applicationId`, `versionCode` y certificado e invoca el instalador nativo de Android (siempre con confirmación manual del usuario). Por ello no es elegible para Google Play Creator Program.

### Acciones de terceros fijadas por SHA de commit
Todas las referencias `uses:` en `.github/workflows/build-release-apk.yml` están fijadas a su SHA de commit de 40 caracteres (verificado con `git ls-remote`):

| Acción | Versión de referencia | SHA fijado |
| --- | --- | --- |
| `actions/checkout` | `v4.4.0` | `11d5960a326750d5838078e36cf38b85af677262` |
| `actions/setup-java` | `v4.9.1` | `cf277c60eb25467037889841efdb72551f06f6c3` |
| `gradle/actions/setup-gradle` | `v4.4.4` | `748248ddd2a24f49513d8f472f81c3a07d4d50e1` |
| `actions/upload-artifact` | `v4.6.2` | `ea165f8d65b6e75b540449e92b4886f43607fa02` |
| `softprops/action-gh-release` | `v2.6.2` | `3bb12739c298aeb8a4eeaf626c5b8d85266b0e65` |

---

## 6. Limitaciones actuales

- Este entorno aislado no dispone de `.git`, CLI `gh` ni credenciales del repositorio remoto; por lo tanto, **la verificación real en GitHub Actions queda pendiente** hasta que el propietario suba los cambios a `main` y confirme los secrets configurados.
- En repositorios privados, la app móvil de GitHub puede fallar al redirigir la descarga de Assets; usa un navegador autenticado en GitHub para descargar el APK y su `.sha256`.
