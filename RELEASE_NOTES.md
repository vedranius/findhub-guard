# FindHub Guard 1.3.5

„Check now" brži i pouzdaniji, notifikacije otvaraju lokaciju na karti, i Timeline
sada ima popis svih provjera s vremenom i točnom lokacijom.

## Popravljeno
- **„Check now" više ne „visi".** Prije je pozadinski servis držao zaključan cijeli
  ciklus (do minutu+), pa je ručna provjera čekala iza njega i činilo se da ništa
  ne radi. Sada se zaključava **samo pojedinačni poziv** Googleu, pa se ručna
  provjera ubaci između — odmah reagira. Timeout po lociranju smanjen na 30 s.
- **Klik na notifikaciju sada otvara lokaciju na karti** (Google Maps), umjesto
  da samo otvori app i izgubi link. Svaka notifikacija vodi na **svoju** lokaciju.

## Novo
- **Timeline — popis svih provjera ispod karte.** Za odabrani tracker i razdoblje
  vidiš listu: **vrijeme svake provjere + točna lokacija**. 
  - **Dodir reda** → prikaže tu točku na karti (zumira i označi).
  - **Dugi pritisak na red** → kopira koordinate (lat, lon) u međuspremnik.
  Tako je jasno kada je tracker gdje bio. (Prikazuje se zadnjih 200 provjera; linija
  na karti i dalje crta cijelo razdoblje.)

## Napomena
Svježina lokacije i dalje ovisi o Googleovom rate-limitu (~par sati po tagu); kad
nema svježeg fixa, koristi se zadnja poznata lokacija.

## Instalacija
Preko prethodne, bez brisanja. `FindHubGuard-v1.3.5.apk` iz Releases (Latest).
