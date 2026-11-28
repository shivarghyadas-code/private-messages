package com.shivarghya.messages;

import android.app.Service;
import android.content.Intent;
import android.net.Uri;
import android.os.IBinder;
import android.telephony.TelephonyManager;

/** "Can't talk now, call you later" quick replies when declining a call. */
public class RespondService extends Service {

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && TelephonyManager.ACTION_RESPOND_VIA_MESSAGE.equals(intent.getAction())) {
            Uri data = intent.getData();
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            String to = data == null ? null : data.getSchemeSpecificPart();
            if (to != null && text != null) {
                final String t = to.replace("//", ""), msg = text;
                new Thread(() -> {
                    SmsSender.send(getApplicationContext(), t, msg, -1);
                    stopSelf(startId);
                }).start();
                return START_NOT_STICKY;
            }
        }
        stopSelf(startId);
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
