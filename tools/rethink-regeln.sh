#!/bin/bash
# Grundregeln für RethinkDNS setzen: alle Apps gesperrt außer den Apps aus der Richtlinie
# (allowed) und den Systemdiensten; neu installierte Apps sind gesperrt.
# Braucht „Debugging mit Root-Rechten“ (Entwickleroptionen) und den Wartungsmodus.
#   tools/rethink-regeln.sh [richtlinie.json] [weitere.paket ...]
# Zusätzliche Pakete (z. B. Musik-App, die nicht im Startbildschirm steht) einfach anhängen.
set -euo pipefail
cd "$(dirname "$0")/.."
POLICY="${1:-policy/richtlinie.json}"; shift || true
D=/data/data/com.celzero.bravedns/databases/bravedns.db
P=/data/data/com.celzero.bravedns/shared_prefs/com.celzero.bravedns_preferences.xml
# Systemdienste: 0 root, 1000 system, 1001 Telefonie/SMS, 1051 DNS-Auflöser, 1073 Netzwerk-Stack
SYS_UIDS="0,1000,1001,1051,1073"

pkgs=$(python3 -c 'import json,sys; print(",".join("\x27%s\x27" % a["package"] for a in json.load(open(sys.argv[1]))["allowed"]))' "$POLICY")
for extra in "$@"; do pkgs="$pkgs,'$extra'"; done

adb root >/dev/null; sleep 2; adb wait-for-device
adb shell id | grep -q 'uid=0' || { echo "Kein Root: „Debugging mit Root-Rechten“ einschalten."; exit 1; }
adb shell am force-stop com.celzero.bravedns; sleep 2
adb shell "sqlite3 $D \"update AppInfo set firewallStatus=5, connectionStatus=0 where packageName!='com.celzero.bravedns'; update AppInfo set firewallStatus=5, connectionStatus=3 where packageName in ($pkgs) or uid in ($SYS_UIDS);\""
adb shell "grep -q block_new_app $P || sed -i 's#</map>#    <boolean name=\"block_new_app\" value=\"true\" />\n</map>#' $P"
echo "== Erlaubt:"
adb shell "sqlite3 $D \"select uid, packageName from AppInfo where connectionStatus=3 order by uid\""
echo "== Gesperrt: $(adb shell "sqlite3 $D 'select count(*) from AppInfo where connectionStatus=0'") Einträge"
adb unroot >/dev/null 2>&1 || true
tools/policy.sh apply >/dev/null   # startet das Zwangs-VPN neu
