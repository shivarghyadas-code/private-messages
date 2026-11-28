package com.shivarghya.messages;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.TelephonyManager;

/** When the phone goes quiet after a call, check the call log for a new missed call. */
public class CallReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(intent.getAction())) return;
        if (!TelephonyManager.EXTRA_STATE_IDLE.equals(intent.getStringExtra(TelephonyManager.EXTRA_STATE))) return;
        if (!Calls.canRead(context)) return;
        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                Thread.sleep(2500);            // give the phone app time to write the call log
                Calls.notifyNewMissed(app);
            } catch (InterruptedException | RuntimeException ignored) {
            } finally {
                pending.finish();
            }
        }, "missed-call").start();
    }
}
