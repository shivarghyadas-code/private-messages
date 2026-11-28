package com.shivarghya.messages;

import android.app.NotificationManager;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.widget.Toast;

/** Buttons on message notifications: Copy OTP, Reply, Mark read. */
public class NotifActionReceiver extends BroadcastReceiver {
    static final String COPY = "com.shivarghya.messages.COPY_OTP";
    static final String REPLY = "com.shivarghya.messages.REPLY";
    static final String READ = "com.shivarghya.messages.MARK_READ";
    static final String KEY_REPLY = "reply";

    static Intent intent(Context c, String action, int id, long thread, String address, String otp) {
        return new Intent(c, NotifActionReceiver.class).setAction(action)
                .putExtra("id", id).putExtra("thread", thread)
                .putExtra("address", address).putExtra("otp", otp);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        final String action = intent.getAction();
        if (action == null) return;
        final int id = intent.getIntExtra("id", 0);
        final long thread = intent.getLongExtra("thread", -1);
        final String address = intent.getStringExtra("address");
        final Context app = context.getApplicationContext();

        switch (action) {
            case COPY: {
                String otp = intent.getStringExtra("otp");
                if (otp == null) return;
                ClipboardManager cm = context.getSystemService(ClipboardManager.class);
                ClipData clip = ClipData.newPlainText("OTP", otp);
                PersistableBundle extras = new PersistableBundle();
                extras.putBoolean("android.content.extra.IS_SENSITIVE", true);  // hide from clipboard preview
                clip.getDescription().setExtras(extras);
                if (cm != null) cm.setPrimaryClip(clip);
                Toast.makeText(context, "OTP " + otp + " copied", Toast.LENGTH_SHORT).show();
                break;
            }
            case READ: {
                cancel(context, id);
                final PendingResult pr = goAsync();
                new Thread(() -> {
                    try {
                        Sms.markRead(app, thread);
                    } finally {
                        pr.finish();
                    }
                }).start();
                break;
            }
            case REPLY: {
                Bundle r = RemoteInput.getResultsFromIntent(intent);
                CharSequence text = r == null ? null : r.getCharSequence(KEY_REPLY);
                if (text == null || address == null || text.toString().trim().isEmpty()) return;
                cancel(context, id);
                final String msg = text.toString().trim();
                final PendingResult pr = goAsync();
                new Thread(() -> {
                    try {
                        boolean ok = SmsSender.send(app, address, msg, -1);
                        Sms.markRead(app, thread);
                        if (!ok) Notif.message(app, address, "⚠ Reply not sent: " + msg, thread, System.currentTimeMillis());
                    } finally {
                        pr.finish();
                    }
                }).start();
                break;
            }
            default:
                break;
        }
    }

    private static void cancel(Context c, int id) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(Notif.TAG_SMS, id);
    }
}
