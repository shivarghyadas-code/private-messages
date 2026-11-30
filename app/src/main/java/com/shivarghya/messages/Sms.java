package com.shivarghya.messages;

import android.Manifest;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Telephony;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reading and writing the phone's SMS store (the same one every SMS app uses). */
final class Sms {
    private Sms() {}

    static boolean isDefault(Context c) {
        try {
            return c.getPackageName().equals(Telephony.Sms.getDefaultSmsPackage(c));
        } catch (RuntimeException e) {
            return false;
        }
    }

    static boolean canRead(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    /** One message. */
    static final class Msg {
        long id, thread, date;
        String address, body, name;
        int type, subId;
        boolean read;
        Bank.Info info;   // only for bank messages
        Shield.Verdict shield;
        boolean incoming() { return type == Telephony.Sms.MESSAGE_TYPE_INBOX; }
    }

    /** One conversation (all messages with one number / sender). */
    static final class Conv {
        long id, date;
        String address, snippet, name;
        int unread, lastType;
        boolean bank;
        Bank.Info info;
        Shield.Verdict shield;
    }

    private static final String[] PROJ = {
            Telephony.Sms._ID, Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY,
            Telephony.Sms.DATE, Telephony.Sms.READ, Telephony.Sms.TYPE, Telephony.Sms.SUBSCRIPTION_ID};

    private static Msg row(Cursor c) {
        Msg m = new Msg();
        m.id = c.getLong(0);
        m.thread = c.getLong(1);
        m.address = c.getString(2);
        m.body = c.getString(3);
        if (m.body == null) m.body = "";
        m.date = c.getLong(4);
        m.read = c.getInt(5) != 0;
        m.type = c.getInt(6);
        m.subId = c.isNull(7) ? -1 : c.getInt(7);
        return m;
    }

    /** All conversations, newest first. */
    static List<Conv> conversations(Context c) {
        List<Conv> out = new ArrayList<>();
        Map<Long, Conv> byThread = new HashMap<>();
        try (Cursor cur = c.getContentResolver().query(Telephony.Sms.CONTENT_URI, PROJ,
                Telephony.Sms.TYPE + "!=" + Telephony.Sms.MESSAGE_TYPE_DRAFT, null,
                Telephony.Sms.DEFAULT_SORT_ORDER)) {
            if (cur == null) return out;
            while (cur.moveToNext()) {
                Msg m = row(cur);
                Conv cv = byThread.get(m.thread);
                if (cv == null) {
                    cv = new Conv();
                    cv.id = m.thread;
                    cv.address = m.address;
                    cv.snippet = m.body;
                    cv.date = m.date;
                    cv.lastType = m.type;
                    cv.bank = Bank.isBank(m.address, m.body);
                    if (cv.bank) cv.info = Bank.info(m.body);
                    byThread.put(m.thread, cv);
                    out.add(cv);
                } else if (cv.address == null && m.address != null) {
                    cv.address = m.address;
                }
                if (!m.read && m.incoming()) cv.unread++;
            }
        }
        return out;
    }

    /** Messages of one conversation, oldest first. */
    static List<Msg> messages(Context c, long thread) {
        List<Msg> out = new ArrayList<>();
        try (Cursor cur = c.getContentResolver().query(Telephony.Sms.CONTENT_URI, PROJ,
                Telephony.Sms.THREAD_ID + "=? AND " + Telephony.Sms.TYPE + "!=" + Telephony.Sms.MESSAGE_TYPE_DRAFT,
                new String[]{String.valueOf(thread)}, Telephony.Sms.DATE + " ASC")) {
            if (cur == null) return out;
            while (cur.moveToNext()) out.add(row(cur));
        }
        return out;
    }

    /** Bank messages from the inbox, newest first. */
    static List<Msg> bankMessages(Context c, int limit) {
        List<Msg> out = new ArrayList<>();
        try (Cursor cur = c.getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI, PROJ, null, null,
                Telephony.Sms.DEFAULT_SORT_ORDER)) {
            if (cur == null) return out;
            int scanned = 0;
            while (cur.moveToNext() && out.size() < limit && scanned++ < 20000) {
                Msg m = row(cur);
                if (!Bank.isBank(m.address, m.body)) continue;
                m.info = Bank.info(m.body);
                out.add(m);
            }
        }
        return out;
    }

    static int unreadCount(Context c) {
        try (Cursor cur = c.getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI,
                new String[]{Telephony.Sms._ID}, Telephony.Sms.READ + "=0", null, null)) {
            return cur == null ? 0 : cur.getCount();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Thread id of an existing chat with this number, or -1. */
    static long findThread(Context c, String address) {
        if (address == null) return -1;
        String key = Contacts.looksLikePhone(address) ? "%" + Contacts.last10(address) : address;
        String sel = Contacts.looksLikePhone(address)
                ? Telephony.Sms.ADDRESS + " LIKE ?" : Telephony.Sms.ADDRESS + " = ?";
        try (Cursor cur = c.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                new String[]{Telephony.Sms.THREAD_ID}, sel, new String[]{key},
                Telephony.Sms.DEFAULT_SORT_ORDER)) {
            if (cur != null && cur.moveToFirst()) return cur.getLong(0);
        } catch (RuntimeException ignored) {
        }
        return -1;
    }

    /** Incoming SMS → phone's inbox. Only the default SMS app may (and must) do this. */
    static Uri saveIncoming(Context c, String address, String body, long sentAt, int subId, String smsc) {
        ContentValues v = new ContentValues();
        v.put(Telephony.Sms.ADDRESS, address);
        v.put(Telephony.Sms.BODY, body);
        v.put(Telephony.Sms.DATE, System.currentTimeMillis());
        v.put(Telephony.Sms.DATE_SENT, sentAt);
        v.put(Telephony.Sms.READ, 0);
        v.put(Telephony.Sms.SEEN, 0);
        v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX);
        if (subId >= 0) v.put(Telephony.Sms.SUBSCRIPTION_ID, subId);
        if (smsc != null) v.put(Telephony.Sms.SERVICE_CENTER, smsc);
        try {
            return c.getContentResolver().insert(Telephony.Sms.Inbox.CONTENT_URI, v);
        } catch (RuntimeException e) {
            return null;
        }
    }

    static long threadOf(Context c, Uri msg) {
        if (msg == null) return -1;
        try (Cursor cur = c.getContentResolver().query(msg, new String[]{Telephony.Sms.THREAD_ID},
                null, null, null)) {
            if (cur != null && cur.moveToFirst()) return cur.getLong(0);
        } catch (RuntimeException ignored) {
        }
        return -1;
    }

    static void markRead(Context c, long thread) {
        if (thread <= 0 || !isDefault(c)) return;
        ContentValues v = new ContentValues();
        v.put(Telephony.Sms.READ, 1);
        v.put(Telephony.Sms.SEEN, 1);
        try {
            c.getContentResolver().update(Telephony.Sms.CONTENT_URI, v,
                    Telephony.Sms.THREAD_ID + "=? AND (" + Telephony.Sms.READ + "=0 OR " + Telephony.Sms.SEEN + "=0)",
                    new String[]{String.valueOf(thread)});
        } catch (RuntimeException ignored) {
        }
    }

    static boolean deleteThread(Context c, long thread) {
        if (!isDefault(c)) return false;
        try {
            return c.getContentResolver().delete(
                    ContentUris.withAppendedId(Telephony.Sms.Conversations.CONTENT_URI, thread), null, null) > 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static boolean deleteMessage(Context c, long id) {
        if (!isDefault(c)) return false;
        try {
            return c.getContentResolver().delete(
                    ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, id), null, null) > 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---- Clear buttons (only possible as the default SMS app) ----

    /** Deletes all SMS, or only those older than {@code before} (ms) if before > 0. Returns how many. */
    static int clearAll(Context c, long before) {
        if (!isDefault(c)) return -1;
        try {
            return before > 0
                    ? c.getContentResolver().delete(Telephony.Sms.CONTENT_URI, Telephony.Sms.DATE + " < ?",
                            new String[]{String.valueOf(before)})
                    : c.getContentResolver().delete(Telephony.Sms.CONTENT_URI, null, null);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Deletes bank messages (all, or older than {@code before} if > 0). Returns how many. */
    static int clearBank(Context c, long before) {
        if (!isDefault(c)) return -1;
        List<Long> ids = new ArrayList<>();
        String sel = before > 0 ? Telephony.Sms.DATE + " < " + before : null;
        try (Cursor cur = c.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                new String[]{Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY}, sel, null, null)) {
            if (cur != null) {
                while (cur.moveToNext()) {
                    if (Bank.isBank(cur.getString(1), cur.getString(2))) ids.add(cur.getLong(0));
                }
            }
        } catch (RuntimeException e) {
            return 0;
        }
        int done = 0;
        for (int i = 0; i < ids.size(); i += 300) {
            StringBuilder in = new StringBuilder();
            for (int j = i; j < Math.min(ids.size(), i + 300); j++) {
                if (in.length() > 0) in.append(',');
                in.append(ids.get(j));
            }
            try {
                done += c.getContentResolver().delete(Telephony.Sms.CONTENT_URI,
                        Telephony.Sms._ID + " IN (" + in + ")", null);
            } catch (RuntimeException ignored) {
            }
        }
        return done;
    }

    /** OTPs from SMS received since {@code from} (for the OTP tab). */
    static List<OtpStore.Otp> recentOtps(Context c, long from) {
        List<OtpStore.Otp> out = new ArrayList<>();
        try (Cursor cur = c.getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI,
                new String[]{Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE},
                Telephony.Sms.DATE + " >= ?", new String[]{String.valueOf(from)}, Telephony.Sms.DEFAULT_SORT_ORDER)) {
            if (cur == null) return out;
            while (cur.moveToNext()) {
                String body = cur.getString(1);
                String code = Bank.otp(body);
                if (code == null) continue;
                OtpStore.Otp o = new OtpStore.Otp();
                o.code = code;
                o.app = Contacts.name(c, cur.getString(0));
                o.text = body;
                o.time = cur.getLong(2);
                o.sms = true;
                out.add(o);
            }
        } catch (RuntimeException ignored) {
        }
        return out;
    }

    // ---- Power Shield ----

    /** "Not fraud": put a blocked SMS back into the inbox with its original time. */
    static boolean restore(Context c, String address, String body, long time, int subId) {
        if (!isDefault(c)) return false;
        ContentValues v = new ContentValues();
        v.put(Telephony.Sms.ADDRESS, address);
        v.put(Telephony.Sms.BODY, body);
        v.put(Telephony.Sms.DATE, time);
        v.put(Telephony.Sms.READ, 1);
        v.put(Telephony.Sms.SEEN, 1);
        v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX);
        if (subId >= 0) v.put(Telephony.Sms.SUBSCRIPTION_ID, subId);
        try {
            return c.getContentResolver().insert(Telephony.Sms.Inbox.CONTENT_URI, v) != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Scan the whole inbox: move every fraud SMS out of it into Power Shield. Returns how many. */
    static int scanForFraud(Context c) {
        if (!isDefault(c)) return -1;
        int moved = 0;
        List<long[]> del = new ArrayList<>();
        try (Cursor cur = c.getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI,
                new String[]{Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE,
                        Telephony.Sms.SUBSCRIPTION_ID}, null, null, Telephony.Sms.DEFAULT_SORT_ORDER)) {
            if (cur == null) return 0;
            while (cur.moveToNext()) {
                String a = cur.getString(1), b = cur.getString(2);
                Shield.Verdict v = Shield.check(c, a, b);
                if (v.level != Shield.BLOCK) continue;
                ShieldStore.add(c, a, b, cur.getLong(3), v.reason, cur.isNull(4) ? -1 : cur.getInt(4));
                del.add(new long[]{cur.getLong(0)});
            }
        } catch (RuntimeException e) {
            return 0;
        }
        for (long[] id : del) if (deleteMessage(c, id[0])) moved++;
        return moved;
    }
}
