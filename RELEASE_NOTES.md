# FindHub Guard 1.2.0

Samostalna Android aplikacija (jedan APK) za praćenje **Google Find Hub** tagova
s geofencingom, logom i naprednim obavijestima. Inspirirano profi pet-trackerima
(Tractive: safe/no-go zone, escape alerti, povijest, profil ljubimca).

## Novo u 1.2.0
- **Safe i No-Go zone** — zelene (sigurne, alarm na izlaz) i crvene (zabranjene,
  alarm na ulaz). Svaka zona ima **naziv**.
- **Više zona po trackeru** s popisom (vidi sve zone odabranog trackera, briši pojedinačno).
- **Alarm i na ULAZ i na IZLAZ** iz zone, po svakom trackeru zasebno.
- **Vlastiti zvuk po trackeru** — različit zvuk/alarm za ulaz i za izlaz
  (biraš iz sistemskih zvukova/alarma).
- **Uključi/isključi obavijesti** po trackeru (ulaz/izlaz zasebno).
- **Log događaja** — globalni log svih trackera: kada i iz koje zone je izašao/ušao,
  vrijeme i datum.
- **Pregled trackera** — zadnji ping (vrijeme + lokacija), zadnji ulaz/izlaz.
- **Trag lokacija na karti** (povijest zadnjih pingova).
- **Profil ljubimca** — označi tracker kao Ljubimca + vrsta (pas, mačka…).
- **Live mod** — ponavlja provjeru svakih 45 s (koliko Google dopusti).
- Zadržano: pretraga lokacije na karti, zvonjava trackera, navigacija u Maps.

## Što i dalje NIJE moguće
- „Mark as lost" (GoogleFindMyTools to ne podržava).
- Pravo UWB navođenje strelicama (treba poseban hardver/ranging) — „Navigiraj" je zamjena.

## Ograničenja (vrijede i dalje)
- Prijava na Google jednom, u aplikaciji.
- Google ograničava osvježavanje (~svakih nekoliko sati po tagu) — pa ni Live ni
  geofence nisu trenutni; „nema svježe lokacije" = mreža tag još nije vidjela.

## Instalacija
Preuzmi `FindHubGuard-v1.2.0.apk` ispod, dopusti instalaciju iz nepoznatih izvora
i instaliraj preko stare verzije.
