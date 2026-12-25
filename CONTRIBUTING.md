# Guía de contribución — Research Hub

Gracias por revisar **Research Hub** (`blueorb14/Investigador`). Antes de proponer cambios, ten en cuenta las reglas actuales del proyecto.

## Alcance actual
- Versión actual en este repositorio: **`0.3.0.0.1`** (`0.3.0.0.1.0.2026`, `versionCode = 13`), en estado **BETA** (`0.2.2` no iniciada).
- **No** reorganices el roadmap ni adelantes funcionalidades de `0.2.2` sin autorización explícita del propietario.
- Conserva intactos `applicationId` (`com.aistudio.researchhub.bhxkrn`), la compatibilidad del formato `.rhub` v1.0, las migraciones no destructivas de Room (`MIGRATION_1_2`) y la configuración de firma existente en `app/build.gradle.kts`.

## Requisitos del entorno
- JDK 21 (Temurin recomendado)
- Gradle Wrapper incluido (`9.3.1`)
- Android SDK (`compileSdk 37`, `targetSdk 37`, `minSdk 24`)

## Verificación antes de enviar cambios
Ejecuta siempre las pruebas locales antes de abrir un Pull Request:

```bash
./gradlew :app:testDebugUnitTest --console=plain
./gradlew :app:assembleDebug --console=plain
```

> **Nota para clonaciones limpias (`debug.keystore`):** `signingConfigs.debugConfig` en `app/build.gradle.kts` espera `${rootDir}/debug.keystore` (alias `androiddebugkey`, contraseña `android`). Ese archivo está excluido de Git mediante `.gitignore`. Si clonas el repositorio fuera del entorno de origen y solo necesitas compilar localmente para pruebas, puedes generar uno temporal propio con `keytool -genkeypair -v -keystore debug.keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"`. **Importante:** un APK firmado con un certificado distinto no se instalará como actualización encima de una build oficial sin desinstalar antes.

Indica en tu descripción:
1. Qué pruebas ejecutaste realmente y su resultado.
2. Si probaste en dispositivo físico o únicamente en JVM/Robolectric.
3. Cualquier limitación pendiente (no inventes resultados de pruebas).

## Convenciones de seguridad y archivos excluidos
- **Nunca** incluyas en commits, issues ni Pull Requests:
  - `debug.keystore`, `debug.keystore.base64`, `*.jks`, `*.keystore`, `*.pem`, `*.p12`, `*.pfx`, `*.key`
  - `.env` ni tokens personales de GitHub
  - `local.properties`, `backups/`, `dist/`, `.build-outputs/` o APKs compiladas
- Para reportes de seguridad, consulta [SECURITY.md](SECURITY.md).

## Licencia y contribuciones
Actualmente el repositorio **no define una licencia (`LICENSE`)**. Antes de enviar contribuciones sustanciales, ten presente que no existe todavía un acuerdo de licencia explícito con terceros.

## Flujo de Pull Requests
1. Crea una rama descriptiva a partir de la rama principal.
2. Mantén los cambios acotados y sin refactors innecesarios.
3. Incluye pruebas unitarias o de regresión cuando corrijas errores del extractor, persistencia, `.rhub` o actualizador.
4. No alteres Releases ni etiquetas históricas.
