# FindHub Guard — jedan APK (Python ugrađen)

Samostalna Android aplikacija koja prati tvoje **Google Find Hub** tagove,
geofencira ih (radijus na karti) i šalje obavijest kad tag izađe iz zone —
**bez RPi-a i bez Termuxa**. Motor (GoogleFindMyTools) vrti se *unutar* appa
preko [Chaquopy](https://chaquo.com/chaquopy/) (Python na Androidu).

> ⚠️ **Iskreno o ograničenjima — pročitaj prije nego potrošiš vrijeme:**
> - **Prijava na Google ide jednom, u samoj aplikaciji** (dva WebView koraka:
>   `oauth_token` + dohvat E2EE ključa iz Googleovog vaulta). Bez toga app ne
>   može čitati lokacije — to se ne može zaobići.
> - **Google jako ograničava osvježavanje** (od 2025.) — svježu lokaciju za
>   pojedini tag često daje tek svakih nekoliko sati. Interval u appu je gornja
>   granica, ne garancija svježih podataka. Pravi real-time nije moguć.
> - Radi **samo s tvojim tagovima** na tvom Google računu. Neslužbeno je i na
>   sivoj zoni Googleovih uvjeta; može se "slomiti" kad Google promijeni protokol
>   (tada treba update GoogleFindMyToolsa).
> - Dijelove koji se izvode na uređaju (WebView prijava + dekripcija) **nije
>   moguće unaprijed testirati bez stvarnog telefona, računa i tagova.** Ovo je
>   prva verzija koju treba potvrditi na uređaju; prvi CI build može zatražiti
>   sitni tweak verzije nekog crypto paketa (vidi dolje).

## Build (GitHub Actions)

1. Stavi cijeli `findhub-guard-app/` u GitHub repo (grana `main`).
2. Workflow `.github/workflows/android.yml` se pokrene sam (ili ručno preko
   *Actions → Build APK → Run workflow*). On:
   - klonira GoogleFindMyTools u `app/src/main/python/GoogleFindMyTools`,
   - učini `undetected-chromedriver` import opcionalnim (na uređaju se Chrome ne
     koristi),
   - buildi `assembleDebug` i objavi APK kao artifact.
3. Preuzmi APK iz *Actions → (run) → Artifacts → findhub-guard-debug-apk* i
   instaliraj ga (dozvoli "instalaciju iz nepoznatih izvora").

### Ako build padne na Python paketu
Najčešće `cryptography` ili `pycryptodomex` — Chaquopy traži verziju koju ima u
svom repozitoriju. Otvori <https://chaquo.com/pypi-13.1/>, nađi dostupnu verziju
i pinaj je u `app/build.gradle`, npr. `install "cryptography==42.0.5"`. Po potrebi
javi mi grešku iz CI loga pa ćemo zajedno pinati.

## Korištenje

1. Otvori app → prijavi se Google računom (dva koraka u WebViewu).
2. Na karti odaberi tag, povuci marker na centar zone, postavi **radijus** i
   **interval**, pa **Spremi** (zakazuje provjeru preko WorkManagera).
3. **Provjeri sad** pokreće provjeru odmah. Kad tag izađe iz zone, dobiješ
   Android obavijest s lokacijom, udaljenošću i linkom na kartu.
4. (Opcionalno) e-mail + ntfy push: trenutno se konfiguriraju u kodu/Prefs;
   reci ako želiš i ekran s postavkama za to.

## Kako prijava radi (tehnički)

- **Korak 1 — `oauth_token`:** WebView otvori `accounts.google.com/EmbeddedSetup`;
  nakon logina čitamo `oauth_token` cookie i razmijenimo ga (`gpsoauth`) za AAS
  master token. Isto što GoogleFindMyTools radi kroz Chrome na PC-u.
- **Korak 2 — E2EE ključ:** WebView otvori Googleovu *security-domain* stranicu;
  registriramo native `window.mm` bridge (`addJavascriptInterface`), stranica
  pozove `setVaultSharedKeys(...)`, iz čega izvedemo i spremimo shared key.
  Na Androidu je WebView upravo predviđeno okruženje za taj `mm` bridge.

Tokeni i ključ spremaju se u privatni `secrets.json` aplikacije (GFMT-ova putanja
preusmjerena je na zapisivi `filesDir`).

## Pouzdanost

Android gasi pozadinske procese; za stabilno praćenje isključi optimizaciju
baterije za aplikaciju. WorkManager minimum je 15 min (uz Googleov rate-limit to
i nije usko grlo). Najpouzdanije: stari telefon koji ostaviš ukopčan.

## Struktura

```
app/src/main/python/        # Python koji se vrti u appu
  app_bridge.py             #   sve što Kotlin zove (init/login/list/run_check)
  findhub_guard/            #   geofence, store, finder, notifier (testirano)
  GoogleFindMyTools/        #   (klonira CI)
app/src/main/java/com/findhubguard/
  App.kt, LoginActivity.kt, MainActivity.kt, CheckWorker.kt, Prefs.kt
.github/workflows/android.yml
```
