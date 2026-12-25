# Informe de Implementación — Research Hub `0.3.0.0.1`

- **Versión pública:** `0.3.0.0.1`
- **Versión completa:** `0.3.0.0.1.0.2026`
- **versionCode:** `13`
- **applicationId:** `com.aistudio.researchhub.bhxkrn`
- **Base de partida:** `0.3` (`0.3.0.0.0.2026`, `versionCode = 12`)
- **Respaldo previo:** `backups/research_hub_0.3_pre_03001_backup.zip` (`129` entradas, `1,330,563` bytes, SHA-256 `99040c0240fba4be3ac6dd344ffaa90320cc80a3feaa9e94997af69559a39bde`)

## A. Estado
`IMPLEMENTADO Y VERIFICADO` en pruebas JVM/Robolectric y compilación Debug local. `COMMIT/PUSH/PUBLICACIÓN EN GITHUB PENDIENTES` de autorización expresa del propietario.

## B. Cambios realizados
1. Eliminación segura de residuos confirmados (Categoría C): caché Python `.github/scripts/__pycache__/extract_release_meta.cpython-311.pyc`, `app/src/main/res/values/colors.xml`, `app/src/test/java/com/example/ExampleUnitTest.kt`, clase muerta `GitHubRepoResponse` y métodos muertos de lectura/cifrado en `SecureTokenStore.kt`.
2. Reglas `__pycache__/`, `*.pyc`, `*.pyo` añadidas a `.gitignore`.
3. Conservación explícita de `SecureTokenStore.hasToken()`/`clearToken()` para limpiar tokens heredados (`<= 0.2.1.4`) en actualizaciones.
4. Incremento de versión a `0.3.0.0.1` (`0.3.0.0.1.0.2026`, `versionCode = 13`) respetando `applicationId`, firma Debug V2 y esquema Room v2.
5. Nuevas pruebas de regresión en `Updater02141Test` (`0.3.0.0.1 > 0.3.0.0.0` y limpieza real de preferencias heredadas en `SecureTokenStore`).
6. Auditoría completa documentada en [HISTORICAL_CLEANUP_AUDIT_0.3.0.0.1.md](HISTORICAL_CLEANUP_AUDIT_0.3.0.0.1.md).

## C. Verificación
- **Pruebas:** `80/80` exitosas (`0` fallos, `0` errores, `0` omitidas).
- **APK nuevo:** `dist/ResearchHub-v0.3.0.0.1-debug.apk`
  - Tamaño: `22,494,491` bytes (`-16,644` B frente a `0.3`)
  - SHA-256: `ac4114369b5f41a227a29a3c312ffbb7a318781c6b69f6455a284ce016fd9b8a`
  - Firma V2 SHA-256: `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`
  - Entradas sospechosas en APK: ninguna (`[]`).
- **APKs históricos preservados sin cambios (SHA-256 confirmado):** `v0.1` (`vc1`), `v0.2.1.4.1` (`vc11`) y `v0.3` (`vc12`).
- **`extract_release_meta.py read-config`:** genera tag `v0.3.0.0.1.0.2026-vc13-local` y `apk_name` coherentes.
- **`LICENSE`:** ausente (sin crear).
