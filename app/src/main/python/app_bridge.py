"""app_bridge.py — the single surface the Kotlin/Android side calls via Chaquopy.

It bundles GoogleFindMyTools (on sys.path) and the tested findhub_guard logic,
redirects GFMT's secrets file to a writable location, replaces the two Chrome
login flows with token/key values captured by the Android WebView, and runs
the geofence checks on-device.
"""
from __future__ import annotations

import json
import os
import sys
import time
import traceback

_INITED = False
_GFMT_DIR = ""
_SECRETS_PATH = ""


# --------------------------------------------------------------------------- init
def init(files_dir: str) -> str:
    """Call once at app start. files_dir = app private writable dir."""
    global _INITED, _GFMT_DIR, _SECRETS_PATH
    here = os.path.dirname(os.path.abspath(__file__))
    _GFMT_DIR = os.path.join(here, "GoogleFindMyTools")
    if _GFMT_DIR not in sys.path:
        sys.path.insert(0, _GFMT_DIR)
    if here not in sys.path:
        sys.path.insert(0, here)

    os.makedirs(files_dir, exist_ok=True)
    _SECRETS_PATH = os.path.join(files_dir, "secrets.json")

    # Redirect GFMT's secrets file (it defaults to a read-only path in the APK).
    import Auth.token_cache as tc
    tc._get_secrets_file = lambda: _SECRETS_PATH  # noqa: SLF001

    _INITED = True
    return json.dumps(login_state())


def login_state() -> dict:
    import Auth.token_cache as tc
    return {
        "logged_in": tc.get_cached_value("aas_token") is not None,
        "has_shared_key": tc.get_cached_value("shared_key") is not None,
        "email": tc.get_cached_value("username") or "",
    }


# ------------------------------------------------------------------- login step 1
def complete_login(oauth_token: str) -> str:
    """Exchange the EmbeddedSetup oauth_token (captured by WebView) for the
    long-lived AAS master token and cache it."""
    try:
        import gpsoauth
        from Auth.fcm_receiver import FcmReceiver
        from Auth.token_cache import get_cached_value, set_cached_value
        android_id = FcmReceiver().get_android_id()
        username = get_cached_value("username") or ""
        resp = gpsoauth.exchange_token(username, oauth_token, android_id)
        if "Token" not in resp:
            return json.dumps({"ok": False, "error": str(resp)})
        set_cached_value("aas_token", resp["Token"])
        if resp.get("Email"):
            set_cached_value("username", resp["Email"])
        return json.dumps({"ok": True, "email": resp.get("Email", "")})
    except Exception as exc:  # noqa: BLE001
        return json.dumps({"ok": False, "error": f"{exc}", "trace": traceback.format_exc()})


# ------------------------------------------------------------------- login step 2
def security_domain_url() -> str:
    """URL the WebView must open to obtain the E2EE vault (shared) key."""
    from KeyBackup.shared_key_request import get_security_domain_request_url
    return get_security_domain_request_url()


def set_vault_keys(vault_keys: str) -> str:
    """Receive the 'vaultKeys' string from window.mm.setVaultSharedKeys() and
    derive + cache the FMDN shared key."""
    try:
        from KeyBackup.response_parser import get_fmdn_shared_key
        from Auth.token_cache import set_cached_value
        shared = get_fmdn_shared_key(vault_keys)
        set_cached_value("shared_key", shared.hex())
        return json.dumps({"ok": True})
    except Exception as exc:  # noqa: BLE001
        return json.dumps({"ok": False, "error": f"{exc}", "trace": traceback.format_exc()})


# ----------------------------------------------------------------------- trackers
def list_trackers() -> str:
    try:
        from findhub_guard import finder
        pairs = finder.list_trackers()
        return json.dumps({"ok": True, "trackers": [{"name": n, "id": i} for n, i in pairs]})
    except Exception as exc:  # noqa: BLE001
        return json.dumps({"ok": False, "error": f"{exc}", "trace": traceback.format_exc()})


# -------------------------------------------------------------------- check cycle
def run_check(config_json: str) -> str:
    """Run one geofence check for all configured trackers.

    config = {
      "db_path": "...", "locate_timeout_seconds": 60,
      "alert_cooldown_seconds": 1800,
      "trackers": [{"name","lat","lon","radius_m"}],
      "email": {...}, "push": {...}
    }
    Returns {"ok":True,"events":[{name,type,lat,lon,time,distance,radius,accuracy,maps}]}.
    """
    try:
        from findhub_guard import finder, notifier
        from findhub_guard.geofence import evaluate
        from findhub_guard.store import Store

        cfg = json.loads(config_json)
        store = Store(cfg["db_path"])
        timeout = int(cfg.get("locate_timeout_seconds", 60))
        cooldown = int(cfg.get("alert_cooldown_seconds", 1800))
        email_cfg = cfg.get("email") or {}
        push_cfg = cfg.get("push") or {}

        name_to_id = dict(finder.list_trackers())
        events = []

        for t in cfg.get("trackers", []):
            name = t["name"]
            store.upsert_fence(name, float(t["lat"]), float(t["lon"]), float(t["radius_m"]))
            cid = name_to_id.get(name)
            if not cid:
                continue
            store.set_canonic_id(name, cid)

            fixes = finder.locate(cid, name, timeout_s=timeout)
            fix = finder.newest_coord_fix(fixes)
            if fix is None:
                continue
            store.update_location(name, fix.lat, fix.lon, fix.time, fix.accuracy)

            rec = store.get(name) or {}
            res = evaluate(fix.lat, fix.lon, rec["fence_lat"], rec["fence_lon"],
                           rec["fence_radius_m"])
            was_outside = bool(rec.get("outside", 0))
            last_alert = int(rec.get("last_alert_time", 0) or 0)
            now = int(time.time())

            if res.outside:
                if (not was_outside) or (now - last_alert >= cooldown):
                    ev = {
                        "name": name, "type": "breach",
                        "lat": fix.lat, "lon": fix.lon, "time": fix.time,
                        "distance": round(res.distance_m), "radius": round(res.radius_m),
                        "accuracy": round(fix.accuracy),
                        "maps": notifier.maps_link(fix.lat, fix.lon),
                    }
                    events.append(ev)
                    store.add_event(name, "breach", fix.lat, fix.lon, res.distance_m,
                                    f"Izašao iz zone ({res.distance_m:.0f} m)")
                    store.set_outside(name, True, alert_time=now)
                    _notify(email_cfg, push_cfg, ev)
                else:
                    store.set_outside(name, True)
            else:
                if was_outside:
                    ev = {"name": name, "type": "return", "lat": fix.lat, "lon": fix.lon,
                          "time": fix.time, "maps": notifier.maps_link(fix.lat, fix.lon)}
                    events.append(ev)
                    store.add_event(name, "return", fix.lat, fix.lon, res.distance_m,
                                    "Vratio se u zonu")
                    _notify(email_cfg, push_cfg, ev)
                store.set_outside(name, False)

        return json.dumps({"ok": True, "events": events})
    except Exception as exc:  # noqa: BLE001
        return json.dumps({"ok": False, "error": f"{exc}", "trace": traceback.format_exc()})


def _notify(email_cfg, push_cfg, ev):
    from findhub_guard import notifier
    try:
        if ev["type"] == "breach":
            title = f"⚠ {ev['name']} izašao iz zone"
            body = (f"Uređaj: {ev['name']}\nVrijeme: {notifier.fmt_time(ev['time'])}\n"
                    f"Lokacija: {ev['lat']:.6f}, {ev['lon']:.6f}\n"
                    f"Udaljenost: {ev['distance']} m (radijus {ev['radius']} m)\n"
                    f"Karta: {ev['maps']}")
        else:
            title = f"✓ {ev['name']} vratio se u zonu"
            body = f"Uređaj: {ev['name']}\nVrijeme: {notifier.fmt_time(ev['time'])}"
        notifier.send_email(email_cfg, title, body)
        notifier.send_push(push_cfg, title, body, ev.get("maps", ""))
    except Exception:  # noqa: BLE001
        pass  # local notification (from Kotlin) is the primary channel
