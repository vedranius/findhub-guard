"""Geofence math: distance + breach detection."""
from __future__ import annotations

import math
from dataclasses import dataclass


EARTH_RADIUS_M = 6_371_000.0


def haversine_m(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Great-circle distance between two lat/lon points, in metres."""
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dphi = math.radians(lat2 - lat1)
    dlmb = math.radians(lon2 - lon1)
    a = math.sin(dphi / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dlmb / 2) ** 2
    return 2 * EARTH_RADIUS_M * math.asin(min(1.0, math.sqrt(a)))


@dataclass
class FenceResult:
    distance_m: float
    radius_m: float
    outside: bool


def evaluate(lat: float, lon: float, center_lat: float, center_lon: float,
             radius_m: float) -> FenceResult:
    d = haversine_m(lat, lon, center_lat, center_lon)
    return FenceResult(distance_m=d, radius_m=radius_m, outside=d > radius_m)
