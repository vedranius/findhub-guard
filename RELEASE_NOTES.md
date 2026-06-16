# FindHub Guard 1.3.3

Popravak: kad više trackera treba okinuti u isto vrijeme, sad okidaju SVI, ne
samo jedan.

## Popravljeno
- **Više trackera istovremeno → svi okidaju.** Uzrok: u pozadini run_check locira
  trackere zaredom, a Google **rate-limita** brze uzastopne zahtjeve, pa je svjež
  fix dobivao samo prvi tracker — ostali bi ostali bez odgovora i ne bi okinuli.
  Zato je „radilo" kad su učestalosti bile različite (zahtjevi razmaknuti), a
  „pregazilo se" kad su bile iste (svi u isti čas).
- **Rješenje:** alarm više **ne ovisi** o tome je li baš taj ciklus dobio svjež
  fix. Ako svjež locate ne uspije, geofence/leash se evaluira na **zadnjoj
  poznatoj lokaciji** trackera — pa svaki tracker koji je vani okine svaku
  provjeru, neovisno o ostalima i o učestalosti.
- **Čišćenje FCM callbackova** — prije su se gomilali pri svakom lociranju
  (curenje memorije kroz vrijeme); sad se uredno uklanjaju.

## Napomena
Svjež fix i dalje ovisi o Googleovom rate-limitu (~par sati po tagu). Kad svjež
fix nije dostupan, alarm koristi zadnju poznatu lokaciju — što je upravo ono što
želiš za „uređaj je (i dalje) izvan zone". Notifikacije imaju jedinstvene ID-eve
po trackeru pa se ne pregaze.

## Instalacija
Instalira se **preko 1.3.2** bez brisanja. Skini `FindHubGuard-v1.3.3.apk` iz
Releases (Latest).
