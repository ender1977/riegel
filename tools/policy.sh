#!/bin/bash
# Richtlinie aufs Handy schicken oder Status abfragen.
#   tools/policy.sh set [policy/richtlinie.json]
#   tools/policy.sh apply
#   tools/policy.sh status
set -euo pipefail
cd "$(dirname "$0")/.."
R="de.familie.riegel/.CommandReceiver"

case "${1:-}" in
  set)
    f="${2:-policy/richtlinie.json}"
    python3 -m json.tool "$f" >/dev/null
    b64=$(base64 < "$f" | tr -d '\n')
    adb shell am broadcast -n "$R" -a de.familie.riegel.SET_POLICY --es policy_b64 "$b64" ;;
  wartung)
    # tools/policy.sh wartung an|aus  – Wartungsmodus auf Basis von policy/richtlinie.json
    case "${2:-}" in
      an)
        tmp=$(mktemp)
        python3 -c 'import json,sys; p=json.load(open(sys.argv[1])); p["maintenance"]=True; print(json.dumps(p))' policy/richtlinie.json > "$tmp"
        "$0" set "$tmp"; rm -f "$tmp" ;;
      aus) "$0" set policy/richtlinie.json ;;
      *) echo "Aufruf: $0 wartung an|aus"; exit 1 ;;
    esac ;;
  apply)
    adb shell am broadcast -n "$R" -a de.familie.riegel.APPLY ;;
  status)
    adb shell am broadcast -n "$R" -a de.familie.riegel.STATUS ;;
  *)
    echo "Aufruf: $0 set [datei] | apply | status"; exit 1 ;;
esac
