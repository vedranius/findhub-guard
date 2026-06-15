# FindHub Guard 1.3.2

Popravak pada Timelinea, klik na notifikaciju, i pouzdanije pozadinske provjere.

## Popravljeno
- **Timeline više ne ruši app.** Pravi uzrok (iz tvog crash-loga): ekran
  **TimelineActivity nije bio registriran u manifestu**. Sada jest. Hvala
  crash-logu što je to točno pokazao.
- **Klik na notifikaciju otvara aplikaciju.** Prije nije imala „akciju otvaranja".
- **Pozadinske provjere pouzdanije:**
  - **WorkManager backup (svakih ~15 min)** radi uz foreground servis — pa čak i
    ako MIUI ubije servis, provjere se i dalje izvršavaju.
  - **Wakelock** tijekom svake provjere (da CPU ne zaspe usred pinganja).

## Zašto su prije notifikacije dolazile tek nakon otvaranja appa
Pad na Timelineu rušio je cijeli proces (i servis s njim). Ponovno otvaranje
appa je pokretalo servis pa su provjere kretale. Sad kad Timeline ne ruši i
postoji backup radnik, provjere idu i u pozadini.

## I dalje za MIUI/Xiaomi
Uključi **Autostart** za aplikaciju + „bez ograničenja" baterije, i provjeri da je
prekidač **„Praćenje: UKLJUČENO"** te da vidiš trajnu obavijest „praćenje aktivno".
Googleov rate-limit (~par sati po tagu) i dalje ograničava svježinu lokacija.

## Instalacija
Ovo se instalira **preko 1.3.1** bez brisanja (isti ključ). Skini
`FindHubGuard-v1.3.2.apk` iz Releases (Latest).
