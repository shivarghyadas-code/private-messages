package com.shivarghya.messages;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.CallLog;

import java.util.ArrayList;
import java.util.List;

/** Missed calls from the phone's call log. */
final class Calls {
    private Calls() {}

    static final class Call {
        long id, date;
        String number, name;
        boolean isNew;
        int times = 1;      // repeated missed calls from the same number in a row
    }

    static boolean canRead(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED;
    }

    private static final String[] PROJ = {CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.NEW};
    private static final String MISSED = CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE;

    static List<Call> missed(Context c, int limit) {
        List<Call> out = new ArrayList<>();
        if (!canRead(c)) return out;
        try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI, PROJ, MISSED, null,
                CallLog.Calls.DEFAULT_SORT_ORDER)) {
            if (cur == null) return out;
            Call prev = null;
            while (cur.moveToNext() && out.size() < limit) {
                Call k = row(cur);
                if (prev != null && same(prev.number, k.number) && prev.date - k.date < 6 * 3600_000L) {
                    prev.times++;            // "3 missed calls" instead of three rows
                    prev.isNew |= k.isNew;
                    continue;
                }
                out.add(k);
                prev = k;
            }
        } catch (RuntimeException ignored) {
        }
        return out;
    }

    static int newCount(Context c) {
        if (!canRead(c)) return 0;
        try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI, new String[]{CallLog.Calls._ID},
                MISSED + " AND " + CallLog.Calls.NEW + "=1", null, null)) {
            return cur == null ? 0 : cur.getCount();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static Call row(Cursor cur) {
        Call k = new Call();
        k.id = cur.getLong(0);
        k.number = cur.getString(1);
        if (k.number == null || k.number.isEmpty()) k.number = "Private number";
        k.date = cur.getLong(2);
        k.isNew = cur.getInt(3) != 0;
        return k;
    }

    private static boolean same(String a, String b) {
        if (a == null || b == null) return false;
        String x = Contacts.last10(a), y = Contacts.last10(b);
        return !x.isEmpty() ? x.equals(y) : a.equals(b);
    }

    /** Called after the phone stops ringing: notify about a missed call we haven't notified yet. */
    static synchronized void notifyNewMissed(Context c) {
        if (!canRead(c)) return;
        SharedPreferences p = c.getSharedPreferences("calls", Context.MODE_PRIVATE);
        long lastId = p.getLong("lastNotified", 0);
        Call latest = null;
        try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI, PROJ, MISSED, null,
                CallLog.Calls.DEFAULT_SORT_ORDER)) {
            if (cur != null && cur.moveToFirst()) latest = row(cur);
        } catch (RuntimeException ignored) {
        }
        if (latest == null || latest.id <= lastId) return;
        p.edit().putLong("lastNotified", latest.id).apply();
        if (System.currentTimeMillis() - latest.date > 5 * 60_000L) return;   // old call, not this ring
        Notif.missedCall(c, latest.number, latest.date);
    }

    /** "Clear missed calls" button. Needs WRITE_CALL_LOG. Returns how many, or -1 if not allowed. */
    static int clearMissed(Context c) {
        if (c.checkSelfPermission(Manifest.permission.WRITE_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return -1;
        try {
            return c.getContentResolver().delete(CallLog.Calls.CONTENT_URI, MISSED, null);
        } catch (RuntimeException e) {
            return 0;
        }
    }
}
