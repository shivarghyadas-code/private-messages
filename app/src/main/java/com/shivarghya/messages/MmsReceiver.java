package com.shivarghya.messages;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Android requires a default SMS app to accept MMS (picture messages).
 * Banks and people in India almost never send MMS, so they are not downloaded or shown.
 */
public class MmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        // intentionally empty
    }
}
