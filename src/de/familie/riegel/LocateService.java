package de.familie.riegel;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.telephony.SmsManager;
import android.util.Log;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Locale;

/** Ermittelt den Standort (höchstens 2 Minuten) und schickt ihn per SMS zurück. */
public class LocateService extends Service {
    private static final long TIMEOUT_MS = 120_000L;
    private static final long RING_MS = 60_000L;
    private static final float GOOD_ACCURACY_M = 30f;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<String> recipients = new ArrayList<>();
    private LocationManager lm;
    private Location best;
    private boolean running;
    private Ringtone ringtone;
    private long ringEnd;

    private final LocationListener listener = loc -> {
        if (best == null || loc.getAccuracy() < best.getAccuracy()) best = loc;
        if (LocationManager.GPS_PROVIDER.equals(loc.getProvider()) && loc.getAccuracy() <= GOOD_ACCURACY_M) finish();
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("ortung", "Ortung", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "ortung")
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("Standort wird ermittelt")
                .build();
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);

        String to = intent == null ? null : intent.getStringExtra("to");
        if (to != null && !recipients.contains(to)) recipients.add(to);
        if (intent != null && intent.getBooleanExtra("loud", false)) ring();
        if (running) return START_NOT_STICKY;
        running = true;

        lm = getSystemService(LocationManager.class);
        for (String prov : new String[] {LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try {
                if (lm.getAllProviders().contains(prov)) lm.requestLocationUpdates(prov, 1000, 0, listener, Looper.getMainLooper());
            } catch (SecurityException | IllegalArgumentException e) {
                Log.w(Engine.TAG, "Anbieter " + prov + ": " + e);
            }
        }
        handler.postDelayed(this::finish, TIMEOUT_MS);
        return START_NOT_STICKY;
    }

    private void ring() {
        try {
            AudioManager am = getSystemService(AudioManager.class);
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            ringtone = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
            ringtone.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
            ringtone.setLooping(true);
            ringtone.play();
            ringEnd = System.currentTimeMillis() + RING_MS;
            handler.postDelayed(() -> { if (ringtone != null) ringtone.stop(); }, RING_MS);
        } catch (Exception e) {
            Log.w(Engine.TAG, "Klingeln: " + e);
        }
    }

    private void finish() {
        if (!running) return;
        running = false;
        handler.removeCallbacksAndMessages(null);
        if (ringtone != null && ringtone.isPlaying()) {
            handler.postDelayed(() -> { ringtone.stop(); stopSelf(); },
                    Math.max(0, ringEnd - System.currentTimeMillis()));
        }
        lm.removeUpdates(listener);
        String text = message();
        Log.i(Engine.TAG, "Ortung: " + text);
        SmsManager sms = getSystemService(SmsManager.class);
        for (String r : recipients) {
            try {
                sms.sendMultipartTextMessage(r, null, sms.divideMessage(text), null, null);
            } catch (Exception e) {
                Log.e(Engine.TAG, "SMS an Absender fehlgeschlagen", e);
            }
        }
        recipients.clear();
        stopForeground(STOP_FOREGROUND_REMOVE);
        if (ringtone == null || !ringtone.isPlaying()) stopSelf();
    }

    private String message() {
        Location loc = best;
        boolean old = false;
        if (loc == null) {
            for (String prov : lm.getAllProviders()) {
                try {
                    Location l = lm.getLastKnownLocation(prov);
                    if (l != null && (loc == null || l.getTime() > loc.getTime())) loc = l;
                } catch (SecurityException ignored) {
                }
            }
            old = true;
        }
        int battery = getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        String name = Engine.load(this).deviceName;
        if (loc == null) return name + ": kein Standort ermittelt. Akku " + battery + "%";
        String time = DateTimeFormatter.ofPattern("dd.MM. HH:mm").withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochMilli(loc.getTime()));
        return String.format(Locale.ROOT,
                "%s%s: https://maps.google.com/?q=%.5f,%.5f ca. %d m (%s, %s). Akku %d%%",
                name, old ? " (letzter bekannter Ort)" : "",
                loc.getLatitude(), loc.getLongitude(), Math.round(loc.getAccuracy()),
                loc.getProvider(), time, battery);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
