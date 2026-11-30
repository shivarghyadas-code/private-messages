package com.shivarghya.messages;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Phone number → contact name, cached. Bank sender IDs like "VM-SBIUPI-S" → "SBIUPI". */
final class Contacts {
    private Contacts() {}

    private static final Map<String, String> CACHE = new ConcurrentHashMap<>();
    private static final Pattern PHONE = Pattern.compile("^[+0-9 ()\\-]{3,}$");
    private static final Pattern DLT = Pattern.compile("^[A-Za-z]{2}-([A-Za-z0-9]{2,12})(?:-[A-Za-z])?$");

    static boolean looksLikePhone(String n) {
        if (n == null) return false;
        if (!PHONE.matcher(n.trim()).matches()) return false;
        return digits(n).length() >= 7;   // short codes like "56161" cannot be replied to reliably
    }

    static String digits(String n) {
        if (n == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char ch = n.charAt(i);
            if (ch >= '0' && ch <= '9') b.append(ch);
        }
        return b.toString();
    }

    /** Last 10 digits (Indian mobile number without +91 / 0). */
    static String last10(String n) {
        String d = digits(n);
        return d.length() > 10 ? d.substring(d.length() - 10) : d;
    }

    static String name(Context c, String number) {
        if (number == null || number.trim().isEmpty()) return "Unknown";
        String hit = CACHE.get(number);
        if (hit != null) return hit.isEmpty() ? pretty(number) : hit;
        String name = null;
        if (looksLikePhone(number)
                && c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            Uri u = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
            try (Cursor cur = c.getContentResolver().query(u,
                    new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null)) {
                if (cur != null && cur.moveToFirst()) name = cur.getString(0);
            } catch (RuntimeException ignored) {
            }
        }
        CACHE.put(number, name == null ? "" : name);
        return name == null || name.isEmpty() ? pretty(number) : name;
    }

    /** True if this number is saved in the phone's contacts. */
    static boolean isSaved(Context c, String number) {
        if (!looksLikePhone(number)) return false;
        name(c, number);                        // fills the cache
        String hit = CACHE.get(number);
        return hit != null && !hit.isEmpty();
    }

    static String pretty(String number) {
        String n = number.trim();
        Matcher m = DLT.matcher(n);
        if (m.matches()) return m.group(1).toUpperCase(java.util.Locale.ROOT);
        return n;
    }

    static void clear() {
        CACHE.clear();
    }
}
