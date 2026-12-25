# Guía de contribución — Research Hub

Gracias por revisar **Research Hub** (`blueorb14/Investigador`). Antes de proponer cambios, ten en cuenta las reglas actuales del proyecto.

## Alcance actual
- La rama activa es la línea correctiva **`0.2.1.x`** (versión actual: `0.2.1.4`, `versionCode = 10`).
- **No** propongas cambios correspondientes a `0.2.2` ni reorganices el roadmap sin autorización explícita del propietario.
- Conserva intactos `applicationId` (`com.aistudio.researchhub.bhxkrn`), la compatibilidad del formato `.rhub` y las migraciones no destructivas de Room (`MIGRATION_1_2`).

## Requisitos del entorno
- JDK 21 (Temurin recomendado)
- Gradle Wrapper incluido (`9.3.1`)
- Android SDK (`compileSdk 37`, `minSdk 24`)

## Verificación antes de enviar cambios
Ejecuta siempre las pruebas locales antes de abrir un Pull Request:

```bash
./gradlew :app:testDebugUnitTest --console=plain
./gradlew :app:assembleDebug --console=plain
```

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
