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
- Se prioriza la versión actual **`0.3.0.0.1`** (`0.3.0.0.1.0.2026`, `versionCode = 13`).

## Aspectos de seguridad y controles vigentes en `0.3`
- **Actualizador sin tokens personales (`0.2.1.4.1`):** no solicita, almacena ni incrusta PATs/credenciales de GitHub. Cualquier token heredado de versiones anteriores se elimina silenciosamente al iniciar.
- **Protección de red (`NetworkSecurityGuard`):** bloquea loopback, redes privadas RFC 1918, CGNAT, link-local/metadatos cloud (`169.254.169.254`), IPv6 ULA, IPv4 mapeadas en IPv6, credenciales embebidas y redirecciones internas en el extractor web y la caché de imágenes.
- **HTTPS obligatorio para GitHub (`network_security_config.xml`):** Android bloquea tráfico HTTP sin cifrar hacia `github.com`, `api.github.com` y `githubusercontent.com`. `usesCleartextTraffic="true"` se mantiene únicamente para URLs `http://` de investigación introducidas por el usuario.
- **Importación y archivos seguros:** lectura incremental acotada (`≤ 5 MB`) en `TextImportManager`, protección Zip Slip y anulación de `localPath` externos en `.rhub`, confinamiento canónico de imágenes locales y restricción `http`/`https` en `ShareHelper.openExternalUrl`.
- **Instalación verificada (`REQUEST_INSTALL_PACKAGES`):** exige verificación SHA-256, `applicationId`, `versionCode` y certificado antes de invocar el instalador nativo con confirmación manual del usuario.
- **Firma Debug:** las compilaciones actuales usan certificado **Debug**; no se incluye ningún keystore Release en el repositorio.
- **Consulta el informe completo:** [docs/SECURITY_AUDIT_0.3.md](docs/SECURITY_AUDIT_0.3.md).
