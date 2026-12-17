package de.familie.riegel;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.UserManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Setzt die gespeicherte Richtlinie auf dem Gerät durch. Idempotent, darf beliebig oft laufen. */
final class Engine {

    static final String TAG = "Riegel";
    static final String ACTION_TICK = "de.familie.riegel.TICK";
    private static final long SAFETY_INTERVAL_MS = 15 * 60 * 1000L;

    /** Immer gesetzte Sperren (außer im Wartungsmodus). */
    private static final String[] RESTRICTIONS = {
        UserManager.DISALLOW_CONFIG_WIFI,
        UserManager.DISALLOW_ADD_WIFI_CONFIG,
        UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS,
        UserManager.DISALLOW_CONFIG_VPN,
        UserManager.DISALLOW_CONFIG_TETHERING,
        UserManager.DISALLOW_CONFIG_PRIVATE_DNS,
        UserManager.DISALLOW_CONFIG_DATE_TIME,
        UserManager.DISALLOW_CONFIG_CREDENTIALS,
        UserManager.DISALLOW_CONFIG_LOCATION,
        UserManager.DISALLOW_CONFIG_BLUETOOTH,
        UserManager.DISALLOW_CONFIG_LOCALE,
        UserManager.DISALLOW_CONFIG_DEFAULT_APPS,
        UserManager.DISALLOW_BLUETOOTH_SHARING,
        UserManager.DISALLOW_NETWORK_RESET,
        UserManager.DISALLOW_FACTORY_RESET,
        UserManager.DISALLOW_SAFE_BOOT,
        UserManager.DISALLOW_ADD_USER,
        UserManager.DISALLOW_REMOVE_USER,
        UserManager.DISALLOW_INSTALL_APPS,
        UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY,
        UserManager.DISALLOW_UNINSTALL_APPS,
        UserManager.DISALLOW_APPS_CONTROL,
        UserManager.DISALLOW_MODIFY_ACCOUNTS,
        UserManager.DISALLOW_USB_FILE_TRANSFER,
        UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA,
        UserManager.DISALLOW_SET_WALLPAPER,
        UserManager.DISALLOW_SET_USER_ICON,
        UserManager.DISALLOW_OUTGOING_BEAM,
        UserManager.DISALLOW_PRINTING,
        UserManager.DISALLOW_DATA_ROAMING,
        UserManager.DISALLOW_GRANT_ADMIN,
    };

    private Engine() {}

    static ComponentName admin(Context c) {
        return new ComponentName(c, AdminReceiver.class);
    }

    private static final String[] SELF_PERMISSIONS = {
        android.Manifest.permission.RECEIVE_SMS,
        android.Manifest.permission.SEND_SMS,
        android.Manifest.permission.ACCESS_FINE_LOCATION,
        android.Manifest.permission.ACCESS_COARSE_LOCATION,
        android.Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        android.Manifest.permission.POST_NOTIFICATIONS,
    };

    static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences("riegel", Context.MODE_PRIVATE);
    }

    static Policy load(Context c) {
        String json = prefs(c).getString("policy", null);
        if (json == null) return Policy.fallback();
        try {
            return Policy.parse(json);
        } catch (JSONException e) {
            Log.e(TAG, "Gespeicherte Richtlinie unlesbar, nutze Ausgangszustand", e);
            return Policy.fallback();
        }
    }

    /** Prüft und speichert eine neue Richtlinie. Wirft bei Fehlern, ohne die alte zu ersetzen. */
    /**
     * Setzt die Bildschirm-PIN (leer = ohne PIN). Der Wiederherstellungs-Token wird beim
     * ersten Aufruf ohne PIN angelegt und ist dann sofort aktiv; er liegt im Gerätespeicher,
     * damit die PIN auch vor dem ersten Entsperren nach einem Neustart gesetzt werden kann.
     */
    static JSONObject setPin(Context c, String pin) throws JSONException {
        DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
        ComponentName admin = new ComponentName(c, AdminReceiver.class);
        JSONObject r = new JSONObject();
        if (pin.length() != 0 && (pin.length() < 4 || !pin.matches("[0-9]+"))) {
            r.put("error", "PIN muss aus mindestens 4 Ziffern bestehen");
            return r;
        }
        String b64 = prefs(c).getString("reset_token", null);
        byte[] token;
        if (b64 == null) {
            token = new byte[32];
            new java.security.SecureRandom().nextBytes(token);
            if (!dpm.setResetPasswordToken(admin, token)) {
                r.put("error", "Token nicht angenommen");
                return r;
            }
            prefs(c).edit().putString("reset_token",
                    android.util.Base64.encodeToString(token, android.util.Base64.NO_WRAP)).commit();
        } else {
            token = android.util.Base64.decode(b64, android.util.Base64.NO_WRAP);
        }
        if (!dpm.isResetPasswordTokenActive(admin)) {
            r.put("error", "Token nicht aktiv (PIN wurde außerhalb von Riegel gesetzt?)");
            return r;
        }
        boolean ok = dpm.resetPasswordWithToken(admin, pin.isEmpty() ? null : pin, token, 0);
        r.put("pin_set", ok && !pin.isEmpty());
        r.put("pin_cleared", ok && pin.isEmpty());
        if (!ok) r.put("error", "resetPasswordWithToken abgelehnt");
        return r;
    }

    static void store(Context c, String json) throws JSONException {
        Policy.parse(json);
        prefs(c).edit().putString("policy", json).putLong("policy_time", System.currentTimeMillis()).commit();
    }

    /** Pakete, die gerade erlaubt sind (inklusive Zeitfenster). */
    static List<Policy.App> activeApps(Policy p, ZonedDateTime now) {
        List<Policy.App> out = new ArrayList<>();
        for (Policy.App a : p.allowed) if (a.activeAt(now)) out.add(a);
        return out;
    }

    static synchronized JSONObject apply(Context c) {
        JSONObject report = new JSONObject();
        DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
        ComponentName admin = admin(c);
        try {
            if (!dpm.isDeviceOwnerApp(c.getPackageName())) {
                report.put("error", "nicht Geräteinhaber");
                return report;
            }
            Policy p = load(c);
            ZonedDateTime now = ZonedDateTime.now();
            String self = c.getPackageName();

            // 1. Benutzer-Sperren
            for (String r : RESTRICTIONS) setRestriction(dpm, admin, r, !p.maintenance);
            setRestriction(dpm, admin, UserManager.DISALLOW_DEBUGGING_FEATURES, !p.maintenance && !p.debugging);
            // Standort muss für die SMS-Ortung an sein können (ältere Riegel-Versionen hatten sie gesetzt)
            setRestriction(dpm, admin, UserManager.DISALLOW_SHARE_LOCATION, false);

            // 2. Kamera, Uhrzeit, Sperrbildschirm
            dpm.setCameraDisabled(admin, !p.camera && !p.maintenance);
            dpm.setAutoTimeEnabled(admin, true);
            dpm.setAutoTimeZoneEnabled(admin, true);
            dpm.setKeyguardDisabledFeatures(admin, p.maintenance ? 0
                    : DevicePolicyManager.KEYGUARD_DISABLE_SECURE_CAMERA
                    | DevicePolicyManager.KEYGUARD_DISABLE_WIDGETS_ALL
                    | DevicePolicyManager.KEYGUARD_DISABLE_SHORTCUTS_ALL);
            // Finderhinweis: nur der Geräteinhaber kann ihn ändern
            dpm.setDeviceOwnerLockScreenInfo(admin, p.ownerInfo.isEmpty() ? null : p.ownerInfo);
            // Ortung: Standort bleibt an, Riegel hat SMS- und Standortrechte
            dpm.setLocationEnabled(admin, true);
            JSONArray denied = new JSONArray();
            for (String perm : SELF_PERMISSIONS) {
                if (!dpm.setPermissionGrantState(admin, self, perm, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)) denied.put(perm);
            }
            if (denied.length() > 0) report.put("permissions_denied", denied);
            // Standort nur für Riegel: freigegebene Apps (WhatsApp-Live-Standort u. ä.) bekommen ihn nicht
            for (Policy.App a : p.allowed) {
                for (String perm : new String[] {android.Manifest.permission.ACCESS_FINE_LOCATION,
                        android.Manifest.permission.ACCESS_COARSE_LOCATION,
                        android.Manifest.permission.ACCESS_BACKGROUND_LOCATION}) {
                    dpm.setPermissionGrantState(admin, a.pkg, perm, DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED);
                }
            }

            // 3. Startbildschirm fest auf uns
            IntentFilter home = new IntentFilter(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.addCategory(Intent.CATEGORY_DEFAULT);
            dpm.addPersistentPreferredActivity(admin, home, new ComponentName(c, HomeActivity.class));

            // 4. Erlaubte Apps: Lock-Task-Liste und Sperrung aller übrigen
            Set<String> active = new TreeSet<>();
            for (Policy.App a : activeApps(p, now)) active.add(a.pkg);
            Set<String> lockTask = new TreeSet<>(active);
            lockTask.add(self);
            dpm.setLockTaskPackages(admin, lockTask.toArray(new String[0]));
            int features = DevicePolicyManager.LOCK_TASK_FEATURE_HOME
                    | DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS
                    | DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO
                    | DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD;
            if (p.notifications) features |= DevicePolicyManager.LOCK_TASK_FEATURE_NOTIFICATIONS;
            dpm.setLockTaskFeatures(admin, features);

            Set<String> launchable = launchablePackages(c);
            Set<String> suspend = new TreeSet<>();
            if (!p.maintenance) {
                for (String pkg : launchable) if (!active.contains(pkg) && !pkg.equals(self)) suspend.add(pkg);
            }
            Set<String> previously = new HashSet<>(prefs(c).getStringSet("suspended", new HashSet<>()));
            Set<String> release = new TreeSet<>(previously);
            release.removeAll(suspend);
            release.addAll(active); // falls ein erlaubtes Paket noch aus früheren Läufen gesperrt ist
            if (!release.isEmpty()) dpm.setPackagesSuspended(admin, release.toArray(new String[0]), false);
            String[] failed = suspend.isEmpty() ? new String[0]
                    : dpm.setPackagesSuspended(admin, suspend.toArray(new String[0]), true);
            Set<String> done = new TreeSet<>(suspend);
            for (String f : failed) done.remove(f);
            prefs(c).edit().putStringSet("suspended", done).apply();

            // 5. Dauerhaft versteckte Apps (Browser u. ä.), unabhängig vom Wartungsmodus
            Set<String> hide = new TreeSet<>(p.hidden);
            hide.remove(self);
            Set<String> wasHidden = new HashSet<>(prefs(c).getStringSet("hidden", new HashSet<>()));
            for (String pkg : wasHidden) {
                if (!hide.contains(pkg)) dpm.setApplicationHidden(admin, pkg, false);
            }
            Set<String> hiddenNow = new TreeSet<>();
            for (String pkg : hide) {
                if (dpm.setApplicationHidden(admin, pkg, true) || dpm.isApplicationHidden(admin, pkg)) hiddenNow.add(pkg);
            }
            prefs(c).edit().putStringSet("hidden", hiddenNow).apply();

            // 6. Zwangs-VPN
            String vpnError = null;
            try {
                if (p.vpnPackage != null && !p.maintenance) {
                    if (p.vpnPackage.equals(dpm.getAlwaysOnVpnPackage(admin)) && !vpnConnected(c)) {
                        // VPN-App wurde beendet und vom System nicht neu gestartet: neu anstoßen.
                        dpm.setAlwaysOnVpnPackage(admin, null, false);
                        report.put("vpn_restarted", true);
                    }
                    dpm.setAlwaysOnVpnPackage(admin, p.vpnPackage, p.vpnLockdown);
                } else {
                    dpm.setAlwaysOnVpnPackage(admin, null, false);
                }
            } catch (Exception e) {
                vpnError = e.toString();
            }

            // 7. Wecker für die nächste Zeitfenstergrenze
            long next = scheduleNext(c, p, now);

            report.put("maintenance", p.maintenance);
            report.put("debugging", p.debugging);
            report.put("active", new JSONArray(active));
            report.put("suspended", done.size());
            report.put("hidden", new JSONArray(hiddenNow));
            report.put("suspend_failed", new JSONArray(failed));
            if (vpnError != null) report.put("vpn_error", vpnError);
            report.put("next_check", java.time.Instant.ofEpochMilli(next).toString());
            prefs(c).edit().putLong("last_apply", System.currentTimeMillis()).apply();
        } catch (Exception e) {
            Log.e(TAG, "Durchsetzen fehlgeschlagen", e);
            try {
                report.put("error", e.toString());
            } catch (JSONException ignored) {
            }
        }
        Log.i(TAG, "apply: " + report);
        return report;
    }

    static boolean vpnConnected(Context c) {
        android.net.ConnectivityManager cm = c.getSystemService(android.net.ConnectivityManager.class);
        for (android.net.Network n : cm.getAllNetworks()) {
            android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            if (nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) return true;
        }
        return false;
    }

    private static void setRestriction(DevicePolicyManager dpm, ComponentName admin, String r, boolean on) {
        try {
            if (on) dpm.addUserRestriction(admin, r);
            else dpm.clearUserRestriction(admin, r);
        } catch (Exception e) {
            Log.w(TAG, "Sperre " + r + " nicht setzbar: " + e);
        }
    }

    /** Vorhandene Video-Decoder; soll nach dem Codec-Eingriff leer sein. */
    static JSONArray videoDecoders() {
        JSONArray out = new JSONArray();
        for (android.media.MediaCodecInfo ci : new android.media.MediaCodecList(android.media.MediaCodecList.ALL_CODECS).getCodecInfos()) {
            if (ci.isEncoder()) continue;
            for (String t : ci.getSupportedTypes()) {
                if (t.startsWith("video/")) {
                    out.put(ci.getName());
                    break;
                }
            }
        }
        return out;
    }

    static Set<String> launchablePackages(Context c) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> ris = c.getPackageManager().queryIntentActivities(i,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS));
        Set<String> out = new TreeSet<>();
        for (ResolveInfo ri : ris) out.add(ri.activityInfo.packageName);
        return out;
    }

    private static long scheduleNext(Context c, Policy p, ZonedDateTime now) {
        long next = System.currentTimeMillis() + SAFETY_INTERVAL_MS;
        for (Policy.App a : p.allowed) {
            ZonedDateTime b = a.nextBoundary(now);
            if (b != null) next = Math.min(next, b.toInstant().toEpochMilli() + 1000);
        }
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = PendingIntent.getBroadcast(c, 0,
                new Intent(ACTION_TICK).setClass(c, EventReceiver.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        if (am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
        }
        return next;
    }
}
