# FindHub Guard 1.3.1

Ispravci: ažuriranje bez brisanja, pad na Timelineu, log padova, i pouzdaniji
leash/pozadina.

## Popravljeno
- **Ažuriranje bez brisanja + postavke ostaju.** Uzrok je bio što je svaki build
  potpisivan *drugim* ključem, pa je Android odbijao update. Sada se potpisuje
  **fiksnim ključem**, pa budući updateovi idu preko stare verzije i čuvaju
  postavke.
  > ⚠️ **Jednokratno:** baš ovu verziju (1.3.1) moraš još jednom instalirati
  > **nakon brisanja stare** (prelazak sa starog na fiksni ključ). Od 1.3.1
  > nadalje sve ide preko, bez brisanja.
- **Timeline više ne ruši aplikaciju.** Uzrok: zumiranje karte prije nego je
  iscrtana. Sada je sigurno (zumira tek kad je karta spremna, uz zaštitu).
- **Leash sada radi u pozadini.** Dodao sam jasan prekidač **„Praćenje:
  UKLJUČENO/ISKLJUČENO"** i app sam pokreće praćenje pri otvaranju ako je bilo
  uključeno. Leash/geofence provjere idu kroz foreground servis u pozadini.

## Novo
- **Log padova/grešaka** (u izborniku **Log**, dolje) — bilježi padove i greške
  (i Python greške iz pozadine), s gumbima **Kopiraj** i **Obriši**. Ako se nešto
  sruši, kopiraj log i pošalji.

## Xiaomi/MIUI — bitno za pozadinu
Osim „bez ograničenja" baterije i zaključavanja aplikacije, na MIUI uključi i
**Autostart** za FindHub Guard (Postavke → Aplikacije → Dozvole → Autostart).
Bez toga MIUI ubija servis kad zatvoriš app. Provjeri da je prekidač
**„Praćenje: UKLJUČENO"** i da vidiš trajnu obavijest „praćenje aktivno".

## Instalacija (ovaj put)
1. **Obriši** staru verziju s mobitela (jednokratno, zbog promjene ključa).
2. U **Releases** preuzmi `FindHubGuard-v1.3.1.apk` (Latest) i instaliraj.
Od sljedeće verzije: samo instaliraš preko, bez brisanja.
