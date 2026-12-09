# WiFiDating – App

Native Android-App (Wi-Fi Direct, Handy zu Handy, lokal). Konzept und Plan: siehe Projekt-Daten (Workplan) und die Simulation unter `wifidating.github.io/labor/`.

## Stand

Die alte Version (Bluetooth-LE-Gerüst mit Demo-Daten) ist entfernt. Sie passte nicht mehr zum Konzept (feste Zonen, Wi-Fi Direct, Standort für die Zonenerkennung). Sie bleibt in der Git-Historie (Commit ac6a5f9).

Als Nächstes: Messapp für Reichweite, Akku und Hintergrundbetrieb (Phase 2), danach M1 (Projektgerüst).

## Messapp (Phase 2)

`app/` enthält die Mess-App "WiFiDating Messlabor". Sie protokolliert lokal (JSON-Zeilen, Export per Teilen):
Akku, Systemzustand (Doze, Sparmodus, Standby-Bucket), Wi-Fi-Direct-Peers samt Gerätekennung, BLE-Signalstärke, Zeitlücken im Takt und auf Wunsch Verbindungszeit, Latenz und Durchsatz.
Bauen: Actions → "Messlabor APK" (Artefakt oder Release).
