package com.shivarghya.messages;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.service.notification.StatusBarNotification;

/** Notifications: new SMS, bank alerts (with amount / OTP), missed calls. */
final class Notif {
    private Notif() {}

    static final String CH_SMS = "sms", CH_BANK = "bank", CH_CALL = "calls", CH_SHIELD = "shield";
    static final String TAG_SMS = "sms", TAG_CALL = "call", TAG_SHIELD = "shield";

    static void channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel sms = new NotificationChannel(CH_SMS, "Messages", NotificationManager.IMPORTANCE_HIGH);
        sms.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        NotificationChannel bank = new NotificationChannel(CH_BANK, "Bank messages & OTP", NotificationManager.IMPORTANCE_HIGH);
        bank.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        NotificationChannel call = new NotificationChannel(CH_CALL, "Missed calls", NotificationManager.IMPORTANCE_HIGH);
        nm.createNotificationChannel(sms);
        nm.createNotificationChannel(bank);
        nm.createNotificationChannel(call);
        NotificationChannel shield = new NotificationChannel(CH_SHIELD, "Power Shield (blocked fraud SMS)",
                NotificationManager.IMPORTANCE_LOW);   // silent: a blocked scam should not disturb
        shield.setShowBadge(false);
        nm.createNotificationChannel(shield);
    }

    private static int flagsImmutable() {
        return PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
    }

    static int smsId(long thread, String sender) {
        return thread > 0 ? (int) thread : (sender == null ? 0 : sender.hashCode());
    }

    static void message(Context c, String sender, String body, long thread, long when) {
        if (thread > 0 && thread == ConversationActivity.visibleThread) return;   // chat is open on screen
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        channels(c);
        boolean bank = Bank.isBank(sender, body);
        String name = Contacts.name(c, sender);
        Bank.Info info = Bank.info(body);
        String title = name;
        String label = bank || info.otp != null ? info.label() : null;
        if (label != null) title = label + "  ·  " + name;
        Shield.Verdict sv = Shield.check(c, sender, body);
        if (sv.level == Shield.WARN) title = "⚠ Possible fraud (" + sv.reason + ")  ·  " + name;
        int id = smsId(thread, sender);

        Intent open = new Intent(c, ConversationActivity.class)
                .putExtra("thread", thread).putExtra("address", sender)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(c, id, open, flagsImmutable());

        String channel = bank || info.otp != null ? CH_BANK : CH_SMS;
        Notification publicVersion = new Notification.Builder(c, channel)
                .setSmallIcon(R.drawable.ic_stat_msg)
                .setContentTitle(bank ? "New bank message" : "New message")
                .setColor(Ui.BLUE)
                .build();

        Notification.Builder b = new Notification.Builder(c, channel)
                .setSmallIcon(R.drawable.ic_stat_msg)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setWhen(when)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setContentIntent(tap)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setColor(label != null ? info.color() : Ui.BLUE)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion);

        if (info.otp != null) {
            b.addAction(action(c, "Copy OTP " + info.otp,
                    NotifActionReceiver.intent(c, NotifActionReceiver.COPY, id, thread, null, info.otp), false));
        }
        if (!bank && Contacts.looksLikePhone(sender)) {
            b.addAction(action(c, "Reply",
                    NotifActionReceiver.intent(c, NotifActionReceiver.REPLY, id, thread, sender, null), true));
        }
        b.addAction(action(c, "Mark read",
                NotifActionReceiver.intent(c, NotifActionReceiver.READ, id, thread, sender, null), false));
        try {
            nm.notify(TAG_SMS, id, b.build());
        } catch (RuntimeException ignored) {
        }
    }

    /** Quiet note: "Power Shield blocked a fake e-challan SMS". */
    static void blocked(Context c, String reason, String sender) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        channels(c);
        int n = ShieldStore.load(c).size();
        Intent open = new Intent(c, ShieldActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        Notification.Builder b = new Notification.Builder(c, CH_SHIELD)
                .setSmallIcon(R.drawable.ic_stat_shield)
                .setContentTitle("🛡 Power Shield blocked a fraud SMS")
                .setContentText(reason + " · from " + sender)
                .setSubText(n + " blocked")
                .setAutoCancel(true)
                .setColor(Ui.GREEN)
                .setContentIntent(PendingIntent.getActivity(c, 7, open, flagsImmutable()));
        try {
            nm.notify(TAG_SHIELD, 1, b.build());
        } catch (RuntimeException ignored) {
        }
    }

    private static Notification.Action action(Context c, String label, Intent i, boolean reply) {
        int code = (i.getAction() + i.getIntExtra("id", 0)).hashCode();
        int flags = reply
                ? (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0) | PendingIntent.FLAG_UPDATE_CURRENT
                : flagsImmutable();
        PendingIntent pi = PendingIntent.getBroadcast(c, code, i, flags);
        Notification.Action.Builder a = new Notification.Action.Builder(
                Icon.createWithResource(c, R.drawable.ic_stat_msg), label, pi);
        if (reply) {
            a.addRemoteInput(new RemoteInput.Builder(NotifActionReceiver.KEY_REPLY).setLabel("Type reply").build());
        }
        return a.build();
    }

    static void missedCall(Context c, String number, long when) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        channels(c);
        String name = Contacts.name(c, number);
        int id = number == null ? 1 : number.hashCode();

        Intent tabCalls = new Intent(c, MainActivity.class).putExtra("tab", MainActivity.TAB_CALLS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        Notification.Builder b = new Notification.Builder(c, CH_CALL)
                .setSmallIcon(R.drawable.ic_stat_call)
                .setContentTitle("Missed call  ·  " + name)
                .setContentText(name.equals(number) ? Ui.full(when) : number + "  ·  " + Ui.full(when))
                .setWhen(when)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setColor(Ui.RED)
                .setCategory(Notification.CATEGORY_MISSED_CALL)
                .setContentIntent(PendingIntent.getActivity(c, id, tabCalls, flagsImmutable()));

        if (Contacts.looksLikePhone(number)) {
            Intent call = callIntent(c, number).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            b.addAction(new Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_stat_call),
                    "Call back", PendingIntent.getActivity(c, id + 1, call, flagsImmutable())).build());
            Intent sms = new Intent(c, ConversationActivity.class).putExtra("address", number)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            b.addAction(new Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_stat_msg),
                    "Send SMS", PendingIntent.getActivity(c, id + 2, sms, flagsImmutable())).build());
        }
        try {
            nm.notify(TAG_CALL, id, b.build());
        } catch (RuntimeException ignored) {
        }
    }

    /** Direct call if allowed, otherwise opens the dialer with the number filled in. */
    static Intent callIntent(Context c, String number) {
        boolean direct = c.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
        return new Intent(direct ? Intent.ACTION_CALL : Intent.ACTION_DIAL, Uri.fromParts("tel", number, null));
    }

    static void cancelThread(Context c, long thread) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null && thread > 0) nm.cancel(TAG_SMS, (int) thread);
    }

    static void cancelCalls(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        try {
            for (StatusBarNotification s : nm.getActiveNotifications()) {
                if (TAG_CALL.equals(s.getTag())) nm.cancel(TAG_CALL, s.getId());
            }
        } catch (RuntimeException ignored) {
        }
    }
}
