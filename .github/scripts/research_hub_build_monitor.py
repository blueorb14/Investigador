#!/usr/bin/env python3
"""Telegram notifications and Notion history for Research Hub GitHub Actions."""
from __future__ import annotations
import html, json, os, re, statistics, sys, time, urllib.error, urllib.parse, urllib.request
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo
from typing import Any

NOTION = "https://api.notion.com/v1"
GITHUB = "https://api.github.com"
TELEGRAM = "https://api.telegram.org"
TEST_WORKFLOW_NAME = "Research Hub — Compilación de prueba"

def is_test_run(run: dict[str, Any]) -> bool:
    return run.get("name") == TEST_WORKFLOW_NAME

def request_json(url: str, method: str = "GET", headers: dict[str, str] | None = None,
                 payload: dict[str, Any] | None = None, retries: int = 3) -> dict[str, Any]:
    body = json.dumps(payload).encode() if payload is not None else None
    h = {"Accept": "application/json", "User-Agent": "Research-Hub-Build-Monitor/1.0"}
    if body is not None: h["Content-Type"] = "application/json"
    h.update(headers or {})
    req = urllib.request.Request(url, data=body, headers=h, method=method)
    for attempt in range(retries + 1):
        try:
            with urllib.request.urlopen(req, timeout=30) as response:
                raw = response.read()
                return json.loads(raw.decode("utf-8")) if raw else {}
        except urllib.error.HTTPError as exc:
            detail = exc.read().decode("utf-8", "replace")[:1000]
            if exc.code in (429, 500, 502, 503, 504) and attempt < retries:
                delay = exc.headers.get("Retry-After")
                time.sleep(int(delay) if delay and delay.isdigit() else 2 ** attempt)
                continue
            raise RuntimeError(f"HTTP {exc.code} en {url}: {detail}") from exc
        except (urllib.error.URLError, TimeoutError) as exc:
            if attempt < retries:
                time.sleep(2 ** attempt)
                continue
            raise RuntimeError(f"Error de conexión con {url}: {exc}") from exc
    raise RuntimeError(f"No se pudo completar: {url}")

def parse_time(value: str | None) -> datetime | None:
    try: return datetime.fromisoformat(value.replace("Z", "+00:00")) if value else None
    except ValueError: return None

def duration(start: str | None, end: str | None) -> int | None:
    a, b = parse_time(start), parse_time(end)
    return max(0, round((b-a).total_seconds())) if a and b else None

def iso(value: datetime) -> str:
    return value.astimezone(timezone.utc).isoformat(timespec="seconds")

def rt(value: str | None) -> dict[str, Any]:
    return {"rich_text": [{"type": "text", "text": {"content": (value or "")[:1900]}}]}

def props(run: dict[str, Any], state: str, started: str | None, **extra: Any) -> dict[str, Any]:
    p: dict[str, Any] = {
        "Build": {"title": [{"type": "text", "text": {"content": f"{'Build de prueba' if is_test_run(run) else 'Build'} #{run.get('run_number')} · intento {run.get('run_attempt', 1)}"}}]},
        "Run ID": {"number": run.get("id")},
        "Run attempt": {"number": run.get("run_attempt", 1)},
        "Estado": {"select": {"name": state}},
        "Rama": rt(run.get("head_branch")),
        "Commit": rt(run.get("head_sha")),
        "Workflow": {"url": run.get("html_url")},
    }
    if started: p["Inicio"] = {"date": {"start": started}}
    mapping = {
        "finished": "Fin", "actual": "Duración (seg)", "estimate": "Duración estimada (seg)",
        "eta": "Finalización estimada", "confidence": "Confianza ETA", "version": "Versión",
        "version_code": "Version code", "release_url": "Release", "apk_url": "APK / Artifact",
        "tests": "Pruebas", "conclusion": "Conclusión",
    }
    for key, value in extra.items():
        if value is None: continue
        name = mapping[key]
        if key in ("finished", "eta"): p[name] = {"date": {"start": iso(value) if isinstance(value, datetime) else value}}
        elif key in ("actual", "estimate", "version_code"): p[name] = {"number": value}
        elif key == "confidence": p[name] = {"select": {"name": value}}
        elif key in ("release_url", "apk_url"): p[name] = {"url": value}
        else: p[name] = rt(value)
    return p

def gh_headers(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}", "X-GitHub-Api-Version": "2022-11-28"}

def notion_headers(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}", "Notion-Version": os.getenv("NOTION_VERSION", "2026-12-01")}

def find_page(ds: str, run_id: int, attempt: int, h: dict[str, str]) -> str | None:
    body = {"filter": {"and": [
        {"property": "Run ID", "number": {"equals": run_id}},
        {"property": "Run attempt", "number": {"equals": attempt}},
    ]}, "page_size": 2}
    result = request_json(f"{NOTION}/data_sources/{ds}/query", "POST", h, body)
    rows = result.get("results", [])
    return rows[0].get("id") if rows else None

def upsert(ds: str, run: dict[str, Any], p: dict[str, Any], h: dict[str, str]) -> str:
    page = find_page(ds, int(run["id"]), int(run.get("run_attempt", 1)), h)
    if page:
        request_json(f"{NOTION}/pages/{page}", "PATCH", h, {"properties": p})
        return page
    result = request_json(f"{NOTION}/pages", "POST", h, {
        "parent": {"type": "data_source_id", "data_source_id": ds}, "properties": p})
    return result["id"]

def previous_durations(repo: str, workflow_id: int, current_id: int, h: dict[str, str]) -> list[int]:
    url = f"{GITHUB}/repos/{repo}/actions/workflows/{workflow_id}/runs?status=success&per_page=50"
    runs = request_json(url, headers=h).get("workflow_runs", [])
    values = []
    for item in runs:
        if item.get("id") == current_id: continue
        seconds = duration(item.get("run_started_at"), item.get("updated_at"))
        if seconds and seconds > 0: values.append(seconds)
        if len(values) == 5: break
    return values

def release_info(repo: str, sha: str, h: dict[str, str]) -> tuple[str | None, str | None, str | None, int | None]:
    releases = request_json(f"{GITHUB}/repos/{repo}/releases?per_page=100", headers=h)
    candidates = [r for r in releases if r.get("target_commitish") == sha]
    if not candidates: return None, None, None, None
    r = sorted(candidates, key=lambda x: x.get("created_at", ""), reverse=True)[0]
    apk = next((a.get("browser_download_url") for a in r.get("assets", [])
                if str(a.get("name", "")).lower().endswith(".apk")), None)
    vc = re.search(r"\(vc(\d+)\s*[·|]\s*Debug\)", r.get("name", ""))
    version = re.search(r"Research Hub\s+(.+?)\s+\(vc\d+", r.get("name", ""))
    return r.get("html_url"), apk, version.group(1) if version else None, int(vc.group(1)) if vc else None

def test_artifact_url(repo: str, run_id: int, h: dict[str, str]) -> str | None:
    artifacts = request_json(f"{GITHUB}/repos/{repo}/actions/runs/{run_id}/artifacts?per_page=100", headers=h).get("artifacts", [])
    match = next((a for a in artifacts if a.get("name") == "research-hub-test-apk" and not a.get("expired")), None)
    return f"https://github.com/{repo}/actions/runs/{run_id}/artifacts/{match['id']}" if match else None

def test_summary(repo: str, run_id: int, h: dict[str, str], overall: str) -> str:
    jobs = request_json(f"{GITHUB}/repos/{repo}/actions/runs/{run_id}/jobs?per_page=100", headers=h).get("jobs", [])
    for job in jobs:
        for step in job.get("steps", []):
            if "Ejecutar pruebas unitarias y Robolectric" in step.get("name", ""):
                status = step.get("conclusion") or step.get("status") or "desconocido"
                return {"success": "Pruebas unitarias/Robolectric: correctas",
                        "failure": "Pruebas unitarias/Robolectric: fallidas",
                        "cancelled": "Pruebas unitarias/Robolectric: canceladas",
                        "skipped": "Pruebas unitarias/Robolectric: omitidas"}.get(status, f"Pruebas unitarias/Robolectric: {status}")
    return "Pipeline correcto; paso de pruebas sin detalle disponible" if overall == "success" else "Sin resultado de pruebas identificable; revisar logs"

def send_telegram(token: str, chat: str, message: str) -> None:
    request_json(f"{TELEGRAM}/bot{token}/sendMessage", "POST", payload={
        "chat_id": chat, "text": message, "parse_mode": "HTML", "disable_web_page_preview": True})

def fmt(seconds: int | None) -> str:
    if seconds is None: return "No disponible"
    minutes, secs = divmod(seconds, 60)
    hours, minutes = divmod(minutes, 60)
    return f"{hours} h {minutes} min {secs} s" if hours else (f"{minutes} min {secs} s" if minutes else f"{secs} s")

def main() -> int:
    required = ["GITHUB_TOKEN", "GITHUB_REPOSITORY", "GITHUB_EVENT_PATH", "NOTION_TOKEN",
                "NOTION_DATA_SOURCE_ID", "TELEGRAM_BOT_TOKEN", "TELEGRAM_CHAT_ID"]
    missing = [k for k in required if not os.getenv(k)]
    if missing: raise RuntimeError("Faltan variables de entorno: " + ", ".join(missing))
    with open(os.environ["GITHUB_EVENT_PATH"], encoding="utf-8") as f: event = json.load(f)
    run, action = event["workflow_run"], event.get("action")
    repo = os.environ["GITHUB_REPOSITORY"]
    gh, nh = gh_headers(os.environ["GITHUB_TOKEN"]), notion_headers(os.environ["NOTION_TOKEN"])
    ds = os.environ["NOTION_DATA_SOURCE_ID"]
    started = run.get("run_started_at") or run.get("created_at")
    run_url, number, attempt = run.get("html_url"), run.get("run_number"), run.get("run_attempt", 1)
    branch = html.escape(str(run.get("head_branch") or "desconocida"))
    commit = str(run.get("head_sha") or "")[:7]
    test_run = is_test_run(run)
    label = "de prueba" if test_run else ""
    if action == "in_progress":
        history = previous_durations(repo, int(run["workflow_id"]), int(run["id"]), gh)
        estimate = round(statistics.median(history)) if history else None
        start_dt = parse_time(started)
        eta = start_dt + timedelta(seconds=estimate) if estimate is not None and start_dt else None
        confidence = "Alta" if len(history) >= 5 else ("Baja" if history else None)
        p = props(run, "En ejecución", started, estimate=estimate, eta=eta, confidence=confidence,
                  conclusion=f"Estimación basada en {len(history)} compilaciones exitosas anteriores.")
        upsert(ds, run, p, nh)
        if eta:
            estimate_line = (f"Estimación: <b>{html.escape(fmt(estimate))}</b>\n"
                f"Finalización estimada: <b>{html.escape(eta.astimezone(ZoneInfo("America/Chihuahua")).strftime("%H:%M:%S"))}</b>\n"
                f"Confianza: {confidence}")
        else: estimate_line = "Estimación: aún no hay compilaciones exitosas anteriores suficientes."
        message = (f"🔨 <b>Research Hub — compilación {label + ' ' if label else ''}iniciada</b>\n{'Build de prueba' if test_run else 'Build'} #{number} · intento {attempt}\n"
            f"Rama: <code>{branch}</code>\nCommit: <code>{commit}</code>\n{estimate_line}\n"
            f"<a href=\"{html.escape(run_url or '', quote=True)}\">Ver ejecución en GitHub</a>")
        send_telegram(os.environ["TELEGRAM_BOT_TOKEN"], os.environ["TELEGRAM_CHAT_ID"], message)
        print(f"Inicio registrado; historial válido: {len(history)}.")
        return 0
    if action == "completed":
        finished = run.get("updated_at")
        actual = duration(started, finished)
        raw = run.get("conclusion") or "unknown"
        state = {"success": "Correcta", "failure": "Fallida", "timed_out": "Fallida",
                 "cancelled": "Cancelada", "skipped": "Omitida", "neutral": "Omitida"}.get(raw, "Fallida")
        if test_run:
            release, apk, version, vc = None, test_artifact_url(repo, int(run["id"]), gh), None, None
        elif raw == "success":
            release, apk, version, vc = release_info(repo, run.get("head_sha", ""), gh)
        else:
            release, apk, version, vc = None, None, None, None
        tests = test_summary(repo, int(run["id"]), gh, raw)
        page_id = find_page(ds, int(run["id"]), int(attempt), nh)
        p = props(run, state, started, finished=finished, actual=actual, version=version,
                  version_code=vc, release_url=release, apk_url=apk, tests=tests,
                  conclusion=f"{'Compilación de prueba · ' if test_run else ''}Conclusión de GitHub Actions: {raw}.")
        upsert(ds, run, p, nh)
        delta = None
        if page_id:
            query = urllib.parse.urlencode({"filter_properties": "Duración estimada (seg)"})
            page = request_json(f"{NOTION}/pages/{page_id}?{query}", headers=nh)
            estimate = page.get("properties", {}).get("Duración estimada (seg)", {}).get("number")
            if estimate is not None and actual is not None: delta = actual - int(estimate)
        comparison = (f"\nDiferencia vs. estimación: <b>{'+' if delta > 0 else ''}{fmt(abs(delta))}</b> "
            f"({'más' if delta > 0 else 'menos' if delta < 0 else 'exacta'})" if delta is not None else "")
        emoji = "✅" if state == "Correcta" else ("⚪" if state in ("Cancelada", "Omitida") else "❌")
        links = f"\n<a href=\"{html.escape(run_url or '', quote=True)}\">Ver ejecución</a>"
        if release: links += f" · <a href=\"{html.escape(release, quote=True)}\">Release</a>"
        if apk: links += f" · <a href=\"{html.escape(apk, quote=True)}\">{'Descargar Artifact APK' if test_run else 'Descargar APK'}</a>"
        message = (f"{emoji} <b>Research Hub — compilación {label + ' ' if label else ''}finalizada</b>\n{'Build de prueba' if test_run else 'Build'} #{number} · intento {attempt}\n"
            f"Estado: <b>{state}</b>\nDuración real: <b>{html.escape(fmt(actual))}</b>{comparison}\n"
            f"{html.escape(tests)}{links}")
        send_telegram(os.environ["TELEGRAM_BOT_TOKEN"], os.environ["TELEGRAM_CHAT_ID"], message)
        print(f"Registro final actualizado: {state}; duración={actual}s.")
        return 0
    print(f"Evento ignorado: {action}")
    return 0

if __name__ == "__main__":
    try: sys.exit(main())
    except Exception as error:
        print(f"::error::{error}", file=sys.stderr)
        raise
