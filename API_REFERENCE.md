# Google Find Hub — API Reference

This document catalogs all known API capabilities, both official and reverse-engineered, for Google's Find Hub / Find My Device tracker ecosystem.

> **Last updated:** June 2026

---

## Official Public API

**Google does NOT provide a public API, SDK, or REST endpoint for Find My Device / Find Hub.**

The service is restricted to:
- The official Find Hub web interface: https://www.google.com/android/find
- The Find Hub Android app (`com.google.android.apps.adm`)

Google's reasoning: **end-to-end encryption (E2EE)** — location data is encrypted such that even Google cannot decrypt it. Only the device owner holds the private key.

**No rate limits are documented** because there is no public API to rate-limit.

---

## Official Hardware Partner Spec: FMDN

For manufacturers building BLE tracker tags (Tile, Chipolo, Pebblebee, etc.):

| Resource | URL |
|----------|-----|
| FMDN Specification | https://developers.google.com/nearby/fast-pair/specifications/extensions/fmdn |
| Partner Integration Guide | https://developers.google.com/nearby/fast-pair/landing-page-find-hub |
| Fast Pair Spec Overview | https://developers.google.com/nearby/fast-pair/specifications |

**Key details:**
- Defines BLE advertising protocols, GATT characteristics, E2EE key exchange
- Not a software API — it's a Bluetooth protocol spec for firmware
- GATT Characteristic UUID: `FE2C1238-8366-4814-8EB0-01DE32100BEA`
- Requires Google approval, NDA, and typically 100K+ yearly units

---

## Unofficial / Reverse-Engineered APIs

### GoogleFindMyTools

| Resource | URL |
|----------|-----|
| Repository | https://github.com/leonboe1/GoogleFindMyTools |
| Research Paper | "Okay Google, Where's My Tracker?" (PETS 2025) |
| Paper Artifacts | https://github.com/seemoo-lab/Artifacts-for-Okay-Google-Where-is-My-Tracker |

### Two Internal Google APIs Discovered

#### A. Nova API (Device Management & Actions)

| Property | Value |
|----------|-------|
| **Base URL** | `https://android.googleapis.com/nova/{scope}` |
| **Auth** | Bearer token (ADM OAuth token from Chrome session) |
| **Content-Type** | `application/x-www-form-urlencoded; charset=UTF-8` |
| **User-Agent** | `fmd/20006320; gzip` |
| **Protocol** | Protobuf-encoded payloads |

**Known Scopes/Endpoints:**

| Scope | Function |
|-------|----------|
| `nbe_list_devices` | List all Find My Device / Find Hub trackers and Android devices |
| `nbe_execute_action` | Execute actions on devices (locate, ring, etc.) |

**Data Returned (protobuf-decoded):**

| Field | Type | Description |
|-------|------|-------------|
| Device name | string | User-assigned name |
| Device type | enum | SPOT_DEVICE (tracker) or Android device |
| Canonical device ID | string | Internal device identifier |
| Model ID | string | Hardware model |
| Manufacturer | string | Device manufacturer |
| Latitude | int32 | Location lat (as int / 1e7) |
| Longitude | int32 | Location lon (as int / 1e7) |
| Altitude | int32 | Meters above sea level |
| Accuracy | float | Accuracy radius in meters |
| Timestamp | int64 | Unix timestamp of location report |
| Semantic location | string | Named location (e.g., "Home", "Office") |
| Own report flag | bool | Whether the location came from the owner's device |
| Battery status | int | Battery level (partially exposed) |
| E2EE keys | bytes | Identity key, encrypted user secrets |

**Actions Available (via ExecuteAction):**

| Action | Status | Notes |
|--------|--------|-------|
| **Locate tracker** | Working | Sends location request, receives encrypted location via FCM push |
| **Ring tracker** | Supported in protobuf | Not yet implemented in GoogleFindMyTools |
| **Lock device** | Only for Android phones | Not available for BLE trackers |
| **Erase device** | Only for Android phones | Not available for BLE trackers |

#### B. Spot API (Device Registration & Management)

| Property | Value |
|----------|-------|
| **Base URL** | `https://spot-pa.googleapis.com/google.internal.spot.v1.SpotService/{scope}` |
| **Auth** | Bearer token (Spot OAuth token) |
| **Protocol** | gRPC over HTTP/2 |
| **User-Agent** | `com.google.android.gms/244433022 grpc-java-cronet/1.69.0-SNAPSHOT` |
| **Content-Type** | `application/grpc` |

**Known Endpoints:**

| Endpoint | Function |
|----------|----------|
| `CreateBleDevice` | Register a new BLE tracker on the Find My Device network |
| `GetEidInfoForE2eeDevices` | Get EID (Ephemeral Identifier) info and owner key version |
| `UploadPrecomputedPublicKeyIds` | Upload/refresh precomputed public key IDs for custom trackers |

**Data in CreateBleDevice:**

| Field | Description |
|-------|-------------|
| Fast Pair Model ID | Hardware model identifier |
| Device description | Name, type, image URL |
| E2EE public key registration | Rotation exponent, pairing date |
| Encrypted user secrets | Identity key, account key, SHA256 public address |
| Ring key | Key for authenticated ring commands |
| Recovery key | Key for device recovery |
| Unwanted tracking key | Key for unwanted tracking detection |
| Manufacturer name | Device manufacturer |
| Model name | Device model |

---

## What Data Can Be Retrieved

| Data Type | Available? | Via | Notes |
|-----------|-----------|-----|-------|
| **Location (lat/lon)** | YES | Nova API | Decrypted from E2EE reports; lat/lon as int/1e7 |
| **Altitude** | YES | Nova API | From decrypted location protobuf |
| **Accuracy** | YES | Nova API | Accuracy radius in meters |
| **Timestamp** | YES | Nova API | Unix timestamp of location report |
| **Semantic location** | YES | Nova API | Named location (e.g., "Home") |
| **Device name** | YES | Nova API | User-assigned name |
| **Device type** | YES | Nova API | SPOT_DEVICE (tracker) or Android device |
| **Model ID** | YES | Nova API | Hardware model identifier |
| **Manufacturer** | YES | Nova API | Device manufacturer |
| **Battery level** | PARTIAL | Nova API | Exists in protobuf but limited in current tools |
| **Ring** | PROTOBUF ONLY | Nova API | ExecuteAction supports it but not yet implemented in GoogleFindMyTools |
| **Lock/Erase** | NO | — | Only available for Android phones via web UI |

---

## Authentication Flow

The unofficial API requires two OAuth tokens:

1. **ADM Token** (Android Device Manager) — extracted from Chrome's `oauth_token` cookie via `gpsoauth`
2. **Spot Token** — separate OAuth token for the Spot API
3. **AAS Token** — used for key backup decryption

Auth is done via Chrome browser automation (Selenium/ChromeDriver) on first run, then cached in `Auth/secrets.json`.

---

## Key Technical Details

| Concept | Description |
|---------|-------------|
| **E2EE** | Location reports are encrypted with AES-GCM using the device's identity key |
| **Key Rotation** | Trackers rotate their ephemeral identifiers (EID) every 1024 seconds (~17 min) |
| **BLE Advertising** | Trackers advertise Eddystone-type frames (frame type 0x40 or 0x41) |
| **Crowdsourced** | Nearby Android devices pick up BLE signals, encrypt location with tracker's public key, upload to Google |
| **FCM Push** | Location responses are delivered via Firebase Cloud Messaging (async) |
| **Protobuf** | All Nova API payloads are Protocol Buffer encoded |
| **gRPC** | All Spot API payloads use gRPC over HTTP/2 |

---

## Limitations

1. **No official public API** — everything is reverse-engineered and may break
2. **Rate limits undocumented** — Google may throttle or block heavy usage
3. **E2EE prevents third-party decryption** — only the device owner can decrypt locations
4. **Battery level is limited** — not always exposed in API responses
5. **Ring not implemented** — protobuf supports it but GoogleFindMyTools doesn't use it yet
6. **No historical location API** — only the most recent location is available
7. **No geofence API** — geofencing must be done client-side
8. **No push notification API** — FCM delivery is tied to Google's internal infrastructure

---

## See Also

- [FindHub Guard README](README.md) — app documentation
- [GoogleFindMyTools](https://github.com/leonboe1/GoogleFindMyTools) — reverse-engineered tools
- [FMDN Spec](https://developers.google.com/nearby/fast-pair/specifications/extensions/fmdn) — official BLE protocol spec
