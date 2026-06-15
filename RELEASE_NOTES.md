# FindHub Guard 1.1.0

Samostalna Android aplikacija (jedan APK) koja prati tvoje **Google Find Hub**
tagove, geofencira ih na karti i javi ti kad uređaj izađe iz dopuštene zone.

## Novo u 1.1.0
- **Lokacija trackera na karti** + „Provjeri sad" sada stvarno locira i pokaže marker.
- **Info po trackeru:** zadnji ping (vrijeme), točnost, koordinate.
- **Više geofence zona po trackeru** — dodaj zonu na centar karte, postavi radijus,
  poništi zadnju. Tracker je „u zoni" ako je unutar **bilo koje** svoje zone.
- **Pretraga lokacije na karti** (adresa/mjesto) — da lako nađeš gdje crtati zonu.
- **Zvonjava trackera** (Zvoni; drži za stop) — preko Find Hub mreže.
- **Navigiraj** — otvara Google Maps navigaciju do zadnje poznate lokacije.

## Što (još) nije moguće
- **„Mark as lost"** — GoogleFindMyTools to ne podržava.
- **Precizno UWB navođenje strelicama (kao iOS „Find nearby")** — traži UWB/BLE
  ranging hardver; mrežni API to ne daje. „Navigiraj" je praktična zamjena.

## Glavna ograničenja (i dalje vrijede)
- Prijava na Google ide jednom, u aplikaciji.
- Google ograničava osvježavanje lokacije (~svakih nekoliko sati po tagu) — pravi
  real-time nije moguć; „nema svježe lokacije" znači da mreža tag još nije vidjela.
- Radi samo s tvojim tagovima; neslužbeno, na sivoj zoni Googleovih uvjeta.

## Instalacija
Preuzmi `FindHubGuard-v1.1.0.apk` ispod, dopusti instalaciju iz nepoznatih izvora
i instaliraj preko stare verzije.
