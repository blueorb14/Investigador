# Guía de contribución — Research Hub

Gracias por revisar **Research Hub** (`blueorb14/Investigador`). Antes de proponer cambios, ten en cuenta las reglas y el estado actual del repositorio público.

## Estado y alcance actual
- **Versión actual de la aplicación:** `0.3.0.0.1` (`0.3.0.0.1.0.2026`, `versionCode = 13`).
- **Etapa documental:** `0.3.0.0.2` (sin incremento de `versionCode`/`versionName` ni nueva publicación de APK).
- **Estado del proyecto:** **BETA** (`0.2.2` no iniciada).
- **No** reorganices el roadmap ni adelantes funcionalidades de `0.2.2` sin autorización explícita del propietario.
- Conserva intactos `applicationId` (`com.aistudio.researchhub.bhxkrn`), la compatibilidad del formato `.rhub` v1.0, las migraciones no destructivas de Room (`MIGRATION_1_2`) y la configuración de firma existente en `app/build.gradle.kts`.

## Estructura del proyecto
Consulta [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md) para ver los directorios, paquetes (`model`, `data`, `engine`, `io`, `updater`, `ui`), capas y las **13 suites** de pruebas JVM/Robolectric en `app/src/test/`.

## Requisitos del entorno
- JDK 21 (Temurin recomendado)
- Gradle Wrapper (`9.3.1`)
- Android SDK (`compileSdk 37`, `targetSdk 37`, `minSdk 24`)

## Verificación antes de enviar cambios
Ejecuta las pruebas y, cuando corresponda a cambios de código, la compilación local antes de abrir un Pull Request:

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

> Ambos wrappers (`gradlew` y `gradlew.bat`) están configurados para **Gradle `9.3.1`** (`gradle/wrapper/gradle-wrapper.properties`).

> **Nota sobre `debug.keystore`:** `signingConfigs.debugConfig` en `app/build.gradle.kts` espera `${rootDir}/debug.keystore` (alias `androiddebugkey`, contraseña `android`), excluido de Git mediante `.gitignore`. Si generas un keystore temporal propio para compilar localmente, ten presente que un APK firmado con un certificado distinto no se instalará como actualización encima de una build oficial sin desinstalar antes.

Indica en tu descripción de Pull Request:
1. Qué pruebas ejecutaste realmente y su resultado.
2. Si validaste en un **dispositivo Android físico** o únicamente en JVM/Robolectric.
3. Cualquier limitación pendiente (no inventes resultados de pruebas).

## Políticas actuales de GitHub Actions
El workflow `.github/workflows/build-release-apk.yml` ejecuta un único job (`test-build-release`):
- Declara `permissions: contents: read` a nivel global y `permissions: contents: write` sobre el job `test-build-release` completo.
- Fija todas las acciones de terceros a SHAs de commit de 40 caracteres verificados.
- Ejecuta `:app:testDebugUnitTest` antes de compilar y aborta si alguna prueba falla o falta el secret de firma.
- Publica compilaciones Debug/BETA con `prerelease: true` y `make_latest: false`.

Consulta los detalles en [docs/CI_CD_GITHUB_ACTIONS.md](docs/CI_CD_GITHUB_ACTIONS.md).

## Privacidad, seguridad y archivos excluidos
- **No publiques información personal** en código, comentarios, documentación, capturas, issues ni Pull Requests: modelos de dispositivos personales, correos personales, nombres de usuario, rutas locales identificativas ni datos de diagnóstico privados. Utiliza expresiones genéricas como *dispositivo Android físico* o *dispositivo de prueba*.
- **Nunca** incluyas en commits, issues ni Pull Requests:
  - `debug.keystore`, `debug.keystore.base64`, `*.jks`, `*.keystore`, `*.pem`, `*.p12`, `*.pfx`, `*.key`
  - `.env` ni tokens personales de GitHub
  - `local.properties`, `backups/`, `dist/`, `.build-outputs/` o APKs compiladas
- Para reportes de vulnerabilidades, consulta [SECURITY.md](SECURITY.md).

## Licencia y contribuciones
Actualmente el repositorio **no define una licencia (`LICENSE`)**. Antes de enviar contribuciones sustanciales, ten presente que no existe todavía un acuerdo de licencia explícito con terceros.

## Flujo de Pull Requests
1. Crea una rama descriptiva a partir de `main`.
2. Mantén los cambios acotados y sin refactors innecesarios.
3. Incluye pruebas unitarias o de regresión cuando corrijas errores del extractor, persistencia, `.rhub`, seguridad o actualizador.
4. No alteres Releases ni etiquetas históricas.
