# FindHub Guard 1.4.1 — čitljivi gumbi + traženje zvukom

## Popravljeni gumbi (oba jezika)
Akcijski gumbi više se ne lome u ružne redove. Sad su **kompaktni — ikona iznad
kratke oznake** u jednom redu:
- **Provjeri sad** — glavni gumb preko cijele širine.
- **Zvoni · Navigiraj · Zvuk** u jednom redu.
- **Live · Čuvar** u drugom (stanje se vidi kvačicom ✓).
Oznake su skraćene (npr. „Praćenje: UKLJUČENO" → „Čuvar ✓"), pa ništa ne strši.

## Novo: traženje po zvuku 🔊
Novi gumb **Zvuk** otvara ekran koji **zvoni tag i sluša mikrofonom**, pa prikazuje
**veliki mjerač jačine** koji raste kako se približavaš zvuku pištanja
(**🔥 toplije / ❄️ hladnije**). Posebno korisno ako se pištanje slabo čuje.

## Iskreno o ograničenjima (da znaš što je realno)
- **Strelica smjera (kao Apple):** nije moguća — Google tagovi nemaju UWB čip.
  Zato vodimo po **jačini zvuka**, ne po smjeru.
- **BLE proximity „toplo/hladno":** Google tagovi rotiraju enkriptirani Bluetooth
  ID radi privatnosti, pa se *tvoj* tag ne može pouzdano izdvojiti iz drugih
  signala — zbog toga nije ugrađeno (mjerač zvukom je pouzdaniji put).
- **Daljinsko pojačavanje zvuka na maksimum:** API ne nudi kontrolu glasnoće —
  tag zvoni svojom fiksnom glasnoćom; ne može se promijeniti izvana.

## Ostalo
- Nova dozvola: mikrofon (samo za traženje zvukom; traži se tek kad uđeš u taj ekran).

## Instalacija
Preko prethodne, bez brisanja. `FindHubGuard-v1.4.1.apk` iz Releases (Latest).
