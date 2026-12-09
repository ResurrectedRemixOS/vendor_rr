package com.resurrection.nowplaying.flags;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "NowPlayingFlags";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        if (CloudSearchEnabler.ACTION_TURN_ON.equals(action)) {
            CloudSearchEnabler.turnOn(context);
            return;
        }
        Log.i(TAG, "Boot event " + action);
        CloudSearchEnabler.apply(context);
    }
}
