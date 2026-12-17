package de.familie.riegel;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Neustart, Update, Zeitänderung und Zeitfenster-Wecker: Richtlinie neu durchsetzen. */
public class EventReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Engine.apply(context);
    }
}
