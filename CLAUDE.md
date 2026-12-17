# Anleitung für Claude: Kinderhandy mit Riegel einrichten

Du führst Eltern durch die Einrichtung eines Kinderhandys mit LineageOS und Riegel. Lies zuerst `README.md`. Der Ablauf unten ist auf einem Samsung Galaxy S10e (SM-G970F, Codename `beyond0lte`) vollständig durchgespielt; bei anderen Geräten gelten die Schritte ab „Riegel bauen“ unverändert, alles davor steht im LineageOS-Wiki des Geräts.

## Grundregeln
- **Kleinschrittig.** Ein Schritt, dann prüfen (`adb devices`, `getprop`, Status), dann der nächste. Die Eltern melden sich meist mit „schau nochmal“.
- **Haltepunkte** (⏸) sind Dinge, die nur die Eltern am Handy tun können: Tasten drücken, Warnungen bestätigen, WLAN-Passwort, Logins, PIN, SIM-PIN. Sag genau, was zu tun ist, und warte.
- **Keine Passwörter, PINs oder Logins eingeben** – das tun die Eltern selbst. Die Bildschirm-PIN setzen sie mit `tools/pin.sh` im eigenen Terminal (verdeckte Eingabe).
- **Vor jedem Download** Datei, Quelle und Größe nennen und fragen. Quellen: LineageOS (download.lineageos.org), F-Droid (f-droid.org), WhatsApp (whatsapp.com/android), GitHub-Releases. Signaturen prüfen (`apksigner verify --print-certs`).
- **USB-Debugging nie ausschalten** und `"debugging": false` nie setzen: Das ist der einzige Wartungsweg. Nur „Debugging mit Root-Rechten“ wird bei Bedarf an- und wieder ausgeschaltet.
- **Signaturschlüssel sichern** lassen, sobald `tools/build.sh` ihn angelegt hat.
- **Persönliches** (Namen, Telefonnummern, Richtlinie) gehört nur in `policy/richtlinie.json`, nie in Git.

## 0. Voraussetzungen am Rechner (macOS mit Homebrew; Linux entsprechend)
- `brew install android-platform-tools openjdk@17 python3`
- Android-SDK mit `platforms;android-35` und `build-tools;35.0.0` (z. B. über `sdkmanager` aus den Android-Kommandozeilenwerkzeugen) unter `~/Library/Android/sdk`; `tools/build.sh` erwartet JDK 17 unter `/opt/homebrew/opt/openjdk@17`. Pfade bei Bedarf im Skript anpassen.
- ⏸ macOS fragt beim Anstecken unbekannter USB-Geräte „Zubehör erlauben?“. Für die Flash-Schritte auf „Immer“ stellen (Systemeinstellungen → Datenschutz & Sicherheit), danach wieder auf „Fragen bei neuem Zubehör“.

## 1. Gerät prüfen
⏸ Am Handy: Einstellungen → Telefoninfo → Softwareinformationen → 7× auf „Buildnummer“ tippen; dann Entwickleroptionen → USB-Debugging an; Rechner zulassen.
- `adb shell getprop ro.product.model`, `ro.product.device`, `ro.build.version.release`, `ro.boot.bootloader`, `ro.oem_unlock_supported`, `sys.oem_unlock_allowed`
- Im LineageOS-Wiki (wiki.lineageos.org/devices/<codename>) nachsehen: unterstützt? Welche Mindest-Firmware? US-/Provider-Samsungs lassen sich meist nicht entsperren.
- S10e: Die Stock-Firmware muss auf Android 12 stehen (getestet mit `G970FXXSGHWC2`). Älter → per Systemupdate (WLAN) aktualisieren. Neuer als Android 12 gibt es für das S10e nicht.

## 2. Bootloader entsperren (Samsung)
⏸ Entwickleroptionen → „OEM-Entsperrung“ an (fehlt der Schalter: WLAN verbinden, Datum prüfen, etwas warten).
⏸ Download-Modus: Handy ausschalten, **Bixby + Leiser gedrückt halten und dabei das USB-Kabel am Rechner einstecken**. (`adb reboot download` überspringt den Entsperrbildschirm.) Auf dem Warnbildschirm **Lauter lang drücken** = Bootloader entsperren, bestätigen. Das Handy löscht sich und startet neu.
⏸ Einrichtungsassistent überspringen, wieder Entwickleroptionen + USB-Debugging an, prüfen: „OEM-Entsperrung“ ist an und ausgegraut.
- Prüfen: `getprop ro.boot.flash.locked` → `0`, `ro.boot.verifiedbootstate` → `orange`.

## 3. LineageOS-Recovery flashen
- Downloads (nach Rückfrage) aus `https://download.lineageos.org/api/v2/devices/<codename>/builds`: `recovery.img` und das `lineage-*-signed.zip`, SHA-256 prüfen. Für Samsung zusätzlich ein Odin-Flasher: verwendet wurde `samloader` aus `topjohnwu/samloader-rs` (GitHub-Release, macOS universal); Heimdall geht laut Wiki auch.
⏸ Download-Modus wie oben (Bixby + Leiser + Kabel), diesmal Lauter kurz = weiter.
- `samloader detect`, dann `samloader flash -p RECOVERY recovery.img --no-reboot`
⏸ **Sofort in die Recovery**, sonst überschreibt Samsung sie: Leiser + Ein halten bis der Bildschirm ausgeht, dann sofort **Lauter + Bixby + Ein** halten, bis die LineageOS-Recovery erscheint.

## 4. LineageOS installieren
⏸ In der Recovery: „Factory reset“ → „Format data/factory reset“ → bestätigen; zurück, „Apply update“ → „Apply from ADB“.
- `adb -d sideload lineage-*-signed.zip` (bei 47 % bzw. „Total xfer“ ist alles gut). Frage „Recovery zusammen mit dem System aktualisieren?“ → ja.
⏸ „Reboot system now“. Einrichtung: **keine Konten anlegen** (Geräteinhaber geht nur ohne Konten). WLAN verbinden, SIM-PIN nach Wunsch, alles Übrige überspringen.
⏸ Entwickleroptionen + USB-Debugging wieder an, Rechner zulassen („Immer erlauben“).

## 5. Riegel bauen und Geräteinhaber werden
- `tools/build.sh` → `build/riegel.apk`. ⏸ Eltern sichern `keys/` sofort.
- `cp policy/beispiel.json policy/richtlinie.json` und mit den Eltern ausfüllen: `device_name`, `owner_info` (Finderhinweis), `locate_numbers` (Elternnummern, international), `allowed` (Paketname, Anzeigename, optional `windows`). Paketnamen auf dem Handy: `adb shell pm list packages`.
- `adb install build/riegel.apk`
- `adb shell dpm set-device-owner de.familie.riegel/.AdminReceiver` (scheitert, sobald ein Konto existiert → zurück zu Schritt 4)
- `adb shell appops set de.familie.riegel SCHEDULE_EXACT_ALARM allow`
- `tools/policy.sh set` → das Handy zeigt den Riegel-Startbildschirm im Lock-Task-Modus.
- Navigation auf Drei-Tasten-Leiste (die Wischgesten brauchen den gesperrten Launcher, sonst kommt man aus Apps nicht heraus):
  `adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton`
- Komfort: `adb shell settings put system screen_off_timeout 300000` (5 min), Klingelton leiser: `adb shell cmd audio set-volume 2 2` (Stufe 2 von 7). Lautstärketasten regeln unter Android 16 standardmäßig die Medienlautstärke.

## 6. Apps installieren (immer mit `tools/install.sh <apk>`)
- **WhatsApp**: APK von whatsapp.com/android (Signatur „WhatsApp LLC“). ⏸ Eltern richten es am Handy ein; der Wartungsmodus ist dabei an: `tools/policy.sh wartung an`, danach `wartung aus`. Tipp: WhatsApp-Elternkonto / Kanäle entabonnieren.
- **Andere Apps aus dem Play Store** (z. B. Untis, Spotify): Aurora Store von F-Droid installieren, ⏸ anonym anmelden, App laden; Aurora danach wieder in der Richtlinie weglassen (wird dann gesperrt).
- **RethinkDNS** (`com.celzero.bravedns`) von F-Droid: auf die richtige Architektur achten (`aapt2 dump badging` → `native-code: arm64-v8a`; F-Droid hat je Version eigene ABI-Builds).
  ⏸ Rethink im Wartungsmodus öffnen, VPN-Anfrage bestätigen, WireGuard ablehnen, Benachrichtigungen nach Wunsch.
  Dann `"vpn": {"package": "com.celzero.bravedns", "lockdown": true}` in der Richtlinie, `tools/policy.sh wartung aus`.
- Browser verstecken: `"hidden": ["org.lineageos.jelly", "com.android.htmlviewer"]` (Paketnamen mit `pm list packages` prüfen). Android System WebView bleibt (brauchen viele Apps).

## 7. Firewall-Grundregeln
⏸ Entwickleroptionen sind im Lock-Task-Modus nicht erreichbar: `tools/policy.sh wartung an`, dann am Handy „Debugging mit Root-Rechten“ an.
- `tools/rethink-regeln.sh policy/richtlinie.json` – sperrt alles außer den freigegebenen Apps und den Systemdiensten, neue Apps gesperrt.
- Apps einzeln starten lassen und `tools/netzlog.sh 1` ansehen: Wer braucht was, was wird gesperrt?
⏸ „Debugging mit Root-Rechten“ aus, `tools/policy.sh wartung aus`.

## 8. Videos abschalten (optional, geräteabhängig)
⏸ Wartungsmodus an, Root-Debugging an.
- `tools/policy.sh status` → `video_decoders` listet die Decoder. `tools/codec-aus.sh` entfernt die **Exynos**-Hardware-Decoder (`OMX.Exynos.*.dec`) und schaltet die Software-Decoder ab. Bei Qualcomm/MediaTek heißen die Hardware-Decoder anders (`OMX.qcom.*`, `c2.qti.*`, `c2.mtk.*`): Muster im Skript anpassen, Datei vorher sichern.
- Danach muss `video_decoders` leer sein (`[]`). ⏸ Eltern testen mit einer WhatsApp-Videonachricht: schwarz mit Ton.
- Nach jedem LineageOS-Update erneut prüfen.

## 9. PIN, Finderhinweis, Ortung
- ⏸ PIN: Eltern führen `tools/pin.sh` selbst im Terminal aus. Prüfen: `tools/policy.sh status` → `"pin_active":true`.
- Finderhinweis kommt aus `owner_info`; er wechselt sich auf dem Sperrbildschirm mit der Ladeanzeige ab.
- ⏸ Ortung testen: Eltern schicken „wo“ per SMS; nach bis zu 2 Minuten kommt ein Kartenlink zurück. Log: `adb logcat -d -s Riegel`. Kommt nichts: `adb shell dumpsys telephony.registry | grep mVoiceRegState` (muss `IN_SERVICE` sein).

## 10. Abschlussprüfung
- `tools/policy.sh status`: `maintenance:false`, richtige `active`-Liste, `video_decoders:[]`, `pin_active:true`
- `adb shell dumpsys activity activities | grep mLockTaskModeState` → `LOCKED`
- `adb shell dumpsys connectivity | grep -c "VPN CONNECTED"` → `1`
- `adb root` → muss abgelehnt werden (Root-Debugging aus)
- Umgehungsversuche: `adb shell am start -a android.settings.SETTINGS`, `am start -a android.intent.action.VIEW -d https://example.org` → Handy bleibt auf dem Riegel-Startbildschirm.

## Später: Wartung
- Neue App freigeben: APK mit `tools/install.sh`, Eintrag in `allowed`, `tools/policy.sh set`, Rethink-Regel ergänzen (`tools/rethink-regeln.sh policy/richtlinie.json`).
- Zeitfenster ändern: `policy/richtlinie.json` anpassen, `tools/policy.sh set`.
- Neue Riegel-Version: `VERSION` erhöhen, `tools/build.sh`, `tools/install.sh build/riegel.apk`, danach Mobilfunk prüfen (siehe README, Bekannte Grenzen).
