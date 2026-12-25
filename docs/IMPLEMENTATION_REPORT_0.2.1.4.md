# Informe de implementación — Research Hub `0.2.1.4`

- **Versión pública:** `0.2.1.4`
- **Versión interna:** `0.2.1.4.0.2026`
- **`versionCode`:** `10`
- **Rama:** correctiva `0.2.1.x` (NO se inicia `0.2.2` ni se modifica el roadmap)
- **APK generado:** `dist/ResearchHub-v0.2.1.4-debug.apk`
- **Tamaño APK:** `22,494,206` bytes
- **SHA-256 APK:** `49618956f92cd36068c7a4cf1343b51e73c7480820472b95fd0dccddf71d1d5f`
- **Certificado V2 SHA-256:** `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`
- **Respaldo base intacto:** `backups/research_hub_0.2.1.1_baseline_backup.zip` (SHA-256 `8b3a98b77086ea290565d84c5af5a7417362ea5abba3e2ca8327eebae68d731e`)

## Objetivo
Refinar el reconocimiento de lenguajes y conservación de bloques de código (incluyendo ejemplos con múltiples implementaciones y tablas de sintaxis MediaWiki), y consolidar la regresión completa de la rama correctiva `0.2.1.x` (imágenes `0.2.1.2` + tablas `0.2.1.3` + código `0.2.1.4`).

## Por qué algunos bloques mostraban `CÓDIGO` y otros `C++`
1. Las tablas de sintaxis MediaWiki (`table.t-sdsc-begin` / `t-dcl-begin`) en `cppreference` no llevan clase `.cpp` ni `.source-cpp`, y sus declaraciones (`attr(optional) while ( condition ) statement`) no incluyen `#include` ni `std::`. Sin contexto de página, `CodeLanguageDetector` devolvía correctamente `""` (`CÓDIGO`).
2. Los ejemplos de `Explanation` y `Example` sí llevan `class="mw-geshi cpp source-cpp"`, por lo que se clasificaban como `C++`.
3. En `div.t-example`, `selectFirst(...)` podía omitir un segundo bloque de código cuando un ejemplo incluía varias implementaciones.
4. La heurística anterior clasificaba cualquier `#include` como `cpp`, confundiendo cabeceras puramente de C (`#include <stdio.h>`).

## Archivos creados / modificados
- `app/build.gradle.kts` (`versionCode = 10`, `0.2.1.4` / `0.2.1.4.0.2026`).
- `app/src/main/java/com/example/engine/CodeLanguageDetector.kt`:
  - Nuevos alias: `c89/c99/c11/c17/c23`, `cpp11..23`, `c++11..23`, `pwsh`, `groovy`, `gradle`, `dart`, `swift`, `perl`, `r`, `objc`, `objective-c`, `cmake`, `makefile`, `dockerfile`.
  - Distinción explícita entre **C** (`#include <stdio.h>`, etc.) y **C++** (`std::`, `<iostream>`, `constexpr`, `namespace`, `template<`, `nullptr`).
  - Heurística estricta de PowerShell (`Get-ChildItem`, `Set-Location`, `Write-Host`, `$env:`, etc.).
  - `inferPageLanguageHint(pageUrl, pageTitle)` y parámetro opcional `pageLanguageHint` (registrado en auditoría como `page:context`) solo para rutas inequívocas (`cppreference.com/w/cpp/` → `cpp`, `cppreference.com/w/c/` → `c`).
- `app/src/main/java/com/example/engine/StructuredContentParser.kt`:
  - Uso de `pageLanguageHint` en `appendMediaWikiSyntaxTable` y bloques dentro de `div.t-example`.
  - `div.t-example` ahora conserva **todos** los bloques de código distintos en orden (no solo `selectFirst`).
- `app/src/test/java/com/example/CodeAndRegression0214Test.kt` (3 pruebas nuevas con 19 casos de lenguajes, fixture realista `cppreference` multi-bloque y matriz de regresión sobre los 4 snapshots reales).

## Matriz consolidada de verificación automatizada (`0.2.1.4`)
- `./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain` → **`BUILD SUCCESSFUL`**.
- **56/56 pruebas JVM aprobadas** (0 fallos, 0 errores).
- **Snapshots reales en disco:**
  - `regressions/mdn_img.html`: **12/12** bloques de código (`html`/`css`, `0` `bash`) y **2/2** tablas (incluyendo `Technical summary` dentro de `<figure>`).
  - `regressions/owasp_pqc.html`: **5/5** tablas estructuradas (`6×3, 4×4, 7×4, 5×2, 5×2`, todas con cabecera `<thead>`).
  - `regressions/nist_pqc.html`: **3/3** PNG FIPS reales con dimensiones `width=200`, `height=258/259` y marcadores inline `rhub-img:`.
  - `regressions/rwth_intro.html`: encabezados, párrafos y referencias internas preservados.
- **Pendiente de captura real:** `https://en.cppreference.com/w/cpp/language/while` sigue respondiendo `HTTP 403` desde este contenedor; probado únicamente con fixtures MediaWiki realistas.
- **Pendiente de validación física:** no hay dispositivo Android físico, emulador ni ADB en este entorno; la instalación sobre `0.2.1.1`, decodificación real de bitmaps en Compose, scroll horizontal/paginación táctil y exportación/importación `.rhub` con SAF deben comprobarse en un dispositivo de prueba.
