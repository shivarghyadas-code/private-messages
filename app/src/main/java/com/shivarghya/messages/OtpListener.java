package com.shivarghya.messages;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

/**
 * Reads other apps' notifications ONLY to pick out OTP codes (WhatsApp, Google, Amazon, bank apps…)
 * for the OTP tab. Nothing else is stored, nothing leaves the phone (the app has no internet permission).
 */
public class OtpListener extends NotificationListenerService {

    static boolean enabled(Context c) {
        String flat = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        if (flat == null) return false;
        String me = new ComponentName(c, OtpListener.class).flattenToString();
        for (String s : flat.split(":")) {
            if (me.equals(s) || s.startsWith(c.getPackageName() + "/")) return true;
        }
        return false;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            String pkg = sbn.getPackageName();
            if (pkg == null || pkg.equals(getPackageName())) return;
            Notification n = sbn.getNotification();
            if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || sbn.isOngoing()) return;
            Bundle x = n.extras;
            if (x == null) return;
            StringBuilder b = new StringBuilder();
            add(b, x.getCharSequence(Notification.EXTRA_TITLE));
            CharSequence big = x.getCharSequence(Notification.EXTRA_BIG_TEXT);
            add(b, big != null ? big : x.getCharSequence(Notification.EXTRA_TEXT));
            CharSequence[] lines = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines != null && lines.length > 0) add(b, lines[lines.length - 1]);   // newest line
            String text = b.toString().trim();
            if (text.isEmpty()) return;
            String code = Bank.otp(text);
            if (code == null) return;
            OtpStore.add(getApplicationContext(), code, label(pkg), pkg, text, sbn.getPostTime());
        } catch (RuntimeException ignored) {
        }
    }

    private static void add(StringBuilder b, CharSequence s) {
        if (TextUtils.isEmpty(s)) return;
        if (b.length() > 0) b.append(" · ");
        b.append(s);
    }

    private String label(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(ai).toString();
        } catch (Exception e) {
            return pkg;
        }
    }
}
