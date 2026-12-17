#!/bin/bash
# Netzprotokoll von RethinkDNS zusammenfassen (braucht "Debugging mit Root-Rechten").
#   tools/netzlog.sh [tage]   – Standard: 7 Tage
set -euo pipefail
DAYS="${1:-7}"
DB=/data/data/com.celzero.bravedns/databases/rethink_logs.db

adb root >/dev/null 2>&1 || true
adb wait-for-device
SINCE="(strftime('%s','now')-$DAYS*86400)*1000"

echo "== Verbindungen der letzten $DAYS Tage (App | gesperrt | Regel | Anzahl | Ziel)"
adb shell "sqlite3 -separator ' | ' $DB \"select appName, case isBlocked when 1 then 'GESPERRT' else 'erlaubt' end, blockedByRule, count(*), coalesce(nullif(dnsQuery,''), ipAddress) as ziel from ConnectionTracker where timeStamp > $SINCE group by 1,2,3,5 order by isBlocked desc, count(*) desc limit 200\""
echo
echo "== DNS-Anfragen (App | gesperrt | Anzahl | Domain)"
adb shell "sqlite3 -separator ' | ' $DB \"select appName, case isBlocked when 1 then 'GESPERRT' else 'erlaubt' end, count(*), queryStr from DnsLogs where time > $SINCE group by 1,2,4 order by isBlocked desc, count(*) desc limit 200\"" 2>/dev/null || echo "(DNS-Protokoll nicht lesbar)"
