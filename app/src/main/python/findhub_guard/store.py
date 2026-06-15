"""SQLite persistence: tracker state + event history."""
from __future__ import annotations

import sqlite3
import threading
import time
from typing import List, Optional, Dict, Any


SCHEMA = """
CREATE TABLE IF NOT EXISTS trackers (
    name            TEXT PRIMARY KEY,
    canonic_id      TEXT,
    last_lat        REAL,
    last_lon        REAL,
    last_time       INTEGER,
    last_accuracy   REAL,
    fence_lat       REAL,
    fence_lon       REAL,
    fence_radius_m  REAL,
    outside         INTEGER DEFAULT 0,
    last_alert_time INTEGER DEFAULT 0,
    updated_at      INTEGER
);
CREATE TABLE IF NOT EXISTS events (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    ts        INTEGER,
    name      TEXT,
    type      TEXT,
    lat       REAL,
    lon       REAL,
    distance  REAL,
    message   TEXT
);
CREATE INDEX IF NOT EXISTS idx_events_name_ts ON events(name, ts);
"""


class Store:
    def __init__(self, path: str):
        self._lock = threading.Lock()
        self._conn = sqlite3.connect(path, check_same_thread=False)
        self._conn.row_factory = sqlite3.Row
        with self._conn:
            self._conn.executescript(SCHEMA)

    def upsert_fence(self, name: str, lat: float, lon: float, radius_m: float) -> None:
        now = int(time.time())
        with self._lock, self._conn:
            self._conn.execute(
                """INSERT INTO trackers(name, fence_lat, fence_lon, fence_radius_m, updated_at)
                   VALUES(?,?,?,?,?)
                   ON CONFLICT(name) DO UPDATE SET
                     fence_lat=excluded.fence_lat,
                     fence_lon=excluded.fence_lon,
                     fence_radius_m=excluded.fence_radius_m,
                     updated_at=excluded.updated_at""",
                (name, lat, lon, radius_m, now),
            )

    def set_canonic_id(self, name: str, canonic_id: str) -> None:
        with self._lock, self._conn:
            self._conn.execute(
                "UPDATE trackers SET canonic_id=? WHERE name=?", (canonic_id, name)
            )

    def update_location(self, name: str, lat: float, lon: float, ts: int,
                        accuracy: float) -> None:
        now = int(time.time())
        with self._lock, self._conn:
            self._conn.execute(
                """UPDATE trackers SET last_lat=?, last_lon=?, last_time=?,
                   last_accuracy=?, updated_at=? WHERE name=?""",
                (lat, lon, ts, accuracy, now, name),
            )

    def set_outside(self, name: str, outside: bool, alert_time: Optional[int] = None) -> None:
        with self._lock, self._conn:
            if alert_time is not None:
                self._conn.execute(
                    "UPDATE trackers SET outside=?, last_alert_time=? WHERE name=?",
                    (1 if outside else 0, alert_time, name),
                )
            else:
                self._conn.execute(
                    "UPDATE trackers SET outside=? WHERE name=?",
                    (1 if outside else 0, name),
                )

    def get(self, name: str) -> Optional[Dict[str, Any]]:
        with self._lock:
            row = self._conn.execute(
                "SELECT * FROM trackers WHERE name=?", (name,)
            ).fetchone()
        return dict(row) if row else None

    def all_trackers(self) -> List[Dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM trackers").fetchall()
        return [dict(r) for r in rows]

    def add_event(self, name: str, etype: str, lat: Optional[float],
                  lon: Optional[float], distance: Optional[float], message: str) -> None:
        with self._lock, self._conn:
            self._conn.execute(
                "INSERT INTO events(ts, name, type, lat, lon, distance, message) "
                "VALUES(?,?,?,?,?,?,?)",
                (int(time.time()), name, etype, lat, lon, distance, message),
            )

    def history(self, name: str, limit: int = 100) -> List[Dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM events WHERE name=? ORDER BY ts DESC LIMIT ?",
                (name, limit),
            ).fetchall()
        return [dict(r) for r in rows]
