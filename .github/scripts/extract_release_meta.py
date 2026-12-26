#!/usr/bin/env python3
"""
Extrae metadatos reales desde app/build.gradle.kts, genera un tag único
compatible con VersionComparator y construye build-metadata.json y las notas
de GitHub Release sin valores escritos de forma fija.
"""
from __future__ import annotations

import argparse
import datetime as dt
import glob
import hashlib
import hmac
import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def parse_gradle_config(gradle_path: Path) -> dict[str, str]:
    text = gradle_path.read_text(encoding="utf-8")

    def must_match(pattern: str, label: str) -> str:
        m = re.search(pattern, text)
        if not m:
            raise ValueError(f"No se pudo encontrar {label} en {gradle_path}")
        return m.group(1)

    return {
        "application_id": must_match(r'applicationId\s*=\s*"([^"]+)"', "applicationId"),
        "version_code": must_match(r"versionCode\s*=\s*(\d+)", "versionCode"),
        "version_name": must_match(r'versionName\s*=\s*"([^"]+)"', "versionName"),
        "full_version": must_match(
            r'buildConfigField\(\s*"String"\s*,\s*"FULL_VERSION"\s*,\s*"\\"([^"\\]+)\\""\s*\)',
            "FULL_VERSION",
        ),
        "public_version": must_match(
            r'buildConfigField\(\s*"String"\s*,\s*"PUBLIC_VERSION"\s*,\s*"\\"([^"\\]+)\\""\s*\)',
            "PUBLIC_VERSION",
        ),
        "github_owner": must_match(
            r'buildConfigField\(\s*"String"\s*,\s*"GITHUB_OWNER"\s*,\s*"\\"([^"\\]+)\\""\s*\)',
            "GITHUB_OWNER",
        ),
        "github_repo": must_match(
            r'buildConfigField\(\s*"String"\s*,\s*"GITHUB_REPO"\s*,\s*"\\"([^"\\]+)\\""\s*\)',
            "GITHUB_REPO",
        ),
        "min_sdk": must_match(r"minSdk\s*=\s*(\d+)", "minSdk"),
        "target_sdk": must_match(r"targetSdk\s*=\s*(\d+)", "targetSdk"),
    }


def get_git_info() -> dict[str, str]:
    def run_git(args: list[str]) -> str:
        try:
            out = subprocess.check_output(["git", *args], stderr=subprocess.DEVNULL, text=True)
            return out.strip()
        except Exception:
            return ""

    sha = run_git(["rev-parse", "--short=7", "HEAD"]) or os.environ.get("GITHUB_SHA", "")[:7] or "local"
    subject = run_git(["log", "-1", "--pretty=%s"]) or "Compilación local sin historial git"
    branch = run_git(["rev-parse", "--abbrev-ref", "HEAD"]) or os.environ.get("GITHUB_REF_NAME", "local")
    return {"short_sha": sha, "commit_subject": subject, "branch": branch}


def collect_test_summary(results_dir: Path) -> dict[str, int]:
    totals = {"tests": 0, "failures": 0, "errors": 0, "skipped": 0}
    for xml_file in sorted(glob.glob(str(results_dir / "*.xml"))):
        try:
            root = ET.parse(xml_file).getroot()
            for key in totals:
                totals[key] += int(root.attrib.get(key, 0))
        except Exception:
            continue
    return totals


def compute_sha256(file_path: Path) -> str:
    h = hashlib.sha256()
    with file_path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def write_github_output(values: dict[str, str]) -> None:
    gh_out = os.environ.get("GITHUB_OUTPUT")
    if not gh_out:
        return
    with open(gh_out, "a", encoding="utf-8") as f:
        for k, v in values.items():
            f.write(f"{k}={v}\n")


def cmd_read_config(args: argparse.Namespace) -> None:
    cfg = parse_gradle_config(Path(args.gradle))
    git_info = get_git_info()
    ref_type = os.environ.get("GITHUB_REF_TYPE", "")
    ref_name = os.environ.get("GITHUB_REF_NAME", "")
    if ref_type == "tag" and ref_name:
        tag = ref_name
        apk_name = f"ResearchHub-{tag}-debug.apk"
    else:
        # Tag único en pushes a main compatible con VersionComparator:
        # substringBefore('-') deja exactamente la versión completa de 6 segmentos.
        tag = f"v{cfg['full_version']}-vc{cfg['version_code']}-{git_info['short_sha']}"
        apk_name = f"ResearchHub-{tag}-debug.apk"
    outputs = {
        **cfg,
        "short_sha": git_info["short_sha"],
        "branch": git_info["branch"],
        "release_tag": tag,
        "apk_name": apk_name,
    }
    write_github_output(outputs)
    print(json.dumps(outputs, indent=2, ensure_ascii=False))


def extract_release_version_code(release: dict[str, object]) -> int | None:
    body = str(release.get("body") or "")
    m_body = re.search(r"\*\*versionCode:\*\*\s*`(\d+)`", body)
    if m_body:
        return int(m_body.group(1))
    tag = str(release.get("tag_name") or "")
    m_tag = re.search(r"(?:^|-)vc(\d+)(?:-|$)", tag)
    if m_tag:
        return int(m_tag.group(1))
    return None


def cmd_check_version_code(args: argparse.Namespace) -> None:
    raw = json.loads(Path(args.releases_json).read_text(encoding="utf-8"))
    if not isinstance(raw, list):
        raise ValueError("El archivo de releases debe contener una lista JSON.")
    # `gh api --paginate --slurp` produce una lista de páginas; aplanar si aplica
    releases: list[dict[str, object]] = []
    for item in raw:
        if isinstance(item, list):
            releases.extend(r for r in item if isinstance(r, dict))
        elif isinstance(item, dict):
            releases.append(item)

    max_vc: int | None = None
    max_tag: str | None = None
    for rel in releases:
        if rel.get("draft") is True:
            continue
        vc = extract_release_version_code(rel)
        if vc is None:
            continue
        if max_vc is None or vc > max_vc:
            max_vc = vc
            max_tag = str(rel.get("tag_name") or "")

    target_vc = int(args.target_vc)
    result = {
        "targetVersionCode": target_vc,
        "maxPublishedVersionCode": max_vc,
        "maxPublishedTag": max_tag,
        "ok": max_vc is None or target_vc > max_vc,
    }
    print(json.dumps(result, indent=2, ensure_ascii=False))
    if not result["ok"]:
        raise SystemExit(
            f"versionCode inválido para publicación: objetivo={target_vc} no supera "
            f"el máximo ya publicado ({max_vc}, tag '{max_tag}'). Incrementa versionCode antes de publicar."
        )


_SHA256_COMPACT_RE = re.compile(r"^[0-9a-fA-F]{64}$")
_SHA256_COLON_RE = re.compile(r"^(?:[0-9a-fA-F]{2}:){31}[0-9a-fA-F]{2}$")


def normalize_sha256(raw: str | None) -> str | None:
    if raw is None or not isinstance(raw, str):
        return None
    if any(ch.isspace() for ch in raw):
        return None
    if _SHA256_COMPACT_RE.fullmatch(raw):
        return raw.lower()
    if _SHA256_COLON_RE.fullmatch(raw):
        return raw.replace(":", "").lower()
    return None


def cmd_verify_cert_sha256(args: argparse.Namespace) -> None:
    expected = normalize_sha256(args.expected)
    if expected is None:
        raise SystemExit(
            "ANDROID_EXPECTED_CERT_SHA256 ausente, vacío o con formato inválido "
            "(se esperan exactamente 64 caracteres hexadecimales o 32 pares separados por ':', sin espacios)."
        )
    actual = normalize_sha256(args.actual)
    if actual is None:
        raise SystemExit(
            "No se pudo obtener una huella SHA-256 válida del certificado "
            "(se esperan exactamente 64 caracteres hexadecimales o 32 pares separados por ':', sin espacios)."
        )
    if not hmac.compare_digest(expected, actual):
        raise SystemExit(
            f"Incompatibilidad de certificado SHA-256: esperada={expected}, obtenida={actual}. "
            "Se aborta la publicación para proteger la continuidad de firma."
        )
    print(json.dumps({"ok": True, "label": args.label, "certSha256": actual}, indent=2, ensure_ascii=False))


def cmd_generate_release(args: argparse.Namespace) -> None:
    cfg = parse_gradle_config(Path(args.gradle))
    git_info = get_git_info()
    apk_path = Path(args.apk)
    if not apk_path.is_file():
        raise FileNotFoundError(f"No se encontró el APK en {apk_path}")

    size_bytes = apk_path.stat().st_size
    size_mb = size_bytes / (1024.0 * 1024.0)
    apk_sha256 = compute_sha256(apk_path)
    build_timestamp = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    tests = collect_test_summary(Path(args.test_results))
    tag = args.tag or f"v{cfg['full_version']}-vc{cfg['version_code']}-{git_info['short_sha']}"
    cert_sha256 = (args.cert_sha256 or "").strip().lower()
    cert_dn = (args.cert_dn or "Desconocido").strip()
    run_id = os.environ.get("GITHUB_RUN_ID", "")
    run_url = (
        f"https://github.com/{cfg['github_owner']}/{cfg['github_repo']}/actions/runs/{run_id}"
        if run_id
        else "Local"
    )

    channel = (args.channel or "beta").strip().lower()
    if channel not in ("beta", "stable"):
        raise ValueError(f"Canal inválido: {channel}. Usa 'beta' o 'stable'.")
    is_prerelease = channel == "beta"
    metadata = {
        "appName": "Research Hub",
        "applicationId": cfg["application_id"],
        "publicVersion": cfg["public_version"],
        "fullVersion": cfg["full_version"],
        "versionCode": int(cfg["version_code"]),
        "versionName": cfg["version_name"],
        "minSdk": int(cfg["min_sdk"]),
        "targetSdk": int(cfg["target_sdk"]),
        "repository": f"{cfg['github_owner']}/{cfg['github_repo']}",
        "releaseTag": tag,
        "channel": channel,
        "prerelease": is_prerelease,
        "buildType": "debug",
        "buildDateUtc": build_timestamp,
        "commitSha": git_info["short_sha"],
        "commitMessage": git_info["commit_subject"],
        "branch": git_info["branch"],
        "apkFileName": apk_path.name,
        "apkSizeBytes": size_bytes,
        "apkSha256": apk_sha256,
        "signingCertificateDn": cert_dn,
        "signingCertificateSha256": cert_sha256,
        "testSummary": tests,
        "workflowRunUrl": run_url,
    }

    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    meta_file = out_dir / "build-metadata.json"
    notes_file = out_dir / "release-notes.md"
    checksum_file = out_dir / f"{apk_path.name}.sha256"

    meta_file.write_text(json.dumps(metadata, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    checksum_file.write_text(f"{apk_sha256}  {apk_path.name}\n", encoding="utf-8")

    passed = tests["tests"] - tests["failures"] - tests["errors"] - tests["skipped"]
    channel_label = "Beta (prerelease)" if is_prerelease else "Estable"
    notes = f"""## Research Hub `{cfg['full_version']}` (`{tag}`)

- **Versión pública:** `{cfg['public_version']}`
- **Versión completa:** `{cfg['full_version']}`
- **versionCode:** `{cfg['version_code']}`
- **Canal:** `{channel_label}`
- **Paquete (applicationId):** `{cfg['application_id']}`
- **SDK mínimo / objetivo:** API {cfg['min_sdk']} / API {cfg['target_sdk']}
- **Tipo de compilación:** Debug (firmada con clave persistente configurada en Secrets)
- **Fecha de compilación (UTC):** `{build_timestamp}`
- **Commit / Rama:** `{git_info['short_sha']}` (`{git_info['branch']}`) — {git_info['commit_subject']}
- **Archivo APK:** `{apk_path.name}` ({size_bytes} bytes · {size_mb:.2f} MiB)
- **SHA-256:** `{apk_sha256}`
- **Certificado SHA-256:** `{cert_sha256}`
- **Firmante:** `{cert_dn}`
- **Pruebas automatizadas:** {passed}/{tests['tests']} superadas ({tests['failures']} fallos, {tests['errors']} errores, {tests['skipped']} omitidas)
- **Registro de compilación:** {run_url}

### Integridad y actualización
1. Descarga `{apk_path.name}` y `{apk_path.name}.sha256` desde la página oficial de Releases.
2. Comprueba que la huella SHA-256 coincida antes de instalar.
3. Para actualizar una instalación existente sin perder datos locales, el `applicationId` y el `Certificado SHA-256` deben coincidir y el `versionCode` debe ser superior.

*Nota de cumplimiento:* desde `0.1.2`, el actualizador interno declara `REQUEST_INSTALL_PACKAGES` para descargar, verificar SHA-256 y lanzar el instalador nativo de Android (siempre con confirmación manual del usuario). Por ello esta compilación está orientada a distribución directa en GitHub Releases y no es elegible para Google Play Creator Program.
"""
    notes_file.write_text(notes, encoding="utf-8")

    write_github_output({
        "apk_sha256": apk_sha256,
        "apk_size_bytes": str(size_bytes),
        "build_date_utc": build_timestamp,
        "metadata_file": str(meta_file),
        "notes_file": str(notes_file),
        "checksum_file": str(checksum_file),
    })
    print(f"Metadatos generados en {meta_file}, {checksum_file} y {notes_file}")


def main() -> int:
    parser = argparse.ArgumentParser(description="Utilidad de metadatos de compilación para Research Hub CI.")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_read = sub.add_parser("read-config")
    p_read.add_argument("--gradle", default="app/build.gradle.kts")
    p_read.set_defaults(func=cmd_read_config)

    p_check_vc = sub.add_parser("check-version-code")
    p_check_vc.add_argument("--releases-json", required=True)
    p_check_vc.add_argument("--target-vc", required=True, type=int)
    p_check_vc.set_defaults(func=cmd_check_version_code)

    p_verify_cert = sub.add_parser("verify-cert-sha256")
    p_verify_cert.add_argument("--expected", default="")
    p_verify_cert.add_argument("--actual", default="")
    p_verify_cert.add_argument("--label", default="certificado")
    p_verify_cert.set_defaults(func=cmd_verify_cert_sha256)

    p_gen = sub.add_parser("generate-release")
    p_gen.add_argument("--gradle", default="app/build.gradle.kts")
    p_gen.add_argument("--apk", required=True)
    p_gen.add_argument("--tag", default="")
    p_gen.add_argument("--channel", default="beta", choices=["beta", "stable"])
    p_gen.add_argument("--cert-sha256", default="")
    p_gen.add_argument("--cert-dn", default="")
    p_gen.add_argument("--test-results", default="app/build/test-results/testDebugUnitTest")
    p_gen.add_argument("--out-dir", default="release-out")
    p_gen.set_defaults(func=cmd_generate_release)

    args = parser.parse_args()
    args.func(args)
    return 0


if __name__ == "__main__":
    sys.exit(main())
