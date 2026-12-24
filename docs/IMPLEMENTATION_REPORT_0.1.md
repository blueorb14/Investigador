# Reporte de implementación — Research Hub 0.1.0.0.0.2026

## Resumen ejecutivo
- **Estado:** Base funcional 0.1 implementada y verificable localmente.
- **Versión completa:** `0.1.0.0.0.2026`
- **Versión pública:** `0.1`
- **versionCode:** `1`
- **applicationId:** `com.aistudio.researchhub.bhxkrn`
- **Firma:** Compilación de depuración (`debugConfig`) en el entorno actual; la clave de distribución (`release`) debe configurarse mediante variables de entorno seguras fuera del repositorio.

## Hallazgos de la inspección del entorno
- **JDK:** OpenJDK Temurin `21.0.13.1` LTS.
- **Gradle / AGP / Kotlin / KSP:** `9.3.1` / `9.1.1` / `2.4.21` / `2.3.14`.
- **Android SDK:** `android-36`, `android-36.1`, `android-37.0` (build-tools `36.0.0` y `37.0.0`).
- **GitHub / Git:** `git` está disponible, pero el entorno no cuenta con repositorio `.git` inicializado ni CLI `gh` autenticada. Una consulta HTTP sin autenticar a `https://api.github.com/repos/blueorb14/Investigador` devolvió `HTTP 404` (repositorio privado o pendiente de acceso), por lo que no es posible publicar Releases directamente desde esta sesión.
- **Hardware físico / ADB:** No hay emulador ni dispositivo Moto G52 conectado al contenedor; la verificación en hardware real queda pendiente por parte del propietario.

## Dependencias activas
- AndroidX Core KTX `1.18.0`, Activity Compose `1.10.1`, Lifecycle `2.8.7`, Navigation Compose `2.8.9`
- Jetpack Compose BOM `2026.06.01` + Material 3 + Material Icons
- Room `2.7.0` (runtime, ktx, compiler via KSP)
- WorkManager `2.10.0`
- OkHttp `4.10.0`
- Moshi `1.15.2` (kotlin + codegen via KSP)
- Jsoup `1.18.3`
- Kotlinx Coroutines `1.10.2`
- Pruebas: JUnit `4.13.2`, Coroutines Test `1.10.2`, Robolectric `4.16.1`, AndroidX Test Core `1.6.1`, Compose UI Test

## Limitaciones conocidas y pendientes
1. **Repositorio privado y release inicial:** deben crearse/sincronizarse mediante el panel de GitHub del entorno o desde la cuenta `blueorb14`.
2. **Actualizador GitHub (Google Play Creator Program):** no incluye `REQUEST_INSTALL_PACKAGES` ni instalación automática de APK dentro de la app; abre la release en el navegador con `Intent.ACTION_VIEW`. Si se requiere descarga/instalación directa fuera del Creator Program, el propietario debe confirmarlo explícitamente.
3. **Tráfico HTTP en texto plano:** `usesCleartextTraffic="true"` está habilitado exclusivamente para permitir analizar URLs `http://` indicadas por el usuario. Las llamadas a la API de GitHub usan estrictamente `https://`.
4. **Páginas con JavaScript / autenticación:** no se ejecuta un motor de navegador completo ni se eluden bloqueos o logins; estas páginas se reportan honestamente con su causa.
5. **Pruebas en dispositivo real (Motorola Moto G52, Android 13, ARM64):** pendientes de ejecución tras instalar el APK generado.
