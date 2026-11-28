package com.shivarghya.messages;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * OTPs caught from other apps' notifications. Kept only on this phone, only for 24 hours,
 * at most 40 — an old OTP is useless and should not lie around.
 */
final class OtpStore {
    private OtpStore() {}

    static final long KEEP_MS = 24 * 3600_000L;
    private static final int MAX = 40;

    static final class Otp {
        String code, app, pkg, text;
        long time;
        boolean sms;
    }

    /** Set by the open home screen so a new OTP appears at once. */
    static volatile Runnable listener;

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("otp", Context.MODE_PRIVATE);
    }

    static synchronized void add(Context c, String code, String app, String pkg, String text, long time) {
        List<Otp> list = load(c);
        for (Otp o : list) {
            // Same code again within 10 minutes (notification updated / re-posted) → ignore
            if (o.code.equals(code) && Math.abs(o.time - time) < 10 * 60_000L) return;
        }
        Otp o = new Otp();
        o.code = code;
        o.app = app;
        o.pkg = pkg;
        o.text = text.length() > 300 ? text.substring(0, 300) : text;
        o.time = time;
        list.add(0, o);
        while (list.size() > MAX) list.remove(list.size() - 1);
        save(c, list);
        Runnable l = listener;
        if (l != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(l);
    }

    /** Newest first, only from the last 24 h and after the last "Clear". */
    static synchronized List<Otp> load(Context c) {
        List<Otp> out = new ArrayList<>();
        long from = Math.max(System.currentTimeMillis() - KEEP_MS, clearedAt(c));
        try {
            JSONArray a = new JSONArray(sp(c).getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject j = a.getJSONObject(i);
                Otp o = new Otp();
                o.code = j.getString("c");
                o.app = j.optString("a");
                o.pkg = j.optString("p");
                o.text = j.optString("t");
                o.time = j.getLong("w");
                if (o.time >= from) out.add(o);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void save(Context c, List<Otp> list) {
        JSONArray a = new JSONArray();
        try {
            for (Otp o : list) {
                a.put(new JSONObject().put("c", o.code).put("a", o.app).put("p", o.pkg)
                        .put("t", o.text).put("w", o.time));
            }
        } catch (Exception ignored) {
        }
        sp(c).edit().putString("list", a.toString()).apply();
    }

    static long clearedAt(Context c) {
        return sp(c).getLong("clearedAt", 0);
    }

    /** "Clear" button: hides every OTP received so far (from SMS and from apps). */
    static synchronized int clear(Context c) {
        int n = load(c).size();
        sp(c).edit().putString("list", "[]").putLong("clearedAt", System.currentTimeMillis()).apply();
        return n;
    }
}
