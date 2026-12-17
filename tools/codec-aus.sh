#!/bin/bash
# Schaltet alle Video-Decoder ab (Videonachrichten bleiben schwarz, Ton läuft).
# Nötig nach einem LineageOS-Update, wenn "tools/policy.sh status" wieder video_decoders meldet.
# Voraussetzung: Wartungsmodus an, "Debugging mit Root-Rechten" an.
set -euo pipefail
cd "$(dirname "$0")/.."
TMP=$(mktemp -d)

adb root >/dev/null; sleep 3; adb wait-for-device
if ! adb remount 2>&1 | grep -q "Remount succeeded"; then
  echo "Remount nicht möglich"; exit 1
fi
if adb remount 2>&1 | grep -q "reboot"; then
  echo "Overlay erst nach Neustart aktiv: Neustart, danach Skript erneut starten"; adb reboot; exit 0
fi

adb pull /vendor/etc/media_codecs.xml "$TMP/orig.xml" >/dev/null
python3 - "$TMP/orig.xml" "$TMP/new.xml" <<'EOF'
import re, sys
x = open(sys.argv[1]).read()
if "Riegel: Video-Decoder abgeschaltet" in x:
    print("Datei ist bereits angepasst"); open(sys.argv[2], "w").write(x); sys.exit()
x, n = re.subn(r'\n\s*<MediaCodec name="OMX\.Exynos\.[^"]*\.dec[^"]*"[^>]*>.*?</MediaCodec>', '', x, flags=re.S)
names = ["c2.android.mpeg4.decoder", "c2.android.h263.decoder", "c2.android.avc.decoder",
         "c2.android.hevc.decoder", "c2.android.vp8.decoder", "c2.android.vp9.decoder",
         "c2.android.av1-dav1d.decoder", "c2.android.av1.decoder", "c2.android.mpeg2.decoder",
         "c2.android.apv.decoder"]
add = "\n        <!-- Riegel: Video-Decoder abgeschaltet -->\n" + "".join(
    f'        <MediaCodec name="{nm}" update="true" enabled="false" />\n' for nm in names)
x = x.replace("<Decoders>", "<Decoders>" + add, 1)
open(sys.argv[2], "w").write(x)
print(f"Hardware-Decoder entfernt: {n}, Software-Decoder abgeschaltet: {len(names)}")
EOF
xmllint --noout "$TMP/new.xml"
adb push "$TMP/new.xml" /vendor/etc/media_codecs.xml >/dev/null
adb shell chmod 644 /vendor/etc/media_codecs.xml
rm -rf "$TMP"
adb reboot
adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 3; done
sleep 10
tools/policy.sh status | grep -oE '"video_decoders":\[[^]]*\]'
echo "Erwartet: \"video_decoders\":[]"
