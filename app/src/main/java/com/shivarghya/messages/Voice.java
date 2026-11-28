package com.shivarghya.messages;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

/** Link to the UPI Voice app (shivarghyadas-code/upi-voice) on the same phone. */
final class Voice {
    private Voice() {}

    static final String PKG = "com.shivarghya.upivoice";
    private static final String ACTION = "com.shivarghya.upivoice.BANK_SMS";

    static boolean installed(Context c) {
        try {
            c.getPackageManager().getPackageInfo(PKG, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /**
     * Pokes UPI Voice the instant a bank SMS is saved. Only the inbox id is sent; UPI Voice reads
     * the message from the phone's inbox itself, so a fake poke cannot make it announce money.
     */
    static void tell(Context c, long smsId) {
        if (smsId <= 0) return;
        Intent i = new Intent(ACTION)
                .setComponent(new ComponentName(PKG, PKG + ".CompanionSmsReceiver"))
                .putExtra("sms_id", smsId)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND | Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
        try {
            c.sendBroadcast(i);
        } catch (RuntimeException ignored) {
        }
    }

    static Intent openApp(Context c) {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(PKG);
        return i == null ? null : i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    static Intent openQr() {
        return new Intent(Intent.ACTION_MAIN)
                .setComponent(new ComponentName(PKG, PKG + ".QrActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
}
