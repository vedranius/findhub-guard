# FindHub Guard 1.0.1

Samostalna Android aplikacija (jedan APK) koja prati tvoje **Google Find Hub**
tagove, geofencira ih na karti i javi ti kad uređaj izađe iz dopuštene zone.

**Promjene u 1.0.1:** popravljen drugi korak prijave — sada se prvo prijaviš na Google web-sesiju pa se tek onda dohvaća E2EE ključ (rješava grešku 401 malformed).


## Što aplikacija radi

- **Prati Find Hub tagove** (Chipolo, Pebblebee, Moto Tag, DIY ESP32…) vezane uz
  tvoj Google račun — sve što se inače vidi u Find Hubu.
- **Geofence po tagu:** na karti povučeš centar zone i postaviš **radijus**.
- **Aktivna provjera u zadanom intervalu** (WorkManager u pozadini).
- **Obavijest kad tag izađe iz zone** — Android notifikacija s **nazivom
  uređaja, vremenom, točnom lokacijom, udaljenošću od centra i linkom na kartu**.
  Opcionalno i **e-mail (SMTP)** te **push preko ntfy**.
- **Obavijest o povratku** u zonu.
- **Sve na uređaju** — bez servera, bez RPi-a, bez Termuxa.

## Kako radi (tehnički)

- **Ugrađeni Python (Chaquopy):** motor [GoogleFindMyTools](https://github.com/leonboe1/GoogleFindMyTools)
  vrti se *unutar* aplikacije; lokacije se dohvaćaju i **dekriptiraju na uređaju**.
- **Prijava u samoj aplikaciji (dva WebView koraka):**
  1. `accounts.google.com/EmbeddedSetup` → uhvati `oauth_token` → AAS master token.
  2. Googleova *security-domain* stranica → native `window.mm` bridge
     (`setVaultSharedKeys`) → E2EE shared key.
- **Karta:** osmdroid (OpenStreetMap, bez API ključa).
- **Logika geofenca** (haversine, cooldown protiv spama, povijest) — pokrivena
  offline testovima.

## Važna ograničenja (pošteno)

- **Prijava na Google ide jednom, u aplikaciji** — ne može se zaobići.
- **Google jako ograničava osvježavanje (2025.):** svježu lokaciju pojedinog
  taga često daje tek **svakih nekoliko sati**. Interval je gornja granica, ne
  garancija — **pravi real-time nije moguć**.
- Radi **samo s tvojim tagovima** na tvom računu. Neslužbeno, na sivoj zoni
  Googleovih uvjeta; može se "slomiti" kad Google promijeni protokol.
- Pozadinski rad ovisi o Androidu — isključi optimizaciju baterije za app.

## Instalacija

Preuzmi `FindHubGuard-v1.0.1.apk` ispod, dopusti instalaciju iz nepoznatih
izvora i instaliraj. Pri prvom pokretanju slijedi prijavu u aplikaciji.

> Debug-potpisani APK za sideload (nije s Google Play-a).
