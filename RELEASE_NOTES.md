# FindHub Guard 1.3.6

Kritičan popravak (novi tracker više ne ruši app) + crtanje geofencea prstom,
udaljenost po trackeru i ekran računa.

## Popravljeno (kritično)
- **Dodavanje novog trackera više ne ruši aplikaciju.** Prije bi jedan novi /
  još-neprovisioniran uređaj srušio parsiranje cijelog popisa, pa se **nijedan**
  tracker ne bi vidio i app bi se „zaglavio". Sada se popis čita otporno —
  problematičan uređaj se preskoči, ostali rade normalno.

## Novo
- **Crtanje geofencea prstom (poligon).** Više nisi ograničen na krug:
  - **Dugi pritisak** na „Dodaj zonu" → uđeš u crtanje.
  - **Dodiruj kartu** da slažeš točke područja.
  - Gumb pokazuje „Gotovo (N)"; pritisni ga → odabereš naziv i safe/no-go → spremi.
  - (Dugi pritisak za odustajanje.) Radi uz postojeće kružne zone.
- **Udaljenost trackera od tebe.** U ekranu **Log** (pregled) i kod „Provjeri sad"
  prikazuje se udaljenost trackera od tvog mobitela (m, ili km ako je >1000 m).
- **Ekran računa (👤).** Vidiš prijavljeni Google račun (email), status prijave,
  broj trackera i verziju aplikacije, uz gumb za ponovnu prijavu.

## O bateriji (iskreno)
Googleova Find My Device mreža **ne otkriva razinu baterije** taga kroz ovaj
(neslužbeni) put — samo lokaciju. Zato bateriju ne mogu prikazati bez službene
Find Hub aplikacije; u Logu stoji i napomena o tome.

## Instalacija
Preko prethodne, bez brisanja. `FindHubGuard-v1.3.6.apk` iz Releases (Latest).
