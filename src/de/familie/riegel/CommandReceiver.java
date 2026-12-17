package de.familie.riegel;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * Befehle per adb (nur die Shell hat die nötige Berechtigung DUMP):
 *   am broadcast -n de.familie.riegel/.CommandReceiver -a de.familie.riegel.SET_POLICY --es policy_b64 <base64>
 *   am broadcast -n de.familie.riegel/.CommandReceiver -a de.familie.riegel.APPLY
 *   am broadcast -n de.familie.riegel/.CommandReceiver -a de.familie.riegel.STATUS
 *   am broadcast -n de.familie.riegel/.CommandReceiver -a de.familie.riegel.SET_PIN --es pin <ziffern|leer>
 * Das Ergebnis steht als JSON in der Zeile "Broadcast completed: ... data=".
 */
public class CommandReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        JSONObject result;
        try {
            String action = String.valueOf(intent.getAction());
            switch (action) {
                case "de.familie.riegel.SET_POLICY": {
                    String b64 = intent.getStringExtra("policy_b64");
                    if (b64 == null) throw new IllegalArgumentException("policy_b64 fehlt");
                    String json = new String(Base64.decode(b64, Base64.DEFAULT), StandardCharsets.UTF_8);
                    Engine.store(context, json);
                    result = Engine.apply(context);
                    break;
                }
                case "de.familie.riegel.APPLY":
                    result = Engine.apply(context);
                    break;
                case "de.familie.riegel.SET_PIN": {
                    String pin = intent.getStringExtra("pin");
                    result = Engine.setPin(context, pin == null ? "" : pin);
                    break;
                }
                case "de.familie.riegel.STATUS":
                    result = new JSONObject();
                    result.put("policy", new JSONObject(Engine.prefs(context).getString("policy", "{}")));
                    result.put("policy_time", Engine.prefs(context).getLong("policy_time", 0));
                    result.put("last_apply", Engine.prefs(context).getLong("last_apply", 0));
                    result.put("video_decoders", Engine.videoDecoders());
                    android.app.KeyguardManager km = context.getSystemService(android.app.KeyguardManager.class);
                    result.put("pin_active", km.isDeviceSecure());
                    break;
                default:
                    throw new IllegalArgumentException("Unbekannte Aktion " + action);
            }
            setResultCode(result.has("error") ? 2 : 1);
        } catch (Exception e) {
            result = new JSONObject();
            try {
                result.put("error", e.toString());
            } catch (Exception ignored) {
            }
            setResultCode(2);
        }
        setResultData(result.toString());
    }
}
