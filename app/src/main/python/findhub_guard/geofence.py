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


def point_in_polygon(lat: float, lon: float, poly) -> bool:
    """Ray-casting point-in-polygon. `poly` = [[lat, lon], ...] (>=3 points)."""
    n = len(poly)
    if n < 3:
        return False
    inside = False
    j = n - 1
    for i in range(n):
        yi, xi = poly[i][0], poly[i][1]
        yj, xj = poly[j][0], poly[j][1]
        if ((yi > lat) != (yj > lat)) and \
           (lon < (xj - xi) * (lat - yi) / ((yj - yi) or 1e-12) + xi):
            inside = not inside
        j = i
    return inside


def distance_to_polygon_m(lat: float, lon: float, poly) -> float:
    """Approximate distance (m) from a point to the nearest polygon vertex.
    Used only for display when a point is outside a drawn zone."""
    if not poly:
        return 0.0
    return min(haversine_m(lat, lon, p[0], p[1]) for p in poly)
