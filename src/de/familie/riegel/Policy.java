package de.familie.riegel;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

/**
 * Richtlinie, wie sie als JSON vom Mac (später vom Server) kommt.
 *
 * {
 *   "maintenance": false,          // true = alle Sperren aufgehoben (Wartung durch Eltern)
 *   "debugging": true,             // adb erlauben; ohne "policy_url" immer true (Aussperrschutz)
 *   "camera": false,
 *   "notifications": true,         // Benachrichtigungen in der Statusleiste zeigen
 *   "device_name": "Handy von …",  // Absender in der Ortungs-SMS
 *   "owner_info": "Handy von …",   // Finderhinweis auf dem Sperrbildschirm
 *   "locate_numbers": ["+49171…"], // dürfen per SMS „wo“/„laut“ orten
 *   "vpn": {"package": "com.celzero.bravedns", "lockdown": true},   // oder null
 *   "hidden": ["org.lineageos.jelly"],   // dauerhaft unsichtbar, auch im Wartungsmodus
 *   "allowed": [
 *     {"package": "com.whatsapp", "label": "WhatsApp"},
 *     {"package": "x.spiel", "label": "Spiel",
 *      "windows": [{"days": "mo,di,mi,do,fr", "from": "17:00", "to": "17:30"}]}
 *   ]
 * }
 */
final class Policy {

    static final class Window {
        final EnumSet<DayOfWeek> days;
        final LocalTime from;
        final LocalTime to;

        Window(EnumSet<DayOfWeek> days, LocalTime from, LocalTime to) {
            this.days = days;
            this.from = from;
            this.to = to;
        }
    }

    static final class App {
        final String pkg;
        final String label;
        final List<Window> windows; // leer = immer erlaubt

        App(String pkg, String label, List<Window> windows) {
            this.pkg = pkg;
            this.label = label;
            this.windows = windows;
        }

        boolean activeAt(ZonedDateTime t) {
            if (windows.isEmpty()) return true;
            for (Window w : windows) {
                if (!w.days.contains(t.getDayOfWeek())) continue;
                LocalTime now = t.toLocalTime();
                if (!now.isBefore(w.from) && now.isBefore(w.to)) return true;
            }
            return false;
        }

        /** Nächster Beginn eines Zeitfensters nach t, oder null. */
        ZonedDateTime nextStart(ZonedDateTime t) {
            ZonedDateTime best = null;
            for (int d = 0; d <= 7; d++) {
                LocalDate day = t.toLocalDate().plusDays(d);
                for (Window w : windows) {
                    if (!w.days.contains(day.getDayOfWeek())) continue;
                    ZonedDateTime s = day.atTime(w.from).atZone(t.getZone());
                    if (s.isAfter(t) && (best == null || s.isBefore(best))) best = s;
                }
            }
            return best;
        }

        /** Nächste Grenze (Beginn oder Ende) eines Zeitfensters nach t, oder null. */
        ZonedDateTime nextBoundary(ZonedDateTime t) {
            ZonedDateTime best = null;
            for (int d = 0; d <= 7; d++) {
                LocalDate day = t.toLocalDate().plusDays(d);
                for (Window w : windows) {
                    if (!w.days.contains(day.getDayOfWeek())) continue;
                    for (LocalTime lt : new LocalTime[] {w.from, w.to}) {
                        ZonedDateTime s = day.atTime(lt).atZone(t.getZone());
                        if (s.isAfter(t) && (best == null || s.isBefore(best))) best = s;
                    }
                }
            }
            return best;
        }
    }

    final boolean maintenance;
    final boolean debugging;
    final boolean camera;
    final boolean notifications;
    final String vpnPackage;
    final boolean vpnLockdown;
    final String policyUrl;
    final String ownerInfo;
    final String deviceName;
    final List<String> locateNumbers;
    final List<App> allowed;
    final List<String> hidden;

    private Policy(JSONObject o) throws JSONException {
        maintenance = o.optBoolean("maintenance", false);
        policyUrl = o.optString("policy_url", "");
        // Aussperrschutz: Solange es keinen Server-Weg gibt, bleibt adb offen.
        debugging = policyUrl.isEmpty() || o.optBoolean("debugging", true);
        camera = o.optBoolean("camera", false);
        notifications = o.optBoolean("notifications", true);
        ownerInfo = o.optString("owner_info", "");
        deviceName = o.optString("device_name", "Kinderhandy");
        locateNumbers = new ArrayList<>();
        JSONArray larr = o.optJSONArray("locate_numbers");
        if (larr != null) for (int i = 0; i < larr.length(); i++) locateNumbers.add(larr.getString(i));
        JSONObject vpn = o.optJSONObject("vpn");
        vpnPackage = vpn == null ? null : vpn.getString("package");
        vpnLockdown = vpn != null && vpn.optBoolean("lockdown", true);
        hidden = new ArrayList<>();
        JSONArray harr = o.optJSONArray("hidden");
        if (harr != null) for (int i = 0; i < harr.length(); i++) hidden.add(harr.getString(i));
        allowed = new ArrayList<>();
        JSONArray arr = o.optJSONArray("allowed");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject a = arr.getJSONObject(i);
                String pkg = a.getString("package");
                List<Window> ws = new ArrayList<>();
                JSONArray warr = a.optJSONArray("windows");
                if (warr != null) {
                    for (int j = 0; j < warr.length(); j++) {
                        JSONObject w = warr.getJSONObject(j);
                        LocalTime from = LocalTime.parse(w.getString("from"));
                        LocalTime to = LocalTime.parse(w.getString("to"));
                        if (!from.isBefore(to)) {
                            throw new JSONException("Zeitfenster " + pkg + ": from muss vor to liegen");
                        }
                        ws.add(new Window(parseDays(w.optString("days", "mo,di,mi,do,fr,sa,so")), from, to));
                    }
                }
                allowed.add(new App(pkg, a.optString("label", pkg), ws));
            }
        }
    }

    static Policy parse(String json) throws JSONException {
        return new Policy(new JSONObject(json));
    }

    /** Ausgangszustand ohne Richtlinie: alles zu, adb offen. */
    static Policy fallback() {
        try {
            return parse("{}");
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static EnumSet<DayOfWeek> parseDays(String s) throws JSONException {
        EnumSet<DayOfWeek> set = EnumSet.noneOf(DayOfWeek.class);
        for (String raw : s.split(",")) {
            String d = raw.trim().toLowerCase(Locale.ROOT);
            switch (d) {
                case "mo": set.add(DayOfWeek.MONDAY); break;
                case "di": set.add(DayOfWeek.TUESDAY); break;
                case "mi": set.add(DayOfWeek.WEDNESDAY); break;
                case "do": set.add(DayOfWeek.THURSDAY); break;
                case "fr": set.add(DayOfWeek.FRIDAY); break;
                case "sa": set.add(DayOfWeek.SATURDAY); break;
                case "so": set.add(DayOfWeek.SUNDAY); break;
                default: throw new JSONException("Unbekannter Tag: " + raw);
            }
        }
        return set;
    }
}
