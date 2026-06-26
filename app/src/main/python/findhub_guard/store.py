"""SQLite persistence: tracker last-state, per-zone enter/exit state, event log."""
from __future__ import annotations

import sqlite3
import threading
import time
from typing import Any, Dict, List, Optional

SCHEMA = """
CREATE TABLE IF NOT EXISTS trackers (
    name          TEXT PRIMARY KEY,
    canonic_id    TEXT,
    last_lat      REAL,
    last_lon      REAL,
    last_time     INTEGER,
    last_accuracy REAL,
    updated_at    INTEGER
);
CREATE TABLE IF NOT EXISTS zone_state (
    tracker    TEXT,
    label      TEXT,
    inside     INTEGER,
    last_alert INTEGER DEFAULT 0,
    PRIMARY KEY (tracker, label)
);
CREATE TABLE IF NOT EXISTS events (
    id       INTEGER PRIMARY KEY AUTOINCREMENT,
    ts       INTEGER,
    name     TEXT,
    type     TEXT,          -- enter | exit | ping
    zone     TEXT,
    kind     TEXT,          -- safe | nogo
    lat      REAL,
    lon      REAL,
    distance REAL,
    message  TEXT
);
CREATE INDEX IF NOT EXISTS idx_events_ts ON events(ts);
CREATE INDEX IF NOT EXISTS idx_events_name_ts ON events(name, ts);
"""


class Store:
    def __init__(self, path: str):
        self._lock = threading.Lock()
        self._conn = sqlite3.connect(path, check_same_thread=False)
        self._conn.row_factory = sqlite3.Row
        with self._conn:
            self._conn.executescript(SCHEMA)

    # ----------------------------------------------------------- trackers
    def ensure_tracker(self, name: str) -> None:
        with self._lock, self._conn:
            self._conn.execute(
                "INSERT OR IGNORE INTO trackers(name, updated_at) VALUES(?,?)",
                (name, int(time.time())))

    def set_canonic_id(self, name: str, canonic_id: str) -> None:
        self.ensure_tracker(name)
        with self._lock, self._conn:
            self._conn.execute("UPDATE trackers SET canonic_id=? WHERE name=?",
                               (canonic_id, name))

    def update_location(self, name: str, lat: float, lon: float, ts: int,
                        accuracy: float) -> None:
        self.ensure_tracker(name)
        with self._lock, self._conn:
            self._conn.execute(
                "UPDATE trackers SET last_lat=?, last_lon=?, last_time=?, "
                "last_accuracy=?, updated_at=? WHERE name=?",
                (lat, lon, ts, accuracy, int(time.time()), name))

    def get_tracker(self, name: str) -> Optional[Dict[str, Any]]:
        with self._lock:
            r = self._conn.execute("SELECT * FROM trackers WHERE name=?", (name,)).fetchone()
        return dict(r) if r else None

    def all_trackers(self) -> List[Dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM trackers").fetchall()
        return [dict(r) for r in rows]

    # --------------------------------------------------------- zone state
    def get_zone_state(self, tracker: str, label: str) -> Optional[Dict[str, Any]]:
        with self._lock:
            r = self._conn.execute(
                "SELECT * FROM zone_state WHERE tracker=? AND label=?",
                (tracker, label)).fetchone()
        return dict(r) if r else None

    def set_zone_state(self, tracker: str, label: str, inside: bool, last_alert: int) -> None:
        with self._lock, self._conn:
            self._conn.execute(
                "INSERT INTO zone_state(tracker, label, inside, last_alert) VALUES(?,?,?,?) "
                "ON CONFLICT(tracker, label) DO UPDATE SET inside=excluded.inside, "
                "last_alert=excluded.last_alert",
                (tracker, label, 1 if inside else 0, last_alert))

    # ------------------------------------------------------------- events
    def add_event(self, name: str, etype: str, zone: str, kind: str,
                  lat: Optional[float], lon: Optional[float],
                  distance: Optional[float], message: str) -> None:
        with self._lock, self._conn:
            self._conn.execute(
                "INSERT INTO events(ts, name, type, zone, kind, lat, lon, distance, message) "
                "VALUES(?,?,?,?,?,?,?,?,?)",
                (int(time.time()), name, etype, zone, kind, lat, lon, distance, message))

    def history(self, name: str, limit: int = 100) -> List[Dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM events WHERE name=? ORDER BY ts DESC LIMIT ?",
                (name, limit)).fetchall()
        return [dict(r) for r in rows]

    def history_all(self, limit: int = 200) -> List[Dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM events ORDER BY ts DESC LIMIT ?", (limit,)).fetchall()
        return [dict(r) for r in rows]

    def last_event(self, name: str, etype: str) -> Optional[Dict[str, Any]]:
        with self._lock:
            r = self._conn.execute(
                "SELECT * FROM events WHERE name=? AND type=? ORDER BY ts DESC LIMIT 1",
                (name, etype)).fetchone()
        return dict(r) if r else None

    def track(self, name: str, since: int, until: int, limit: int = 5000) -> List[Dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT ts, lat, lon FROM events WHERE name=? AND type='ping' "
                "AND lat IS NOT NULL AND ts BETWEEN ? AND ? ORDER BY ts ASC LIMIT ?",
                (name, since, until, limit)).fetchall()
        return [dict(r) for r in rows]
