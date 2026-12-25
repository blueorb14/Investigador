# Política de seguridad — Research Hub

## Canal de reporte
**Actualmente no hay un correo electrónico privado ni un canal externo de seguridad configurado en este documento.**

Para reportar una vulnerabilidad sin exponer detalles públicamente:
1. **Recomendado:** utiliza **Private Vulnerability Reporting** de GitHub (pestaña *Security* → *Report a vulnerability*) si el propietario lo ha habilitado en la configuración del repositorio.
2. Si el reporte privado no está habilitado todavía, abre un issue **sin incluir secretos, tokens, claves privadas, datos personales ni pasos de explotación detallados**, indicando únicamente que necesitas un canal privado para compartir un hallazgo de seguridad.

## Qué incluir en un reporte seguro
- Versión afectada (`FULL_VERSION` / `versionCode` / commit).
- Componente implicado (por ejemplo: extractor HTML, formato `.rhub`, `ImageAssetManager`, actualizador GitHub o workflow CI/CD).
- Descripción del impacto y pasos mínimos de reproducción con datos ficticios.

## Qué NO publicar nunca en issues públicos
- Tokens personales de GitHub (`ghp_*`, `github_pat_*`, etc.) ni claves de API.
- Archivos `debug.keystore`, `debug.keystore.base64`, `*.jks`, `*.pem`, `*.key` o `.env`.
- Información personal o URLs privadas/autenticadas.
- Capturas o archivos `.rhub` que contengan datos confidenciales.

## Versiones con soporte
- Se prioriza la versión actual de la rama correctiva **`0.2.1.x`** (`0.2.1.4`, `versionCode = 10`).

## Aspectos de seguridad conocidos en la compilación actual
- La app declara `REQUEST_INSTALL_PACKAGES` (desde `0.1.2`) para instalación asistida de Releases de GitHub y verifica la huella SHA-256 antes de invocar el instalador del sistema.
- `android:usesCleartextTraffic="true"` está habilitado en `AndroidManifest.xml` para permitir extraer URLs `http://` ingresadas por el usuario; la API de GitHub y las descargas de actualización exigen `https://`.
- El token de GitHub del usuario se cifra en el dispositivo mediante **Android Keystore (AES-256-GCM)** y está excluido de copias de seguridad (`backup_rules.xml` y `data_extraction_rules.xml`).
- Las compilaciones actuales usan certificado **Debug**; no se incluye ningún keystore Release en el repositorio.
