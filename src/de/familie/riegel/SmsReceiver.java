package de.familie.riegel;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.util.Log;

import java.util.Locale;

/**
 * Ortung per SMS: Eine SMS „wo“ (oder „laut“: zusätzlich klingeln) von einer Nummer aus
 * "locate_numbers" der Richtlinie startet den LocateService. Die Antwort geht immer an die
 * Absendernummer; eine gefälschte Absenderangabe nützt einem Fremden deshalb nichts.
 */
public class SmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        SmsMessage[] msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (msgs == null || msgs.length == 0) return;
        String from = msgs[0].getOriginatingAddress();
        StringBuilder body = new StringBuilder();
        for (SmsMessage m : msgs) body.append(m.getMessageBody());
        String cmd = body.toString().trim().toLowerCase(Locale.ROOT);
        if (!cmd.equals("wo") && !cmd.equals("laut")) return;
        Policy p = Engine.load(c);
        String key = normalize(from);
        boolean known = false;
        for (String n : p.locateNumbers) if (!key.isEmpty() && key.equals(normalize(n))) known = true;
        if (!known) return;
        Log.i(Engine.TAG, "Ortung angefordert: " + cmd);
        Intent s = new Intent(c, LocateService.class);
        s.putExtra("to", from);
        s.putExtra("loud", cmd.equals("laut"));
        c.startForegroundService(s);
    }

    /** +49 151…, 0049 151…, 0151… → 49151… (deutsche Nummern) */
    static String normalize(String n) {
        if (n == null) return "";
        String d = n.replaceAll("[^0-9]", "");
        if (d.startsWith("00")) return d.substring(2);
        if (d.startsWith("0")) return "49" + d.substring(1);
        return d;
    }
}
