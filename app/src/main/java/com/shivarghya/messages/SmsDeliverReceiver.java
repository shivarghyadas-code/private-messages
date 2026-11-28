package com.shivarghya.messages;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Telephony;
import android.telephony.SmsMessage;

/**
 * New SMS while this is the default SMS app. Android hands the message ONLY to us,
 * so we must save it into the inbox ourselves, then show the notification.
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
        final String sender = msgs[0].getDisplayOriginatingAddress();
        StringBuilder b = new StringBuilder();
        for (SmsMessage m : msgs) {
            if (m != null && m.getDisplayMessageBody() != null) b.append(m.getDisplayMessageBody());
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
                Uri saved = Sms.saveIncoming(app, sender, body, sentAt, subId, smsc);
                long thread = Sms.threadOf(app, saved);
                Notif.message(app, sender, body, thread, System.currentTimeMillis());
            } catch (RuntimeException ignored) {
            } finally {
                pending.finish();
            }
        }, "sms-in").start();
    }
}
