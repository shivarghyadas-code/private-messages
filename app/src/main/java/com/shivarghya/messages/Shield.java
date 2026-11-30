package com.shivarghya.messages;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Power Shield: spots fraud SMS (fake e-challan, KYC / account block, electricity cut, parcel,
 * prize, refund, "money sent by mistake", job / loan offers, APK links) without any internet.
 *
 * Rules of thumb it relies on:
 *  - Banks, government, electricity boards and couriers NEVER send SMS from a 10-digit phone number.
 *  - Real ones link only to their own official websites (….gov.in, sbi.co.in …).
 *  - A link to an .apk file in an SMS is always dangerous.
 */
final class Shield {
    private Shield() {}

    static final int OK = 0, WARN = 1, BLOCK = 2;

    static final class Verdict {
        final int level;
        final String reason;

        Verdict(int level, String reason) {
            this.level = level;
            this.reason = reason;
        }
    }

    static final Verdict SAFE = new Verdict(OK, null);

    private static final int CI = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    // ---- scam topics: {pattern, reason} ----
    private static final Object[][] TOPICS = {
            {Pattern.compile("e-?\\s?challan|\\bchallan|traffic (fine|violation|police|rule)|\\brto\\b|\\bvahan\\b|parivahan|fastag|vehicle (number|no)", CI),
                    "Fake e-challan / traffic fine"},
            {Pattern.compile("\\bkyc\\b|pan\\s?(card)?\\s?(is )?(not )?(update|link|verif)|aadha+r\\s?(card)?\\s?(update|link|verif)"
                    + "|(account|a/c|yono|card|sim|wallet)\\s?(will be|has been|is|got)?\\s?(blocked|suspended|closed|deactivated|frozen|on hold)"
                    + "|(blocked|suspended|deactivated) (today|tonight|within)|update your (pan|kyc|aadha+r)", CI),
                    "Fake KYC / account block"},
            {Pattern.compile("electricity|bijli|power (supply|connection|line)|(will be|be) disconnect|disconnect(ed|ion)? (tonight|today|at)"
                    + "|light (will be )?cut|last month('?s)? bill (was )?not (update|paid)|electric(ity)? (officer|department)", CI),
                    "Fake electricity bill"},
            {Pattern.compile("\\bparcel|courier|shipment|consignment|package (is )?(on hold|pending|undeliver|returned)"
                    + "|deliver(y)? (failed|attempt|unsuccessful)|address (is )?(incomplete|incorrect|wrong|invalid)|india ?post|re-?schedule (your )?delivery", CI),
                    "Fake parcel / courier"},
            {Pattern.compile("lottery|lucky (draw|winner|customer)|you (have )?won|\\bwon (rs|₹|inr|a |an |the )|\\bprize\\b|\\bkbc\\b|jackpot"
                    + "|reward points? (will )?(expir|redeem|lapse)|redeem (your )?(reward )?points|points (worth|of) (rs|₹)|gift (card|voucher) (of|worth)", CI),
                    "Fake prize / reward"},
            {Pattern.compile("(income ?tax|it|gst) refund|refund (of (rs|₹|inr)|is approved|has been approved|is pending|is initiated)|claim (your )?refund", CI),
                    "Fake refund"},
            {Pattern.compile("part[- ]?time|work from home|\\bwfh\\b|earn (upto |up to )?(rs\\.?|₹|inr)?\\s?\\d[\\d,]*.{0,25}(per|a|/)\\s?(day|daily|hour|week)"
                    + "|daily (income|earning|salary)|(youtube|instagram) (like|task)|task (job|based)|simple task|hiring.{0,30}(home|online|mobile)", CI),
                    "Fake job / earn money"},
            {Pattern.compile("instant (personal )?loan|loan (is |has been )?(approved|sanctioned|disbursed)|pre-?approved (personal )?loan|loan of (rs|₹|inr)", CI),
                    "Instant loan scam"},
            {Pattern.compile("(share|send|tell|forward)\\s+(me\\s+)?(the\\s+|your\\s+)?(otp|code|pin)\\b|otp (sent|came|went) (to you )?by mistake", CI),
                    "Someone asking for your OTP"},
    };

    private static final Set<String> ALWAYS_SCAM = new HashSet<>(java.util.Arrays.asList(
            "Fake job / earn money", "Instant loan scam", "Fake prize / reward", "Someone asking for your OTP"));

    private static final Pattern MISTAKE = Pattern.compile(
            "by mistake|mistakenly|wrongly (sent|transferred|credited)|accidentally|galti se|bhul(e|o)? (kore|se)|"
                    + "please return|pls return|kindly return|return (the |my )?(money|amount|payment)|send (it |the money )?back", CI);

    private static final Pattern APK = Pattern.compile("\\.apk\\b", CI);

    private static final Pattern URL = Pattern.compile(
            "(?:https?://|www\\.)[^\\s]+|\\b(?:[a-z0-9-]+\\.)+(?:com|in|net|org|co|xyz|top|online|site|info|live|cc|me|ly|link|vip|club"
                    + "|shop|app|icu|buzz|life|today|store|tk|ml|ga|cf|gq|pw|ink|lol|sbs|cfd|bond|win|click|cyou|monster|rest|gd|at|to|io)"
                    + "(?:/[^\\s]*)?", CI);

    /** Official websites a real SMS may link to (the host must end with one of these). */
    private static final String[] OFFICIAL = {
            ".gov.in", ".nic.in", ".sbi", "sbi.co.in", "onlinesbi.com", "pnbindia.in", "pnb.co.in", "npci.org.in", "rbi.org.in",
            "bhimupi.org.in", "uidai.gov.in", "incometax.gov.in", "indiapost.gov.in", "wbsedcl.in", "cesc.co.in",
            "irctc.co.in", "hdfcbank.com", "icicibank.com", "axisbank.com", "kotak.com", "bankofbaroda.in",
            "unionbankofindia.co.in", "canarabank.com", "amazon.in", "flipkart.com", "jio.com", "airtel.in", "myvi.in",
            "paytm.com", "phonepe.com", "google.com", "youtube.com", "lic.in", "licindia.in", "epfindia.gov.in"};

    private static final String[] SHORTENERS = {"bit.ly", "tinyurl", "cutt.ly", "rb.gy", "is.gd", "t.ly", "shorturl",
            "goo.gl", "tiny.cc", "s.id", "rebrand.ly", "ow.ly", "t.co", "short.gy", "v.gd", "qr.ae"};

    // ---------------------------------------------------------------- on/off & trusted senders

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("shield", Context.MODE_PRIVATE);
    }

    static boolean on(Context c) {
        return sp(c).getBoolean("on", true);
    }

    static void setOn(Context c, boolean on) {
        sp(c).edit().putBoolean("on", on).apply();
    }

    private static String key(String sender) {
        if (sender == null) return "";
        String d = Contacts.last10(sender);
        return d.length() >= 7 ? d : sender.trim().toUpperCase(Locale.ROOT);
    }

    /** "Not fraud" → never block this sender again. */
    static void trust(Context c, String sender) {
        Set<String> s = new HashSet<>(sp(c).getStringSet("trusted", new HashSet<>()));
        s.add(key(sender));
        sp(c).edit().putStringSet("trusted", s).apply();
    }

    static boolean trusted(Context c, String sender) {
        return sp(c).getStringSet("trusted", new HashSet<>()).contains(key(sender));
    }

    // ---------------------------------------------------------------- the check

    static Verdict check(Context c, String sender, String body) {
        if (body == null || body.trim().isEmpty() || sender == null) return SAFE;
        if (c != null && trusted(c, sender)) return SAFE;
        String text = CreditParser.stripWarnings(body.replace('\n', ' '));

        boolean phone = isPhoneSender(sender);
        boolean contact = phone && c != null && Contacts.isSaved(c, sender);
        boolean apk = APK.matcher(text).find();
        boolean badLink = hasUnofficialLink(text);
        String topic = topic(text);

        if (apk) return new Verdict(contact ? WARN : BLOCK, "Dangerous app (APK) link");

        if (contact) {
            // Saved contacts are shown, but warned about if the text looks like a scam (their phone may be hacked).
            if (topic != null && badLink) return new Verdict(WARN, topic);
            return SAFE;
        }

        if (phone) {
            if (MISTAKE.matcher(text).find() && mentionsMoney(text)) return new Verdict(BLOCK, "Money \u201csent by mistake\u201d scam");
            if (CreditParser.parse(text) > 0 || looksLikeBankAlert(text))
                return new Verdict(BLOCK, "Fake bank SMS from a phone number");
            if (topic != null) {
                // Scam style: a link, a number to call, or "Dear customer … immediately / tonight".
                // A plain chat from an unknown person that only mentions a parcel is just warned about.
                boolean scammy = badLink || PHONE_IN_TEXT.matcher(text).find() || URGENT.matcher(text).find()
                        || ALWAYS_SCAM.contains(topic);   // nobody innocently sends these from a phone number
                return new Verdict(scammy ? BLOCK : WARN, topic);
            }
            if (badLink) return new Verdict(WARN, "Link from an unknown number");
            return SAFE;
        }

        // Company / bank sender ID (VM-XXXXXX): block only a scam topic together with an unofficial link.
        if (topic != null && badLink) return new Verdict(BLOCK, topic);
        return SAFE;
    }

    /** A personal number (10 digits / +91…), not a registered company sender ID. */
    static boolean isPhoneSender(String sender) {
        String s = sender.trim();
        if (s.matches(".*[A-Za-z].*")) return false;
        return Contacts.digits(s).length() >= 8;
    }

    private static String topic(String text) {
        for (Object[] t : TOPICS) {
            if (((Pattern) t[0]).matcher(text).find()) return (String) t[1];
        }
        return null;
    }

    private static final Pattern PHONE_IN_TEXT = Pattern.compile("(?<!\\d)(?:\\+?91[- ]?)?[6-9]\\d{4}[- ]?\\d{5}(?!\\d)");
    private static final Pattern URGENT = Pattern.compile(
            "immediately|urgent|tonight|today itself|within \\d+ ?(hours?|hrs?|minutes?|mins?)|last (date|day|chance|warning|reminder)"
                    + "|dear (customer|consumer|user|sir|madam|citizen|valued)|click (here|the link|below|on)|call (now|us|on|at)|contact (our|immediately|now)", CI);

    private static final Pattern MONEY = Pattern.compile("(₹|\\brs\\.?|\\binr)\\s?\\d|\\d\\s?(rupees|rs\\b|/-)|\\bpaid\\b|\\bsent\\b|credited|transferred", CI);
    private static final Pattern BANK_ALERT = Pattern.compile("\\b(a/c|acct|account)\\b.{0,40}\\b(credited|debited)\\b|avl\\.? bal|available balance", CI);

    private static boolean mentionsMoney(String t) {
        return MONEY.matcher(t).find();
    }

    private static boolean looksLikeBankAlert(String t) {
        return BANK_ALERT.matcher(t).find();
    }

    static boolean hasUnofficialLink(String text) {
        Matcher m = URL.matcher(text);
        while (m.find()) {
            String host = host(m.group());
            if (host.isEmpty()) continue;
            boolean shortener = false;
            for (String s : SHORTENERS) if (host.equals(s) || host.endsWith("." + s) || host.startsWith(s)) shortener = true;
            if (shortener) return true;
            boolean official = false;
            for (String o : OFFICIAL) {
                if (o.startsWith(".") ? host.endsWith(o) : (host.equals(o) || host.endsWith("." + o))) official = true;
            }
            if (!official) return true;
        }
        return false;
    }

    private static String host(String url) {
        String u = url.toLowerCase(Locale.ROOT).replaceFirst("^https?://", "");
        int cut = u.length();
        for (char ch : new char[]{'/', '?', '#', ':'}) {
            int i = u.indexOf(ch);
            if (i >= 0 && i < cut) cut = i;
        }
        u = u.substring(0, cut);
        while (u.endsWith(".") || u.endsWith(",") || u.endsWith(")")) u = u.substring(0, u.length() - 1);
        if (u.startsWith("www.")) u = u.substring(4);
        return u;
    }
}
