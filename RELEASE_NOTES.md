# FindHub Guard 1.2.1

Ispravci pouzdanosti geofencinga + leash alarm + engleski jezik.

## Popravljeno
- **Geofence alarm sada stvarno okida.** Prije je javljao samo na *prijelaz*
  (iznutra→van), pa ako je uređaj bio **već vani** kad si postavio zonu, nikad
  se nije oglasio. Sada je logika **stanje-bazirana**: ako je vani iz safe-zone
  (ili u no-go zoni), alarmira odmah, i ponavlja po cooldownu.
- **„Provjeri sad" i „Live" sada rade PUNU provjeru** (geofence + log), ne samo
  prikaz lokacije. Zato se i alarm i log napokon pune i ručno, ne samo iz
  pozadinskog radnika.
- **Log se puni pri svakoj provjeri** (ručnoj, Live i automatskoj).

## Novo
- **Leash alarm** — uključi po trackeru (Postavke): alarm kad je uređaj dalje od
  zadanih X m od **tvog telefona** (računa se iz lokacije telefona i zadnje
  mrežne lokacije uređaja). Traži dopuštenje za lokaciju.
- **Engleski jezik + prebacivanje jezika** (🌐 gore desno): Hrvatski / English,
  cijela aplikacija prevedena.

## Napomena o pozadinskom radu (bitno!)
Da automatski geofence radi i kad ne gledaš app, **isključi optimizaciju baterije**
za FindHub Guard (Postavke Androida → Aplikacije → FindHub Guard → Baterija →
Bez ograničenja). Android inače gasi pozadinske provjere. Uz Googleovo
ograničenje osvježavanja (~nekoliko sati po tagu), provjere nisu trenutne.

## I dalje nije moguće
„Mark as lost" i pravo UWB navođenje strelicama (hardverski zahtjev).

## Instalacija
Preuzmi `FindHubGuard-v1.2.1.apk`, dopusti nepoznate izvore, instaliraj preko stare.
