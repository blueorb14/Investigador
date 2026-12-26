#!/usr/bin/env python3
"""Send a scheduled Telegram notification pair for Research Hub workflow tests."""
from __future__ import annotations

import html
import json
import os
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo

LOCAL_ZONE = ZoneInfo("America/Chihuahua")
TELEGRAM_API = "https://api.telegram.org"


def required_env(name: str) -> str:
    value = os.getenv(name, "").strip()
    if not value:
        raise RuntimeError(f"Falta la variable de entorno requerida: {name}")
    return value


def send_telegram(token: str, chat_id: str, message: str) -> None:
    url = f"{TELEGRAM_API}/bot{token}/sendMessage"
    payload = json.dumps({
        "chat_id": chat_id,
        "text": message,
        "parse_mode": "HTML",
        "disable_web_page_preview": True,
    }).encode("utf-8")
    request = urllib.request.Request(
        url,
        data=payload,
        headers={"Content-Type": "application/json", "Accept": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(request, timeout=25) as response:
            result = json.loads(response.read().decode("utf-8"))
    except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as exc:
        raise RuntimeError(f"No se pudo enviar la notificación a Telegram: {exc}") from exc
    if not result.get("ok"):
        raise RuntimeError("Telegram rechazó el envío de la notificación.")


def local_time(value: datetime) -> str:
    return value.astimezone(LOCAL_ZONE).strftime("%d/%m/%Y · %H:%M:%S %Z")


def format_seconds(seconds: float) -> str:
    total = max(0, round(seconds))
    minutes, secs = divmod(total, 60)
    hours, minutes = divmod(minutes, 60)
    if hours:
        return f"{hours} h {minutes} min {secs} s"
    if minutes:
        return f"{minutes} min {secs} s"
    return f"{secs} s"


def main() -> int:
    token = required_env("TELEGRAM_BOT_TOKEN")
    chat_id = required_env("TELEGRAM_CHAT_ID")
    repository = required_env("GITHUB_REPOSITORY")
    run_id = required_env("GITHUB_RUN_ID")
    run_number = required_env("GITHUB_RUN_NUMBER")
    attempt = os.getenv("GITHUB_RUN_ATTEMPT", "1")
    delay_minutes = int(os.getenv("INPUT_DELAY_MINUTES", "3"))
    if not 1 <= delay_minutes <= 60:
        raise RuntimeError("delay_minutes debe estar entre 1 y 60.")

    run_url = f"https://github.com/{repository}/actions/runs/{run_id}"
    actions_url = f"https://github.com/{repository}/actions"
    run_link = html.escape(run_url, quote=True)
    actions_link = html.escape(actions_url, quote=True)

    started_at = datetime.now(timezone.utc)
    target_at = started_at + timedelta(minutes=delay_minutes)
    deadline = time.monotonic() + delay_minutes * 60
    target_text = html.escape(local_time(target_at))
    start_message = (
        "⏰ <b>Research Hub — alarma establecida</b>\n"
        f"Se estableció una alarma para: <b>{target_text}</b>\n"
        f"Falta: <b>{delay_minutes} min</b>\n"
        f"Build de prueba: #{html.escape(run_number)} · intento {html.escape(attempt)}\n"
        f"<a href=\"{run_link}\">Revisar esta alarma</a> · "
        f"<a href=\"{actions_link}\">Ver Actions</a>"
    )
    send_telegram(token, chat_id, start_message)
    print(f"Alarma establecida para {target_at.isoformat()} ({LOCAL_ZONE.key}).", flush=True)

    while True:
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            break
        time.sleep(min(remaining, 1.0))

    fired_at = datetime.now(timezone.utc)
    difference = (fired_at - target_at).total_seconds()
    if difference >= 0:
        timing = f"Retraso: {format_seconds(difference)}"
    else:
        timing = f"Anticipación: {format_seconds(abs(difference))}"

    finish_message = (
        "🔔 <b>Research Hub — alarma finalizada</b>\n"
        f"Hora programada: <b>{html.escape(local_time(target_at))}</b>\n"
        f"Notificación enviada: <b>{html.escape(local_time(fired_at))}</b>\n"
        f"{html.escape(timing)}\n"
        f"Build de prueba: #{html.escape(run_number)} · intento {html.escape(attempt)}\n"
        f"<a href=\"{run_link}\">Revisar ejecución y logs</a> · "
        f"<a href=\"{actions_link}\">Ver Actions</a>"
    )
    send_telegram(token, chat_id, finish_message)
    print(f"Alarma enviada; diferencia respecto a la hora programada: {difference:.2f}s.")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as error:
        print(f"::error::{error}", file=sys.stderr)
        raise
