#!/bin/bash
# Bildschirm-PIN auf dem Handy setzen oder entfernen. Die PIN wird verdeckt abgefragt
# und landet weder in Dateien noch in der Shell-Historie.
#   tools/pin.sh          PIN setzen/ändern
#   tools/pin.sh weg      PIN entfernen
set -euo pipefail
R="de.familie.riegel/.CommandReceiver"
if [ "${1:-}" = "weg" ]; then
  pin=""
else
  read -rs -p "Neue PIN (mind. 4 Ziffern): " pin; echo
  read -rs -p "PIN wiederholen: " pin2; echo
  [ "$pin" = "$pin2" ] || { echo "PINs verschieden, nichts geändert."; exit 1; }
  [[ "$pin" =~ ^[0-9]{4,}$ ]] || { echo "Nur Ziffern, mindestens 4."; exit 1; }
fi
adb shell am broadcast -n "$R" -a de.familie.riegel.SET_PIN --es pin "'$pin'" | grep -o 'data=.*'
