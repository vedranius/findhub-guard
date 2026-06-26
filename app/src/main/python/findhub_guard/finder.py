"""Thin wrapper over the vendored GoogleFindMyTools project.

We reuse its auth, request and decryption building blocks, but expose two
clean functions that RETURN structured data (the upstream code only prints):

    list_trackers()         -> [(name, canonic_id), ...]
    locate(canonic_id, ...) -> [LocationFix, ...]   (newest reports)

The GoogleFindMyTools repo must be cloned and its path put on sys.path
(handled in main/run.py via cfg.gfmt_path).
"""
from __future__ import annotations

import logging
import threading
import time
from dataclasses import dataclass
from typing import List, Optional, Tuple

log = logging.getLogger("findhub_guard.finder")

# A single in-process lock: GoogleFindMyTools' FcmReceiver is a singleton and
# location requests are correlated by request UUID, so we serialise them.
_locate_lock = threading.Lock()


@dataclass
class LocationFix:
    lat: Optional[float]
    lon: Optional[float]
    time: int            # unix seconds
    accuracy: float
    is_own_report: bool
    semantic_name: str   # set for "semantic" (named-place) reports, else ""

    @property
    def has_coords(self) -> bool:
        return self.lat is not None and self.lon is not None


def list_trackers() -> List[Tuple[str, str]]:
    """Return [(device_name, canonic_id), ...] for all Spot devices/tags.

    Robust against a just-added / not-yet-provisioned tracker: a single device
    that fails to parse (missing name, no canonic id, unexpected fields) is
    SKIPPED instead of breaking the whole list. Previously one bad device made
    the entire tracker list disappear and froze the app.
    """
    from NovaApi.ListDevices.nbe_list_devices import request_device_list
    from ProtoDecoders.decoder import parse_device_list_protobuf
    from ProtoDecoders import DeviceUpdate_pb2

    result_hex = request_device_list()
    if not result_hex:
        return []
    device_list = parse_device_list_protobuf(result_hex)

    out: List[Tuple[str, str]] = []
    for device in device_list.deviceMetadata:
        try:
            ident = device.identifierInformation
            if ident.type == DeviceUpdate_pb2.IDENTIFIER_ANDROID:
                canonic_ids = ident.phoneInformation.canonicIds.canonicId
            else:
                canonic_ids = ident.canonicIds.canonicId
            name = device.userDefinedDeviceName or ""
            for cid in canonic_ids:
                cid_val = getattr(cid, "id", "") or ""
                if not cid_val:
                    continue
                out.append((name or cid_val, cid_val))
        except Exception as exc:  # noqa: BLE001
            log.warning("Skipping a device that failed to parse: %s", exc)
            continue
    return out


def _extract_fixes(device_update) -> List[LocationFix]:
    """Mirror of GoogleFindMyTools' decrypt loop, but returns data."""
    import hashlib

    from FMDNCrypto.foreign_tracker_cryptor import decrypt
    from KeyBackup.cloud_key_decryptor import decrypt_aes_gcm
    from NovaApi.ExecuteAction.LocateTracker.decrypt_locations import (
        retrieve_identity_key,
        is_mcu_tracker,
    )
    from ProtoDecoders import DeviceUpdate_pb2, Common_pb2

    info = device_update.deviceMetadata.information
    registration = info.deviceRegistration
    identity_key = retrieve_identity_key(registration)
    is_mcu = is_mcu_tracker(registration)

    reports = info.locationInformation.reports.recentLocationAndNetworkLocations
    locations = list(reports.networkLocations)
    times = list(reports.networkLocationTimestamps)
    if reports.HasField("recentLocation"):
        locations.append(reports.recentLocation)
        times.append(reports.recentLocationTimestamp)

    fixes: List[LocationFix] = []
    for loc, t in zip(locations, times):
        ts = int(t.seconds)
        if loc.status == Common_pb2.Status.SEMANTIC:
            fixes.append(LocationFix(
                lat=None, lon=None, time=ts, accuracy=0.0,
                is_own_report=True, semantic_name=loc.semanticLocation.locationName,
            ))
            continue

        enc = loc.geoLocation.encryptedReport.encryptedLocation
        pub_rand = loc.geoLocation.encryptedReport.publicKeyRandom
        if pub_rand == b"":  # own report
            dec = decrypt_aes_gcm(hashlib.sha256(identity_key).digest(), enc)
        else:
            offset = 0 if is_mcu else loc.geoLocation.deviceTimeOffset
            dec = decrypt(identity_key, enc, pub_rand, offset)

        proto_loc = DeviceUpdate_pb2.Location()
        proto_loc.ParseFromString(dec)
        fixes.append(LocationFix(
            lat=proto_loc.latitude / 1e7,
            lon=proto_loc.longitude / 1e7,
            time=ts,
            accuracy=float(loc.geoLocation.accuracy),
            is_own_report=bool(loc.geoLocation.encryptedReport.isOwnReport),
            semantic_name="",
        ))
    return fixes


def locate(canonic_id: str, name: str = "", timeout_s: int = 60) -> List[LocationFix]:
    """Request a fresh location for one tracker and return decrypted fixes.

    Returns [] if no response arrives within timeout_s.
    """
    from Auth.fcm_receiver import FcmReceiver
    from NovaApi.ExecuteAction.LocateTracker.location_request import create_location_request
    from NovaApi.nova_request import nova_request
    from NovaApi.scopes import NOVA_ACTION_API_SCOPE
    from NovaApi.util import generate_random_uuid
    from ProtoDecoders.decoder import parse_device_update_protobuf

    with _locate_lock:
        request_uuid = generate_random_uuid()
        captured = {"update": None}

        def handle(response):
            update = parse_device_update_protobuf(response)
            if update.fcmMetadata.requestUuid == request_uuid:
                captured["update"] = update

        fcm = FcmReceiver()
        fcm_token = fcm.register_for_location_updates(handle)
        try:
            hex_payload = create_location_request(canonic_id, fcm_token, request_uuid)
            nova_request(NOVA_ACTION_API_SCOPE, hex_payload)

            deadline = time.time() + timeout_s
            while captured["update"] is None and time.time() < deadline:
                time.sleep(0.2)

            if captured["update"] is None:
                log.warning("Locate timeout for %s (%s)", name or canonic_id, canonic_id)
                return []

            try:
                return _extract_fixes(captured["update"])
            except Exception as exc:  # noqa: BLE001
                log.error("Decrypt failed for %s: %s", name or canonic_id, exc)
                return []
        finally:
            # Don't let per-call callbacks pile up on the FcmReceiver singleton.
            try:
                fcm.location_update_callbacks.remove(handle)
            except (ValueError, AttributeError):
                pass


def newest_coord_fix(fixes: List[LocationFix]) -> Optional[LocationFix]:
    """Pick the most recent fix that actually has coordinates."""
    coord = [f for f in fixes if f.has_coords]
    if not coord:
        return None
    return max(coord, key=lambda f: f.time)
