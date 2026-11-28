package com.shivarghya.messages;

import android.Manifest;
import android.app.PendingIntent;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Telephony;
import android.telephony.SmsManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Sends SMS (SIM 1 / SIM 2) and, as the default SMS app, records them in the Sent box. */
final class SmsSender {
    private SmsSender() {}

    private static final AtomicInteger REQ = new AtomicInteger((int) (System.currentTimeMillis() & 0xFFFFF));

    /** Active SIM cards (empty if only one or permission missing). */
    static List<SubscriptionInfo> sims(Context c) {
        if (c.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return Collections.emptyList();
        }
        try {
            SubscriptionManager sm = c.getSystemService(SubscriptionManager.class);
            List<SubscriptionInfo> l = sm == null ? null : sm.getActiveSubscriptionInfoList();
            return l == null ? Collections.emptyList() : l;
        } catch (RuntimeException e) {
            return Collections.emptyList();
        }
    }

    @SuppressWarnings("deprecation")
    private static SmsManager manager(Context c, int subId) {
        if (Build.VERSION.SDK_INT >= 31) {
            SmsManager base = c.getSystemService(SmsManager.class);
            return subId >= 0 ? base.createForSubscriptionId(subId) : base;
        }
        return subId >= 0 ? SmsManager.getSmsManagerForSubscriptionId(subId) : SmsManager.getDefault();
    }

    /** Sends to one or more numbers (separated by ; or ,). subId -1 = phone's default SIM. */
    static boolean send(Context c, String addresses, String text, int subId) {
        if (addresses == null || text == null || text.trim().isEmpty()) return false;
        boolean ok = true;
        for (String a : addresses.split("[;,]")) {
            String to = a.trim();
            if (!to.isEmpty()) ok &= sendOne(c, to, text, subId);
        }
        return ok;
    }

    private static boolean sendOne(Context c, String to, String text, int subId) {
        Uri saved = null;
        if (Sms.isDefault(c)) {
            // The default SMS app must write its own sent messages.
            ContentValues v = new ContentValues();
            v.put(Telephony.Sms.ADDRESS, to);
            v.put(Telephony.Sms.BODY, text);
            v.put(Telephony.Sms.DATE, System.currentTimeMillis());
            v.put(Telephony.Sms.READ, 1);
            v.put(Telephony.Sms.SEEN, 1);
            v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX);
            if (subId >= 0) v.put(Telephony.Sms.SUBSCRIPTION_ID, subId);
            try {
                saved = c.getContentResolver().insert(Telephony.Sms.CONTENT_URI, v);
            } catch (RuntimeException ignored) {
            }
        }
        try {
            SmsManager sm = manager(c, subId);
            ArrayList<String> parts = sm.divideMessage(text);
            ArrayList<PendingIntent> sent = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                Intent st = new Intent(c, SmsStatusReceiver.class)
                        .setAction(SmsStatusReceiver.ACTION)
                        .putExtra("last", i == parts.size() - 1);
                if (saved != null) st.setData(saved);
                sent.add(PendingIntent.getBroadcast(c, REQ.incrementAndGet(), st,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT));
            }
            if (parts.size() > 1) {
                sm.sendMultipartTextMessage(to, null, parts, sent, null);
            } else {
                sm.sendTextMessage(to, null, text, sent.get(0), null);
            }
            return true;
        } catch (RuntimeException e) {
            if (saved != null) {
                ContentValues v = new ContentValues();
                v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_FAILED);
                try {
                    c.getContentResolver().update(saved, v, null, null);
                } catch (RuntimeException ignored) {
                }
            }
            return false;
        }
    }
}
