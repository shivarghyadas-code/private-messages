package com.shivarghya.messages;

import android.content.BroadcastReceiver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Telephony;
import android.telephony.SmsMessage;

/**
 * New SMS while this is the default SMS app. Android hands the message ONLY to us,
 * so we must save it into the inbox ourselves, then show the notification.
 * SMS come over the mobile network's signalling channel: no internet / mobile data needed.
 */
public class SmsDeliverReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(intent.getAction())) return;
        SmsMessage[] msgs;
        try {
            msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        } catch (RuntimeException e) {
            return;
        }
        if (msgs == null || msgs.length == 0 || msgs[0] == null) return;
        final String sender = msgs[0].getOriginatingAddress();
        StringBuilder b = new StringBuilder();
        for (SmsMessage m : msgs) {
            if (m != null && m.getMessageBody() != null) b.append(m.getMessageBody());
        }
        final String body = b.toString();
        final long sentAt = msgs[0].getTimestampMillis();
        final String smsc = msgs[0].getServiceCenterAddress();
        final int subId = intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX",
                intent.getIntExtra("subscription", -1));
        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                // 0. Power Shield: fraud SMS never reach the inbox.
                if (Shield.on(app)) {
                    Shield.Verdict v = Shield.check(app, sender, body);
                    if (v.level == Shield.BLOCK) {
                        ShieldStore.add(app, sender, body, System.currentTimeMillis(), v.reason, subId);
                        Notif.blocked(app, v.reason, sender);
                        return;
                    }
                }
                // 1. Save to the inbox (a few milliseconds).
                Uri saved = Sms.saveIncoming(app, sender, body, sentAt, subId, smsc);
                // 2. Bank / company sender → tell UPI Voice right now, before anything else.
                if (saved != null && sender != null && sender.matches(".*[A-Za-z].*")) {
                    Voice.tell(app, ContentUris.parseId(saved));
                }
                // 3. Notification.
                long thread = Sms.threadOf(app, saved);
                Notif.message(app, sender, body, thread, System.currentTimeMillis());
            } catch (RuntimeException ignored) {
            } finally {
                pending.finish();
            }
        }, "sms-in").start();
    }
}
