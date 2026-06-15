# FindHub Guard 1.3.0

Frekvencija alarma po trackeru, provjera do 1 minute, Timeline kretanja, i
direktan APK u Releasesima.

## Novo
- **Frekvencija ponovnog alarma po trackeru** (Postavke → „Učestalost ponovnog
  alarma"): dok je uređaj vani iz zone, app ponavlja obavijest svakih N minuta
  (zadano 30). Tako te ne mine ako prvu propustiš.
- **Provjera do 1 minute** — minimalni interval više nije 15 min. Provjera sad
  radi preko **foreground servisa** (trajna obavijest „praćenje aktivno"), pa je
  i puno pouzdanija u pozadini. Servis se sam vrati nakon reboota.
- **Timeline** (novi izbornik) — za odabrani tracker prikaže **liniju kretanja**
  na karti za razdoblje: Danas, Jučer, Prekjučer, Zadnjih 7/30 dana, Sve.
  Aplikacija sad **stalno bilježi sva pomicanja** svih trackera (svaka provjera =
  točka u tragu).
- **Direktan APK** — u **Releases** se objavljuje gotov `.apk` (označen kao
  Latest), bez zipanja. Instaliraš ga izravno (vidi dolje).

## Kako instalirati (bez zipova)
Idi na **Releases** repoa → zadnje izdanje → preuzmi **`FindHubGuard-v1.3.0.apk`**
(to je gotov APK, ne zip) → instaliraj. *(Zip na „Actions" stranici je GitHubov
artifact koji se uvijek zipa — koristi Releases.)*

## Bitno za pozadinski rad
Foreground servis je puno pouzdaniji, ali za stalan rad i dalje **isključi
optimizaciju baterije** za aplikaciju. Googleov rate-limit (~par sati po tagu)
i dalje ograničava koliko su svježe lokacije — kratki interval ne znači uvijek
svježiju lokaciju.

## I dalje nije moguće
„Mark as lost" i pravo UWB navođenje strelicama.

## Instalacija
Preuzmi `FindHubGuard-v1.3.0.apk` iz Releases (Latest) i instaliraj preko stare.
