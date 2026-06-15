"""On-device notifier. Email (SMTP) + ntfy push are optional; breaches are
also returned to Kotlin so the app can show a native Android notification."""
from __future__ import annotations

import datetime
import smtplib
import ssl
from email.message import EmailMessage

import requests


def maps_link(lat, lon):
    return f"https://www.google.com/maps/search/?api=1&query={lat},{lon}"


def fmt_time(ts):
    return datetime.datetime.fromtimestamp(ts).strftime("%Y-%m-%d %H:%M:%S")


def send_email(cfg: dict, subject: str, body: str) -> None:
    if not cfg or not cfg.get("enabled"):
        return
    msg = EmailMessage()
    msg["Subject"] = subject
    msg["From"] = cfg.get("from_addr") or cfg.get("username")
    msg["To"] = ", ".join(cfg.get("to_addrs", []))
    msg.set_content(body)
    ctx = ssl.create_default_context()
    with smtplib.SMTP(cfg["smtp_host"], int(cfg.get("smtp_port", 587)), timeout=30) as s:
        if cfg.get("use_starttls", True):
            s.starttls(context=ctx)
        if cfg.get("username"):
            s.login(cfg["username"], cfg.get("password", ""))
        s.send_message(msg)


def send_push(cfg: dict, title: str, body: str, click: str = "") -> None:
    if not cfg or not cfg.get("enabled"):
        return
    url = f"{cfg.get('ntfy_server', 'https://ntfy.sh').rstrip('/')}/{cfg['ntfy_topic']}"
    headers = {"Title": title.encode("utf-8"), "Priority": "urgent", "Tags": "warning"}
    if click:
        headers["Click"] = click
    if cfg.get("ntfy_token"):
        headers["Authorization"] = f"Bearer {cfg['ntfy_token']}"
    requests.post(url, data=body.encode("utf-8"), headers=headers, timeout=20)
