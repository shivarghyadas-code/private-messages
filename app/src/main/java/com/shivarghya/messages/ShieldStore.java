package com.shivarghya.messages;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Fraud SMS blocked by Power Shield: kept here (not in the inbox) for 60 days so a mistake can be undone. */
final class ShieldStore {
    private ShieldStore() {}

    private static final int MAX = 300;
    private static final long KEEP_MS = 60L * 24 * 3600_000L;

    static final class Item {
        long id, time;
        String sender, body, reason;
        int subId = -1;
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("shield_store", Context.MODE_PRIVATE);
    }

    static synchronized void add(Context c, String sender, String body, long time, String reason, int subId) {
        List<Item> list = load(c);
        for (Item i : list) if (i.time == time && i.body.equals(body)) return;
        Item it = new Item();
        it.id = System.nanoTime();
        it.sender = sender;
        it.body = body;
        it.time = time;
        it.reason = reason;
        it.subId = subId;
        list.add(0, it);
        while (list.size() > MAX) list.remove(list.size() - 1);
        save(c, list);
        sp(c).edit().putInt("total", sp(c).getInt("total", 0) + 1).apply();
    }

    static synchronized List<Item> load(Context c) {
        List<Item> out = new ArrayList<>();
        long from = System.currentTimeMillis() - KEEP_MS;
        try {
            JSONArray a = new JSONArray(sp(c).getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject j = a.getJSONObject(i);
                Item it = new Item();
                it.id = j.getLong("i");
                it.sender = j.optString("s");
                it.body = j.optString("b");
                it.time = j.getLong("t");
                it.reason = j.optString("r");
                it.subId = j.optInt("u", -1);
                if (it.time >= from) out.add(it);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void save(Context c, List<Item> list) {
        JSONArray a = new JSONArray();
        try {
            for (Item it : list) {
                a.put(new JSONObject().put("i", it.id).put("s", it.sender).put("b", it.body)
                        .put("t", it.time).put("r", it.reason).put("u", it.subId));
            }
        } catch (Exception ignored) {
        }
        sp(c).edit().putString("list", a.toString()).apply();
    }

    static synchronized void remove(Context c, long id) {
        List<Item> list = load(c);
        list.removeIf(i -> i.id == id);
        save(c, list);
    }

    static synchronized int clear(Context c) {
        int n = load(c).size();
        save(c, new ArrayList<>());
        return n;
    }

    /** All-time number of fraud SMS blocked. */
    static int total(Context c) {
        return sp(c).getInt("total", 0);
    }
}
