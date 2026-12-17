"""app_bridge.py — surface called from Kotlin via Chaquopy.

Bundles GoogleFindMyTools + findhub_guard, redirects the secrets file to a
writable location, replaces the two Chrome login flows with WebView-captured
tokens/keys, and runs per-zone geofencing + ringing + logging on-device.
"""
from __future__ import annotations

import json
import os
import sys
import threading
import time
import traceback

# Serializes ALL GoogleFindMyTools/network access. The foreground service,
# the WorkManager backup, and manual "check now" can otherwise call into the
# same GFMT singletons + token cache concurrently and corrupt their state
# (seen as: 'FcmReceiver has no attribute credentials', KeyError 'Auth',
# 'fromhex argument must be str, not None', random misbehaviour).
_GFMT_LOCK = threading.RLock()

_GFMT_DIR = ""
_SECRETS_PATH = ""


# --------------------------------------------------------------------------- init
def init(files_dir: str) -> str:
    global _GFMT_DIR, _SECRETS_PATH
    here = os.path.dirname(os.path.abspath(__file__))
    _GFMT_DIR = os.path.join(here, "GoogleFindMyTools")
    for p in (_GFMT_DIR, here):
        if p not in sys.path:
            sys.path.insert(0, p)
    os.makedirs(files_dir, exist_ok=True)
    _SECRETS_PATH = os.path.join(files_dir, "secrets.json")
    import Auth.token_cache as tc
    tc._get_secrets_file = lambda: _SECRETS_PATH  # noqa: SLF001
    return json.dumps(login_state())


def login_state() -> dict:
    import Auth.token_cache as tc
    return {
        "logged_in": tc.get_cached_value("aas_token") is not None,
        "has_shared_key": tc.get_cached_value("shared_key") is not None,
        "email": tc.get_cached_value("username") or "",
    }


def account_info() -> str:
    """JSON account summary for the account screen."""
    try:
        st = login_state()
        return json.dumps({"ok": True, "logged_in": bool(st.get("logged_in")),
                           "has_key": bool(st.get("has_shared_key")),
                           "email": st.get("email", "")})
    except Exception as exc:  # noqa: BLE001
        return json.dumps({"ok": False, "error": f"{exc}"})


# ------------------------------------------------------------------- login step 1
def complete_login(oauth_token: str) -> str:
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
    from KeyBackup.shared_key_request import get_security_domain_request_url
    return get_security_domain_request_url()


def set_vault_keys(vault_keys: str) -> str:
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
        with _GFMT_LOCK:
            from findhub_guard import finder
            pairs = finder.list_trackers()
        return json.dumps({"ok": True, "trackers": [{"name": n, "id": i} for n, i in pairs]})
    except Exception as exc:  # noqa: BLE001
        return json.dumps({"ok": False, "error": f"{exc}", "trace": traceback.format_exc()})


def _resolve_id(name: str):
    from findhub_guard import finder
    return dict(finder.list_trackers()).get(name)


# ------------------------------------------------------------- on-demand locate
def locate_now(name: str, db_path: str = "") -> str:
    try:
      with _GFMT_LOCK:
        from findhub_guard import finder
        cid = _resolve_id(name)
        if not cid:
            return json.dumps({"ok": False, "error": "tracker not found"})
        fixes = finder.locate(cid, name, timeout_s=60)
        fix = finder.newest_coord_fix(fixes)
        if fix is None:
            return json.dumps({"ok": True, "found": False})
        if db_path:
            from findhub_guard.store import Store
            st = Store(db_path)
            st.set_canonic_id(name, cid)
            st.update_location(name, fix.lat, fix.lon, fix.time, fix.accuracy)
            st.add_event(name, "ping", "", "", fix.lat, fix.lon, 0, "Ručna provjera")
        return json.dumps({"ok": True, "found": True, "lat": fix.lat, "lon": fix.lon,
                           "time": fix.time, "accuracy": round(fix.accuracy)})
    except Exception as exc:  # noqa: BLE001
        return json.dumps({"ok": False, "error": f"{exc}", "trace": traceback.format_exc()})


# ------------------------------------------------------------------ play sound
def _sound(name: str, start: bool) -> str:
    try:
      with _GFMT_LOCK:
        cid = _resolve_id(name)
        if not cid:
            return json.dumps({"ok": False, "error": "tracker not found"})
        from Auth.fcm_receiver import FcmReceiver
        from NovaApi.nova_request import nova_request
        from NovaApi.scopes import NOVA_ACTION_API_SCOPE
        if start:
            from NovaApi.ExecuteAction.PlaySound.start_sound_request import start_sound_request as req
        else:
            from NovaApi.ExecuteAction.PlaySound.stop_sound_request import stop_sound_request as req
        fcm = FcmReceiver().register_for_location_updates(lambda x: None)
        nova_request(NOVA_ACTION_API_SCOPE, req(cid, fcm))
        return json.dumps({"ok": True})
    except Exception as exc:  # noqa: BLE001
        return json.dumps({"ok": False, "error": f"{exc}", "trace": traceback.format_exc()})


def play_sound(name: str) -> str:
    return _sound(name, True)


def stop_sound(name: str) -> str:
    return _sound(name, False)


# -------------------------------------------------------------------- check cycle
def run_check(config_json: str) -> str:
    """State-based geofencing (fixes the 'already outside at setup' case) + leash.

    config = { db_path, locate_timeout_seconds, alert_cooldown_seconds,
               phone_lat, phone_lon, only (optional tracker name),
               trackers:[{name, zones:[{lat,lon,radius_m,label,kind,alert_enter,
               alert_exit}], leash:{enabled,max_distance_m}}], email, push }
    Returns { ok, events, locations:{name:{lat,lon,time,accuracy}} }.
    """
    try:
        from findhub_guard import finder, notifier
        from findhub_guard.geofence import haversine_m, point_in_polygon, distance_to_polygon_m
        from findhub_guard.store import Store

        cfg = json.loads(config_json)
        store = Store(cfg["db_path"])
        timeout = int(cfg.get("locate_timeout_seconds", 60))
        default_cooldown = int(cfg.get("alert_cooldown_seconds", 1800))
        email_cfg = cfg.get("email") or {}
        push_cfg = cfg.get("push") or {}
        only = cfg.get("only")
        phone_lat = cfg.get("phone_lat")
        phone_lon = cfg.get("phone_lon")

        # Listing devices can fail offline / on flaky auth. Don't abort the
        # whole cycle: fall back to last-known locations so geofence/leash
        # still alert even when we can't reach Google this minute.
        list_error = ""
        try:
            with _GFMT_LOCK:
                name_to_id = dict(finder.list_trackers())
        except Exception as exc:  # noqa: BLE001
            name_to_id = {}
            list_error = f"{type(exc).__name__}: {exc}"
        events = []
        locations = {}
        status = {}

        for t in cfg.get("trackers", []):
            name = t["name"]
            if only and name != only:
                continue
            zones = t.get("zones") or []
            stored_tr = store.get_tracker(name) or {}
            # Ako popis uređaja trenutno ne radi, može se koristiti spremljeni canonic_id.
            cid = name_to_id.get(name) or stored_tr.get("canonic_id") or None
            if cid:
                store.set_canonic_id(name, cid)

            fix = None
            locate_error = ""
            fixes = None
            if cid:
                try:
                    with _GFMT_LOCK:
                        fixes = finder.locate(cid, name, timeout_s=timeout)
                    fix = finder.newest_coord_fix(fixes)
                except Exception as exc:  # noqa: BLE001
                    locate_error = f"{type(exc).__name__}: {exc}"
                    fix = None
            stale = False
            reason = ""
            if fix is None:
                # Fresh locate failed/unavailable (rate-limit, offline, or no
                # device id this cycle). Fall back to the last-known location
                # so EVERY tracker is still evaluated and can alert this cycle.
                tr = store.get_tracker(name)
                if not tr or tr.get("last_lat") is None:
                    if not cid:
                        reason = "list_error" if list_error else "no_tag"
                    elif locate_error:
                        reason = "locate_error"
                    elif fixes is not None and len(fixes) == 0:
                        reason = "no_report"
                    else:
                        reason = "no_coords"
                    status[name] = {"reason": reason, "error": locate_error or list_error,
                                    "list_error": list_error, "has_id": bool(cid),
                                    "checked": int(time.time())}
                    continue
                fix = finder.LocationFix(tr["last_lat"], tr["last_lon"],
                                         int(tr.get("last_time") or 0),
                                         float(tr.get("last_accuracy") or 0.0), False, "")
                stale = True
                reason = "cached"
            else:
                reason = "fresh"
            if not stale:
                store.update_location(name, fix.lat, fix.lon, fix.time, fix.accuracy)
                store.add_event(name, "ping", "", "", fix.lat, fix.lon, 0, "Provjera")
            cooldown = int(t.get("cooldown_seconds", default_cooldown))
            saved_tr = store.get_tracker(name) or {}
            cid_str = cid or saved_tr.get("canonic_id") or ""
            locations[name] = {"lat": fix.lat, "lon": fix.lon, "time": fix.time,
                               "accuracy": round(fix.accuracy), "stale": stale,
                               "id": cid_str, "name": name, "reason": reason,
                               "error": locate_error or list_error}
            status[name] = {"reason": reason, "error": locate_error or list_error,
                            "checked": int(time.time())}
            now = int(time.time())

            # ---------------- zones (state-based) ----------------
            for z in zones:
                label = z.get("label", "Zona")
                kind = z.get("kind", "safe")
                poly = z.get("poly")
                if poly and len(poly) >= 3:
                    inside = point_in_polygon(fix.lat, fix.lon, poly)
                    dist = 0.0 if inside else distance_to_polygon_m(fix.lat, fix.lon, poly)
                else:
                    dist = haversine_m(fix.lat, fix.lon, float(z["lat"]), float(z["lon"]))
                    inside = dist <= float(z["radius_m"])
                bad = (kind == "safe" and not inside) or (kind == "nogo" and inside)

                st = store.get_zone_state(name, label)
                prev_bad = bool(st["inside"]) if st else False
                last_alert = int(st["last_alert"]) if st else 0

                if bad:
                    fire = (not prev_bad) or (now - last_alert >= cooldown)
                    if fire:
                        if kind == "safe" and z.get("alert_exit", True):
                            _emit(events, store, email_cfg, push_cfg, name, "exit",
                                  label, kind, fix, dist, f"Izašao iz zone '{label}'")
                            last_alert = now
                        elif kind == "nogo" and z.get("alert_enter", True):
                            _emit(events, store, email_cfg, push_cfg, name, "enter",
                                  label, kind, fix, dist, f"Ušao u NO-GO zonu '{label}'")
                            last_alert = now
                    store.set_zone_state(name, label, True, last_alert)
                else:
                    if prev_bad:
                        if kind == "safe" and z.get("alert_enter", True):
                            _emit(events, store, email_cfg, push_cfg, name, "enter",
                                  label, kind, fix, dist, f"Vratio se u zonu '{label}'")
                        elif kind == "nogo" and z.get("alert_exit", True):
                            _emit(events, store, email_cfg, push_cfg, name, "exit",
                                  label, kind, fix, dist, f"Izašao iz NO-GO zone '{label}'")
                    store.set_zone_state(name, label, False, last_alert)

            # ---------------- leash (distance from phone) ----------------
            leash = t.get("leash") or {}
            if leash.get("enabled") and phone_lat is not None and phone_lon is not None:
                d = haversine_m(fix.lat, fix.lon, float(phone_lat), float(phone_lon))
                bad = d > float(leash.get("max_distance_m", 100))
                st = store.get_zone_state(name, "__leash__")
                prev_bad = bool(st["inside"]) if st else False
                last_alert = int(st["last_alert"]) if st else 0
                if bad:
                    if (not prev_bad) or (now - last_alert >= cooldown):
                        _emit(events, store, email_cfg, push_cfg, name, "leash",
                              "", "", fix, d, f"Dalje od tebe: {d:.0f} m")
                        last_alert = now
                    store.set_zone_state(name, "__leash__", True, last_alert)
                else:
                    store.set_zone_state(name, "__leash__", False, last_alert)

        return json.dumps({"ok": True, "events": events, "locations": locations,
                           "status": status, "list_error": list_error})
    except Exception as exc:  # noqa: BLE001
        return json.dumps({"ok": False, "error": f"{exc}", "trace": traceback.format_exc()})


def _emit(events, store, email_cfg, push_cfg, name, etype, label, kind, fix, dist, msg):
    from findhub_guard import notifier
    ev = {"name": name, "type": etype, "zone": label, "kind": kind,
          "lat": fix.lat, "lon": fix.lon, "time": fix.time,
          "distance": round(dist), "maps": notifier.maps_link(fix.lat, fix.lon)}
    events.append(ev)
    store.add_event(name, etype, label, kind, fix.lat, fix.lon, dist, msg)
    _notify(email_cfg, push_cfg, ev, msg)


def _notify(email_cfg, push_cfg, ev, msg):
    from findhub_guard import notifier
    try:
        when = notifier.fmt_time(ev["time"])
        icon = "⚠" if ev["type"] == "exit" or ev.get("kind") == "nogo" else "➡"
        title = f"{icon} {ev['name']}: {msg}"
        body = (f"{msg}\nUređaj: {ev['name']}\nVrijeme: {when}\n"
                f"Lokacija: {ev['lat']:.6f}, {ev['lon']:.6f}\nKarta: {ev.get('maps','')}")
        notifier.send_email(email_cfg, title, body)
        notifier.send_push(push_cfg, title, body, ev.get("maps", ""))
    except Exception:  # noqa: BLE001
        pass


# ----------------------------------------------------------------------- logs
def history(db_path: str, name: str, limit: int = 100) -> str:
    try:
        from findhub_guard.store import Store
        return json.dumps({"ok": True, "events": Store(db_path).history(name, limit)})
    except Exception as exc:  # noqa: BLE001
        return json.dumps({"ok": False, "error": f"{exc}"})


def history_all(db_path: str, limit: int = 200) -> str:
    try:
        from findhub_guard.store import Store
        return json.dumps({"ok": True, "events": Store(db_path).history_all(limit)})
    except Exception as exc:  # noqa: BLE001
        return json.dumps({"ok": False, "error": f"{exc}"})


def overview(db_path: str) -> str:
    try:
        from findhub_guard.store import Store
        st = Store(db_path)
        out = []
        for t in st.all_trackers():
            name = t["name"]
            last_exit = st.last_event(name, "exit")
            last_enter = st.last_event(name, "enter")
            out.append({
                "name": name,
                "last_lat": t.get("last_lat"), "last_lon": t.get("last_lon"),
                "last_time": t.get("last_time"), "last_accuracy": t.get("last_accuracy"),
                "last_exit": last_exit, "last_enter": last_enter,
            })
        return json.dumps({"ok": True, "trackers": out})
    except Exception as exc:  # noqa: BLE001
        return json.dumps({"ok": False, "error": f"{exc}"})


def timeline(db_path: str, name: str, since: int, until: int) -> str:
    try:
        from findhub_guard.store import Store
        pts = Store(db_path).track(name, int(since), int(until))
        return json.dumps({"ok": True, "points": [
            {"lat": p["lat"], "lon": p["lon"], "ts": p["ts"]} for p in pts]})
    except Exception as exc:  # noqa: BLE001
        return json.dumps({"ok": False, "error": f"{exc}"})
