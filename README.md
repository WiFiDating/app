# WiFiDating

Offline-Dating für Menschen in der Nähe. Android, Bluetooth LE.

## Prinzipien

- **Kein Internet.** Die App hat keine `INTERNET`-Berechtigung.
- **Kein Standort.** Bluetooth wird mit `neverForLocation` genutzt.
- **Nichts auf der Platte.** Chats und Sitzung leben nur im Arbeitsspeicher.
- **Keine Backups.** `allowBackup=false`, Extraktionsregeln schließen alles aus.
- **Keine Screenshots** im Release-Build (`FLAG_SECURE`).
- Große Schrift: alle Texte mindestens 22 sp.

## Stand

Gerüst mit drei Bildschirmen (Start, Radar, Chat) plus Rechtliches.
Bluetooth, Verschlüsselung und das "Ich bin's"-Profil im Keystore folgen.
Im Debug-Build erscheint eine Demo-Person, damit der Ablauf sichtbar ist.

## Bauen

GitHub Actions baut bei jedem Push die APK (Artifact `WiFiDating-apk`).
Ein Release mit Tag `v0.1.0` hängt die APK zusätzlich an das Release an:

`https://github.com/WiFiDating/app/releases/latest/download/WiFiDating.apk`

## Lizenz

Noch festzulegen.
