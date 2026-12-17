# Riegel – ein Kinderhandy, das nur kann, was die Eltern freigeben

Riegel macht aus einem Android-Handy mit LineageOS (ohne Google) ein Kinderhandy, das sich nicht austricksen lässt:

- **Startbildschirm mit freigegebenen Apps**, sonst nichts: keine Einstellungen, keine Schnelleinstellungen, kein Browser, kein App-Store. Links in SMS oder Chats öffnen nichts.
- **Zeitfenster je App**, z. B. WhatsApp täglich 7–22 Uhr. Außerhalb ist die App grau mit „ab 07:00“.
- **Zwangs-VPN mit Firewall** (RethinkDNS): Nur freigegebene Apps kommen ins Netz, neue Apps sind automatisch gesperrt, ohne VPN gibt es kein Netz.
- **Kamera aus**, keine fremden WLANs, kein VPN-, Uhrzeit- oder Sprachwechsel, kein Installieren oder Deinstallieren, kein Werksreset aus dem System.
- **Videos aus** (optional): Alle Video-Decoder des Systems sind abgeschaltet; Videonachrichten bleiben schwarz, der Ton läuft.
- **Bildschirm-PIN**, die nur die Eltern ändern können.
- **Finderhinweis** auf dem Sperrbildschirm (Name, Telefonnummer).
- **Ortung per SMS**: Eine SMS „wo“ von der Elternnummer liefert einen Kartenlink zurück, „laut“ lässt das Handy zusätzlich klingeln. Ohne Server, ohne Google.

Verwaltet wird das Handy per USB-Kabel vom Mac oder Linux-Rechner der Eltern (adb): Richtlinie ändern, Apps nachinstallieren, Netzprotokoll ansehen.

## Für wen ist das?
Für Eltern, die sich ein paar Stunden Zeit nehmen und keine Angst vor dem Terminal haben – oder die sich von Claude (Claude Code) durch die Einrichtung führen lassen. **Zeig deinem Claude dieses Repo**: In [`CLAUDE.md`](CLAUDE.md) steht der komplette Ablauf mit allen Haltepunkten, an denen du selbst etwas tun musst.

## Wichtig vorab
- **Alle Daten auf dem Handy werden gelöscht.** Das Entsperren des Bootloaders kann bei Fehlern das Gerät unbrauchbar machen; bei Samsung erlischt Knox (Samsung Pay, Secure Folder) dauerhaft.
- **Nicht jedes Handy geht.** Es braucht ein Gerät, für das es LineageOS gibt und dessen Bootloader sich entsperren lässt. Ausprobiert ist alles auf einem **Samsung Galaxy S10e (SM-G970F)**; Riegel selbst läuft auf jedem LineageOS-Gerät, die Firmware- und Video-Schritte sind geräteabhängig.
- **Nur für die eigenen Kinder.** Riegel ist Geräteverwaltung mit Ortungsfunktion. Ein Handy damit heimlich zu überwachen, das jemand anderem gehört, ist nicht der Zweck und in Deutschland strafbar. Riegel versteckt sich nicht: Android zeigt „Dieses Gerät gehört deiner Organisation“, und die Ortungs-SMS sind in der SMS-App sichtbar. Sprecht mit eurem Kind darüber, was das Handy kann und warum.
- **Bootloader bleibt offen.** Wer die Tastenkombination für die Recovery kennt, kann das Handy zurücksetzen; danach ist es ungesperrt (und leer). Das merkt man.

## Aufbau
| Pfad | Inhalt |
|---|---|
| `src/`, `res/`, `AndroidManifest.xml` | App Riegel (`de.familie.riegel`), Geräteinhaber-App ohne Gradle |
| `policy/beispiel.json` | Beispielrichtlinie; die eigene liegt als `policy/richtlinie.json` (nicht in Git) |
| `tools/build.sh` | baut `build/riegel.apk`, legt beim ersten Mal den eigenen Signaturschlüssel in `keys/` an |
| `tools/policy.sh` | Richtlinie setzen, Status, Wartungsmodus an/aus |
| `tools/install.sh` | App installieren (Wartungsmodus kurz an) |
| `tools/pin.sh` | Bildschirm-PIN setzen oder entfernen (verdeckte Eingabe) |
| `tools/rethink-regeln.sh` | Firewall-Grundregeln in RethinkDNS setzen |
| `tools/netzlog.sh` | Netzprotokoll der letzten Tage zusammenfassen |
| `tools/codec-aus.sh` | Video-Decoder abschalten (getestet: Exynos/S10e) |

Richtlinienformat: Kommentar oben in `src/de/familie/riegel/Policy.java`.

## Was Riegel durchsetzt
- Lock-Task-Modus: erreichbar sind nur die freigegebenen Apps. Alle übrigen Apps mit Startsymbol sind gesperrt (suspendiert); die Einstellungen-App lässt Android nicht sperren, sie ist nur über den Lock-Task-Modus blockiert.
- Benutzer-Sperren (Liste in `Engine.RESTRICTIONS`): WLAN/Mobilfunk/VPN/Uhrzeit/Sprache/Standort konfigurieren, Werksreset aus dem System, abgesicherter Modus, Installieren/Deinstallieren, Konten, USB-Dateiübertragung, Bluetooth-Teilen u. a.
- Zeitfenster werden auf dem Handy ausgewertet; ein Wecker setzt die Richtlinie an jeder Fenstergrenze und spätestens alle 15 Minuten neu durch. Dabei startet Riegel auch ein beendetes Zwangs-VPN neu.
- Wartungsmodus (`"maintenance": true`) hebt alle Sperren auf; `"hidden"`-Apps (Browser) bleiben auch dann versteckt.
- Aussperrschutz: USB-Debugging bleibt immer erlaubt. Es darf nie ausgeschaltet werden, sonst kommt man nur noch per Werksreset an das Handy.
- Standort ist immer an, aber nur Riegel hat das Standortrecht; den freigegebenen Apps entzieht Riegel es fest (kein Live-Standort in WhatsApp).

## Signaturschlüssel
`keys/riegel.p12` und `keys/pass` entstehen beim ersten Bauen und sind nicht in Git. Ohne diesen Schlüssel lässt sich Riegel auf dem Handy nicht mehr aktualisieren, nur per Werksreset ersetzen. Sicher aufbewahren (z. B. im Passwortmanager als Datei).

## Bekannte Grenzen
- USB-Debugging ist an: An einem fremden Rechner kann man adb nur freigeben, wenn das Handy entsperrt ist; wer die PIN kennt, könnte also Befehle absetzen. Riegel-Befehle selbst nimmt nur die adb-Shell an.
- Beim Aufspielen einer neuen Riegel-Version ist das Android-System einmal abgestürzt (Fehler in Android beim Neustart des Lock-Task-Modus). Danach hatte das Handy keinen Mobilfunk mehr, bis zum Neustart. Nach `tools/install.sh` deshalb prüfen: `adb shell dumpsys telephony.registry | grep mVoiceRegState` muss `IN_SERVICE` zeigen, sonst `adb reboot`.
- Nach einem Neustart wirkt die SMS-Ortung erst nach der ersten PIN-Eingabe.
- Heimnetz-Geräte mit Multicast-Suche (Apple TV, Chromecast) sind durch das Zwangs-VPN nicht erreichbar. Spotify Connect zu Alexa geht über die Cloud und funktioniert.
- Videoanrufe in WhatsApp decodiert WhatsApp selbst; die laufen trotz abgeschalteter Decoder. Die eigene Kamera bleibt aus.
- Die Wischgesten-Navigation braucht den gesperrten Lineage-Launcher; ohne Umstellung auf die Drei-Tasten-Leiste kommt man aus Apps nicht mehr heraus (siehe `CLAUDE.md`).
