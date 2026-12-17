#!/bin/bash
# APK installieren: kurz Wartungsmodus an, installieren, danach die normale Richtlinie wieder setzen.
#   tools/install.sh build/riegel.apk [weitere.apk ...]
set -euo pipefail
cd "$(dirname "$0")/.."
POLICY=policy/richtlinie.json
[ $# -ge 1 ] || { echo "Aufruf: $0 datei.apk [...]"; exit 1; }

restore() { tools/policy.sh set "$POLICY" | tail -1; }
trap restore EXIT

tmp=$(mktemp)
python3 -c 'import json,sys; p=json.load(open(sys.argv[1])); p["maintenance"]=True; print(json.dumps(p))' "$POLICY" > "$tmp"
tools/policy.sh set "$tmp" | tail -1
rm -f "$tmp"

for apk in "$@"; do
  adb install -r "$apk"
done
# Eigenes Update startet die App neu; kurz warten, bis der Empfänger wieder bereit ist.
sleep 3
