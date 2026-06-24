# FindHub Guard 1.3.4

Veliki popravak stabilnosti pozadinskog praćenja + pad „check now" + prikaz verzije.

## Glavni uzrok (riješeno)
Tri stvari su istovremeno gađale isti Google-FindMy modul: foreground servis,
WorkManager backup i ručni „check now"/Timeline. Paralelni pozivi su **korumpirali
interno stanje** (greške u logu: `FcmReceiver has no attribute credentials`,
`KeyError 'Auth'`, `fromhex argument must be str, not None`). To je uzrokovalo da
praćenje „odjednom stane", da „check now" povremeno ne radi dok ne uđeš/izađeš iz
appa, i vjerojatno nasumično ponašanje (uklj. zvonjenje — ring se nigdje ne poziva
automatski u kodu, pa je najizgledniji uzrok bila baš ta korupcija zahtjeva).

**Popravak:** sve mrežne/GFMT operacije sada idu kroz **jedan zaključani red** —
nikad dvije odjednom. Backup radnik k tome **preskače** ako je servis upravo
provjerio (nema dvostrukih ciklusa).

## Ostalo popravljeno
- **„Check now" više ne ruši app.** Pad je bio u iscrtavanju markera na karti kad
  je ekran u prijelazu; sad je zaštićeno.
- **Praćenje otporno na nestanak mreže.** Ako Google trenutno nije dostupan
  (čest „Network is unreachable" u logu), ciklus se više **ne prekida** — geofence
  i leash se evaluiraju na **zadnjoj poznatoj lokaciji**, pa alarmi i dalje rade.
- **Verzija aplikacije je sad vidljiva** — na dnu glavnog ekrana i u ekranu Log
  (i automatski je uključena u kopirani log kad mi šalješ greške).

## Iskreno o preostalom
- **Kasne/nasumične notifikacije:** svjež fix ovisi o Googleovom rate-limitu
  (~par sati po tagu). Kad svjež fix nije dostupan, koristi se zadnja poznata
  lokacija — pa „izlazak iz zone" zna doći s odgodom. To je ograničenje Googleove
  mreže, ne bug.
- **Ako se zvonjenje opet pojavi** nakon ove verzije, otvori Log → Kopiraj odmah
  i pošalji s točnim vremenom — pošto je sad sve serijalizirano, log će pokazati
  što je prethodilo.

## Instalacija
Instalira se **preko prethodne verzije** bez brisanja. Skini
`FindHubGuard-v1.3.4.apk` iz Releases (Latest).
