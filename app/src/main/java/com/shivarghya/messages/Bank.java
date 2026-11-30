package com.shivarghya.messages;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Is this SMS from a bank? Credit or debit, how much, and any OTP in it. */
final class Bank {
    private Bank() {}

    private static final int CI = Pattern.CASE_INSENSITIVE;

    /** Sender has a letter in it → company / bank sender ID, not a person's phone number. */
    private static final Pattern ALPHA_SENDER = Pattern.compile("^(?=.*[A-Za-z])[A-Za-z0-9\\- ]{3,20}$");

    private static final Pattern DLT = Pattern.compile("^[A-Za-z]{2}-([A-Za-z0-9]{2,12})(?:-[A-Za-z])?$");

    /** Bank names as they appear in Indian SMS sender IDs (VM-SBIUPI, AD-PNBSMS, JD-HDFCBK …). */
    private static final Pattern BANK_HEADER = Pattern.compile(
            "SBI|YONO|PNB|HDFC|ICICI|AXIS|KOTAK|KMB|BOB|BARODA|BOI|BOIIND|UNIONB|UBOI|CANBNK|CANARA|CNRB|IDBI"
                    + "|YESBNK|YESBK|INDUS|IDFC|UCO|CBOI|CENTBK|IOB|INDBNK|INDIAN|PSB|BANDHN|FEDBNK|RBL"
                    + "|AUBANK|DBS|SCBANK|CITI|HSBC|PYTMBK|PAYTMB|AIRBNK|FINOBK|IPPB|JKB|KVB|CUB|TMB"
                    + "|SIB|DCB|EQUITAS|UJJIVN|ESAF|BHIM|NPCI|UPI|BANK|BNK|BK$", CI);

    /** Words that only bank / account messages use. */
    private static final Pattern ACCOUNT_WORDS = Pattern.compile(
            "\\b(a/c|a/c\\.|acct|account|ac no|upi|imps|neft|rtgs|debit card|credit card|atm|avl bal|available balance)\\b", CI);

    static boolean isBank(String sender, String body) {
        if (sender == null) return false;
        String s = sender.trim();
        if (!ALPHA_SENDER.matcher(s).matches()) return false;      // a real phone number → personal SMS
        String header = s;
        Matcher m = DLT.matcher(s);
        if (m.matches()) header = m.group(1);
        if (BANK_HEADER.matcher(header).find()) return true;
        return body != null && ACCOUNT_WORDS.matcher(body).find() && CreditParser.amountOnly(body) > 0;
    }

    static final class Info {
        final String kind;   // CREDIT, DEBIT, IGNORED, UNKNOWN, NONE
        final long paise;
        final String otp;

        Info(String kind, long paise, String otp) {
            this.kind = kind;
            this.paise = paise;
            this.otp = otp;
        }

        boolean credit() { return "CREDIT".equals(kind) && paise > 0; }

        boolean debit() { return "DEBIT".equals(kind) && paise > 0; }

        /** "+ ₹500 credited", "− ₹200 debited", "OTP 123456" or null. */
        String label() {
            if (otp != null) return "OTP  " + otp;
            if (credit()) return "+ " + rupees(paise) + " credited";
            if (debit()) return "− " + rupees(paise) + " debited";
            return null;
        }

        int color() {
            if (otp != null) return Ui.ORANGE;
            return credit() ? Ui.GREEN : Ui.RED;
        }
    }

    static Info info(String body) {
        String b = body == null ? "" : body;
        return new Info(CreditParser.classify(b), CreditParser.amountOnly(b), otp(b));
    }

    // ---- OTP ----

    private static final Pattern OTP_WORD = Pattern.compile(
            "\\b(otp|one[ -]?time[ -]?password|verification code|security code|passcode|auth(?:entication)? code"
                    + "|login code|(?<!pin |promo |coupon |postal |referral |zip |gift )code)\\b", CI);
    /**
     * The code: 4–8 digits standing alone, "123-456" / "123 456" (WhatsApp, Telegram), or "G-123456" (Google).
     * Not part of an amount, date, time, account or reference number.
     */
    private static final Pattern OTP_NUM = Pattern.compile(
            "(?:(?<=\\b[A-Za-z]-)|(?<![\\w.,/:\\-]))(\\d{3}[- ]\\d{3}|\\d{4,8})(?![\\w,/:\\-]|\\.\\d)");

    static String otp(String text) {
        if (text == null) return null;
        String body = CreditParser.stripWarnings(text);   // "Never share your OTP" is not an OTP message
        Matcher w = OTP_WORD.matcher(body);
        if (!w.find()) return null;
        Matcher n = OTP_NUM.matcher(body);
        String before = null;
        while (n.find()) {
            if (isMoney(body, n.start())) continue;
            String code = n.group(1).replace("-", "").replace(" ", "");
            if (n.start() >= w.end()) return code;   // the code right after the word "OTP"
            before = code;
        }
        return before;
    }

    private static boolean isMoney(String body, int start) {
        String pre = body.substring(Math.max(0, start - 5), start).toLowerCase(Locale.ROOT);
        return pre.contains("rs") || pre.contains("₹") || pre.contains("inr");
    }

    // ---- ₹ formatting, Indian style: ₹12,34,567.50 ----

    static String rupees(long paise) {
        long r = paise / 100;
        int p = (int) (paise % 100);
        return "₹" + group(r) + (p > 0 ? "." + String.format(Locale.US, "%02d", p) : "");
    }

    private static String group(long n) {
        String s = Long.toString(n);
        if (s.length() <= 3) return s;
        String last3 = s.substring(s.length() - 3);
        String rest = s.substring(0, s.length() - 3);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < rest.length(); i++) {
            if (i > 0 && (rest.length() - i) % 2 == 0) b.append(',');
            b.append(rest.charAt(i));
        }
        return b + "," + last3;
    }
}
