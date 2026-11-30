package com.shivarghya.messages;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.CallLog;
import android.provider.Settings;
import android.provider.Telephony;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Home screen: three tabs — Messages, Bank, Missed calls. */
public class MainActivity extends Activity {

    static final int TAB_ALL = 0, TAB_BANK = 1, TAB_OTP = 2, TAB_CALLS = 3;
    private static final int REQ_PERMS = 1, REQ_DEFAULT = 2;

    private int tab = TAB_ALL;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Button[] tabs = new Button[4];
    private Button otpAccess;
    private LinearLayout banner, voiceRow;
    private TextView header, empty;
    private ListView list;
    private List<Object> rows = new ArrayList<>();
    private final RowAdapter adapter = new RowAdapter();
    private int loadGen;
    private ContentObserver observer;
    private final Runnable reload = this::load;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Notif.channels(this);
        if (state != null) tab = state.getInt("tab", TAB_ALL);
        tab = getIntent().getIntExtra("tab", tab);

        getWindow().setStatusBarColor(Ui.WHITE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        // Top bar
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.WHITE);
        bar.setPadding(dp(18), dp(12), dp(8), dp(12));
        TextView title = Ui.bold(this, "Messages", 24, Ui.DARK);
        title.setSingleLine(true);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button nu = Ui.button(this, "＋  New", Ui.BLUE, Ui.WHITE);
        nu.setOnClickListener(v -> startActivity(new Intent(this, ConversationActivity.class)));
        bar.addView(nu);
        Button shield = Ui.button(this, "🛡", Ui.WHITE, Ui.GREEN);
        shield.setTextSize(20);
        shield.setPadding(dp(8), 0, dp(8), 0);
        shield.setOnClickListener(v -> startActivity(new Intent(this, ShieldActivity.class)));
        bar.addView(shield);
        Button clear = Ui.button(this, "🗑", Ui.WHITE, Ui.DARK);
        clear.setPadding(dp(8), 0, dp(8), 0);
        clear.setTextSize(20);
        clear.setOnClickListener(v -> clearMenu());
        bar.addView(clear);
        Button more = Ui.button(this, "⋮", Ui.WHITE, Ui.DARK);
        more.setTextSize(24);
        more.setOnClickListener(v -> showMenu());
        bar.addView(more);
        root.addView(bar);

        banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.VERTICAL);
        root.addView(banner);

        // Tabs
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(dp(10), dp(10), dp(10), dp(4));
        String[] names = {"Messages", "Bank", "OTP", "Missed"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            Button b = Ui.button(this, names[i], Ui.WHITE, Ui.DARK);
            b.setOnClickListener(v -> selectTab(idx));
            b.setTextSize(15);
            b.setPadding(dp(4), 0, dp(4), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1f);
            lp.setMargins(dp(3), 0, dp(3), 0);
            tabRow.addView(b, lp);
            tabs[i] = b;
        }
        root.addView(tabRow);

        // Bank tab: link to UPI Voice
        voiceRow = new LinearLayout(this);
        voiceRow.setOrientation(LinearLayout.HORIZONTAL);
        voiceRow.setPadding(dp(14), dp(6), dp(14), 0);
        Button openVoice = Ui.button(this, "🔊  UPI Voice", Ui.GREEN, Ui.WHITE);
        openVoice.setOnClickListener(v -> launch(Voice.openApp(this)));
        Button openQr = Ui.button(this, "▦  Show UPI QR", Ui.LIGHT, Ui.BLUE);
        openQr.setOnClickListener(v -> launch(Voice.openQr()));
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(0, dp(46), 1f);
        vl.setMargins(dp(4), 0, dp(4), 0);
        voiceRow.addView(openVoice, vl);
        LinearLayout.LayoutParams vl2 = new LinearLayout.LayoutParams(0, dp(46), 1f);
        vl2.setMargins(dp(4), 0, dp(4), 0);
        voiceRow.addView(openQr, vl2);
        voiceRow.setVisibility(View.GONE);
        root.addView(voiceRow);

        // OTP tab: ask for notification access (needed for OTPs from WhatsApp, Google, Amazon, bank apps…)
        otpAccess = Ui.button(this, "Allow OTPs from other apps", Ui.ORANGE, Ui.WHITE);
        otpAccess.setOnClickListener(v -> askNotificationAccess());
        LinearLayout.LayoutParams oal = new LinearLayout.LayoutParams(-1, dp(48));
        oal.setMargins(dp(16), dp(8), dp(16), 0);
        otpAccess.setVisibility(View.GONE);
        root.addView(otpAccess, oal);

        header = Ui.text(this, "", 16, Ui.DARK);
        header.setPadding(dp(18), dp(8), dp(18), dp(6));
        header.setVisibility(View.GONE);
        root.addView(header);

        FrameLayout frame = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(null);
        list.setBackgroundColor(Ui.WHITE);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> onRowClick(rows.get(pos)));
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            onRowLongClick(rows.get(pos));
            return true;
        });
        empty = Ui.text(this, "", 17, Ui.GREY);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(30), dp(30), dp(30), dp(30));
        frame.addView(list, new FrameLayout.LayoutParams(-1, -1));
        frame.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        list.setEmptyView(empty);
        root.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        styleTabs();

        if (!missingPerms().isEmpty()) requestPerms();
        else maybeAskDefaultOnce();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.hasExtra("tab")) selectTab(intent.getIntExtra("tab", TAB_ALL));
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Contacts.clear();
        renderBanner();
        if (tab == TAB_CALLS) Notif.cancelCalls(this);
        load();
        OtpStore.listener = () -> {
            main.removeCallbacks(reload);
            main.postDelayed(reload, 200);
        };
        observer = new ContentObserver(main) {
            @Override
            public void onChange(boolean selfChange) {
                main.removeCallbacks(reload);
                main.postDelayed(reload, 400);
            }
        };
        try {
            getContentResolver().registerContentObserver(Telephony.Sms.CONTENT_URI, true, observer);
            if (Calls.canRead(this)) {
                getContentResolver().registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer);
            }
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (observer != null) getContentResolver().unregisterContentObserver(observer);
        observer = null;
        OtpStore.listener = null;
        main.removeCallbacks(reload);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }

    // ---------------------------------------------------------------- tabs & loading

    private void selectTab(int t) {
        tab = t;
        styleTabs();
        if (t == TAB_CALLS) Notif.cancelCalls(this);
        rows = new ArrayList<>();
        adapter.notifyDataSetChanged();
        empty.setText("Loading…");
        header.setVisibility(View.GONE);
        voiceRow.setVisibility(View.GONE);
        otpAccess.setVisibility(View.GONE);
        load();
    }

    private void askNotificationAccess() {
        new AlertDialog.Builder(this)
                .setTitle("OTPs from other apps")
                .setMessage("On the next screen, turn ON “Private Messages”.\n\n"
                        + "It only picks out OTP codes from notifications (WhatsApp, Google, Amazon, bank apps). "
                        + "They stay on this phone for 24 hours and are never sent anywhere — this app has no internet access.\n\n"
                        + "If the switch is grey: App info → ⋮ (top right) → Allow restricted settings, then try again.")
                .setPositiveButton("Open", (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                    } catch (RuntimeException e) {
                        openAppSettings();
                    }
                })
                .setNegativeButton("Later", null)
                .show();
    }

    private void launch(Intent i) {
        try {
            if (i == null) throw new IllegalStateException();
            startActivity(i);
        } catch (RuntimeException e) {
            Toast.makeText(this, "UPI Voice is not installed (or needs updating)", Toast.LENGTH_LONG).show();
        }
    }

    // ---------------------------------------------------------------- Clear button

    private static final long MONTH = 30L * 24 * 3600_000L;

    private void clearMenu() {
        if (tab == TAB_CALLS) {
            confirmClear("Clear the missed calls list?", () -> Calls.clearMissed(getApplicationContext()), true);
            return;
        }
        if (tab == TAB_OTP) {
            confirmClear("Clear the OTP list?\n\n(The SMS themselves stay in Messages.)",
                    () -> OtpStore.clear(getApplicationContext()), false);
            return;
        }
        if (!Sms.isDefault(this)) {
            new AlertDialog.Builder(this)
                    .setMessage("Clearing messages works only when Private Messages is the main SMS app.")
                    .setPositiveButton("Set as main SMS app", (d, w) -> askDefault())
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        final boolean bank = tab == TAB_BANK;
        String what = bank ? "bank messages" : "messages";
        String[] items = {"Clear " + what + " older than 1 month", "Clear ALL " + what};
        new AlertDialog.Builder(this)
                .setTitle("Clear " + what)
                .setItems(items, (d, w) -> {
                    final long before = w == 0 ? System.currentTimeMillis() - MONTH : 0;
                    String q = (w == 0 ? "Delete " + what + " older than 1 month?" : "Delete ALL " + what + "?")
                            + "\n\nThis cannot be undone.";
                    confirmClear(q, () -> bank ? Sms.clearBank(getApplicationContext(), before)
                            : Sms.clearAll(getApplicationContext(), before), false);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private interface Clearer {
        int run();
    }

    private void confirmClear(String question, Clearer job, boolean calls) {
        new AlertDialog.Builder(this)
                .setMessage(question)
                .setPositiveButton("Clear", (d, w) -> {
                    if (calls && checkSelfPermission(Manifest.permission.WRITE_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{Manifest.permission.WRITE_CALL_LOG}, REQ_PERMS);
                        Toast.makeText(this, "Allow call logs, then tap 🗑 again", Toast.LENGTH_LONG).show();
                        return;
                    }
                    io.execute(() -> {
                        int n = job.run();
                        main.post(() -> {
                            Toast.makeText(this, n < 0 ? "Not allowed" : n + " cleared", Toast.LENGTH_SHORT).show();
                            load();
                        });
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void styleTabs() {
        for (int i = 0; i < 4; i++) {
            boolean on = i == tab;
            tabs[i].setBackground(Ui.ripple(on ? Ui.BLUE : Ui.WHITE, dp(24)));
            tabs[i].setTextColor(on ? Ui.WHITE : Ui.DARK);
        }
    }

    private void updateTabLabels(int unread, int missed) {
        tabs[0].setText(unread > 0 ? "Messages (" + unread + ")" : "Messages");
        tabs[3].setText(missed > 0 ? "Missed (" + missed + ")" : "Missed");
    }

    private static final class Result {
        final List<Object> rows = new ArrayList<>();
        String header = "", empty = "";
        int unread, missed;
    }

    private void load() {
        final int gen = ++loadGen;
        final int t = tab;
        final Context app = getApplicationContext();
        if (io.isShutdown()) return;
        io.execute(() -> {
            Result r = new Result();
            try {
                boolean sms = Sms.canRead(app);
                if (sms) r.unread = Sms.unreadCount(app);
                r.missed = Calls.newCount(app);
                if (t == TAB_ALL) {
                    if (!sms) r.empty = "Allow SMS permission to see messages.";
                    else {
                        for (Sms.Conv c : Sms.conversations(app)) {
                            c.name = Contacts.name(app, c.address);
                            if (c.lastType == Telephony.Sms.MESSAGE_TYPE_INBOX) c.shield = Shield.check(app, c.address, c.snippet);
                            r.rows.add(c);
                        }
                        r.empty = "No messages yet.";
                    }
                } else if (t == TAB_BANK) {
                    if (!sms) r.empty = "Allow SMS permission to see bank messages.";
                    else {
                        long today = Ui.startOfToday();
                        long in = 0, out = 0;
                        int nIn = 0;
                        for (Sms.Msg m : Sms.bankMessages(app, 400)) {
                            m.name = Contacts.name(app, m.address);
                            r.rows.add(m);
                            if (m.date >= today) {
                                if (m.info.credit()) { in += m.info.paise; nIn++; }
                                else if (m.info.debit()) out += m.info.paise;
                            }
                        }
                        r.header = (Voice.installed(app)
                                ? "🔊 Linked to UPI Voice: bank payments are spoken the moment the SMS arrives.\n"
                                : "UPI Voice is not installed, so payments are not spoken.\n")
                                + "Bank SMS need only mobile signal, no internet.\n\n"
                                + "Today:  received " + Bank.rupees(in)
                                + (nIn > 0 ? "  (" + nIn + (nIn == 1 ? " payment)" : " payments)") : "")
                                + (out > 0 ? "\nToday:  debited " + Bank.rupees(out) : "");
                        r.empty = "No bank messages found.";
                    }
                } else if (t == TAB_OTP) {
                    long from = Math.max(System.currentTimeMillis() - OtpStore.KEEP_MS, OtpStore.clearedAt(app));
                    List<OtpStore.Otp> all = new ArrayList<>(OtpStore.load(app));
                    if (sms) all.addAll(Sms.recentOtps(app, from));
                    all.sort((x, y) -> Long.compare(y.time, x.time));
                    r.rows.addAll(all);
                    r.header = OtpListener.enabled(app)
                            ? "OTPs from SMS and from other apps (last 24 hours). Tap one to copy it.\nNever tell an OTP to anyone who calls you."
                            : "OTPs from SMS (last 24 hours). Tap one to copy it.\nTo also get OTPs from WhatsApp, Google, Amazon, bank apps, tap the orange button.";
                    r.empty = "No OTPs in the last 24 hours.";
                } else {
                    if (!Calls.canRead(app)) r.empty = "Allow call-log permission to see missed calls.";
                    else {
                        for (Calls.Call k : Calls.missed(app, 300)) {
                            k.name = Contacts.name(app, k.number);
                            r.rows.add(k);
                        }
                        r.empty = "No missed calls.";
                    }
                }
            } catch (RuntimeException e) {
                r.empty = "Could not read: " + e.getMessage();
            }
            main.post(() -> {
                if (gen != loadGen || isFinishing() || isDestroyed()) return;
                rows = r.rows;
                adapter.notifyDataSetChanged();
                empty.setText(r.empty);
                header.setText(r.header);
                header.setVisibility(r.header.isEmpty() ? View.GONE : View.VISIBLE);
                voiceRow.setVisibility(t == TAB_BANK && Voice.installed(MainActivity.this) ? View.VISIBLE : View.GONE);
                otpAccess.setVisibility(t == TAB_OTP && !OtpListener.enabled(MainActivity.this) ? View.VISIBLE : View.GONE);
                updateTabLabels(r.unread, r.missed);
            });
        });
    }

    // ---------------------------------------------------------------- rows

    private final class RowAdapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 4; }

        @Override
        public int getItemViewType(int i) {
            Object o = rows.get(i);
            return o instanceof Sms.Conv ? 0 : o instanceof Sms.Msg ? 1 : o instanceof OtpStore.Otp ? 3 : 2;
        }

        @Override
        public View getView(int i, View convert, ViewGroup parent) {
            Object o = rows.get(i);
            if (o instanceof Sms.Conv) return convRow((Sms.Conv) o);
            if (o instanceof Sms.Msg) return bankRow((Sms.Msg) o);
            if (o instanceof OtpStore.Otp) return otpRow((OtpStore.Otp) o);
            return callRow((Calls.Call) o);
        }
    }

    private LinearLayout rowBase() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        return row;
    }

    private LinearLayout middle(LinearLayout row) {
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(14), 0, 0, 0);
        row.addView(mid, lp);
        return mid;
    }

    private LinearLayout topLine(LinearLayout mid, String name, boolean strong, String when, int whenColor) {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = strong ? Ui.bold(this, name, 18, Ui.DARK) : Ui.text(this, name, 18, Ui.DARK);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView w = Ui.text(this, when, 13, whenColor);
        w.setPadding(dp(8), 0, 0, 0);
        top.addView(w);
        mid.addView(top);
        return top;
    }

    private View convRow(Sms.Conv c) {
        LinearLayout row = rowBase();
        String name = c.name == null ? String.valueOf(c.address) : c.name;
        row.addView(Ui.avatar(this, name, c.bank));
        LinearLayout mid = middle(row);
        boolean unread = c.unread > 0;
        topLine(mid, name, unread, Ui.when(c.date), unread ? Ui.BLUE : Ui.GREY);
        String label = c.info == null ? null : c.info.label();
        if (label != null) mid.addView(Ui.bold(this, label, 16, c.info.color()));
        if (c.shield != null && c.shield.level != Shield.OK) {
            mid.addView(Ui.bold(this, "⚠ Possible fraud: " + c.shield.reason, 15, Ui.RED));
        }
        String prefix = c.lastType == Telephony.Sms.MESSAGE_TYPE_INBOX ? "" :
                c.lastType == Telephony.Sms.MESSAGE_TYPE_FAILED ? "⚠ Not sent: " : "You: ";
        TextView sn = Ui.text(this, prefix + (c.snippet == null ? "" : c.snippet.replace('\n', ' ')), 15,
                unread ? Ui.DARK : Ui.GREY);
        sn.setMaxLines(2);
        sn.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(sn);
        if (unread) {
            TextView badge = Ui.bold(this, String.valueOf(c.unread), 13, Ui.WHITE);
            badge.setGravity(Gravity.CENTER);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(Ui.BLUE);
            badge.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(26), dp(26));
            lp.setMargins(dp(10), 0, 0, 0);
            row.addView(badge, lp);
        }
        return row;
    }

    private View bankRow(Sms.Msg m) {
        LinearLayout row = rowBase();
        row.setGravity(Gravity.TOP);
        String name = m.name == null ? String.valueOf(m.address) : m.name;
        row.addView(Ui.avatar(this, name, true));
        LinearLayout mid = middle(row);
        topLine(mid, name, !m.read, Ui.full(m.date), Ui.GREY);
        String label = m.info.label();
        if (label != null) mid.addView(Ui.bold(this, label, 19, m.info.color()));
        TextView body = Ui.text(this, m.body.replace('\n', ' '), 15, Ui.GREY);
        body.setMaxLines(3);
        body.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(body);
        return row;
    }

    private View otpRow(OtpStore.Otp o) {
        LinearLayout row = rowBase();
        LinearLayout mid = middle(row);
        ((LinearLayout.LayoutParams) mid.getLayoutParams()).setMargins(0, 0, 0, 0);
        TextView code = Ui.bold(this, spaced(o.code), 28, Ui.ORANGE);
        code.setLetterSpacing(0.08f);
        mid.addView(code);
        mid.addView(Ui.bold(this, (o.sms ? "SMS · " : "") + o.app + "  ·  " + Ui.full(o.time), 14, Ui.DARK));
        TextView t = Ui.text(this, o.text.replace('\n', ' '), 14, Ui.GREY);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(t);
        Button copy = Ui.button(this, "Copy", Ui.BLUE, Ui.WHITE);
        copy.setFocusable(false);
        copy.setOnClickListener(v -> copyOtp(o.code));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        lp.setMargins(dp(8), 0, 0, 0);
        row.addView(copy, lp);
        return row;
    }

    /** "482913" → "482 913" so it is easy to read out / type. */
    private static String spaced(String code) {
        if (code.length() == 6) return code.substring(0, 3) + " " + code.substring(3);
        if (code.length() == 8) return code.substring(0, 4) + " " + code.substring(4);
        return code;
    }

    private void copyOtp(String code) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm != null) {
            ClipData clip = ClipData.newPlainText("OTP", code);
            android.os.PersistableBundle ex = new android.os.PersistableBundle();
            ex.putBoolean("android.content.extra.IS_SENSITIVE", true);
            clip.getDescription().setExtras(ex);
            cm.setPrimaryClip(clip);
        }
        Toast.makeText(this, "OTP " + code + " copied", Toast.LENGTH_SHORT).show();
    }

    private View callRow(Calls.Call k) {
        LinearLayout row = rowBase();
        row.addView(Ui.avatar(this, k.name, false));
        LinearLayout mid = middle(row);
        TextView n = Ui.bold(this, k.name, 18, k.isNew ? Ui.RED : Ui.DARK);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(n);
        String sub = "Missed  ·  " + Ui.full(k.date) + (k.times > 1 ? "  ·  " + k.times + " times" : "");
        if (!k.name.equals(k.number)) sub = k.number + "\n" + sub;
        mid.addView(Ui.text(this, sub, 14, Ui.GREY));
        if (Contacts.looksLikePhone(k.number)) {
            Button call = Ui.button(this, "Call", Ui.GREEN, Ui.WHITE);
            call.setFocusable(false);
            call.setOnClickListener(v -> call(k.number));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
            lp.setMargins(dp(8), 0, 0, 0);
            row.addView(call, lp);
            Button sms = Ui.button(this, "SMS", Ui.LIGHT, Ui.BLUE);
            sms.setFocusable(false);
            sms.setOnClickListener(v -> openChat(-1, k.number));
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
            lp2.setMargins(dp(8), 0, 0, 0);
            row.addView(sms, lp2);
        }
        return row;
    }

    private void onRowClick(Object o) {
        if (o instanceof Sms.Conv) openChat(((Sms.Conv) o).id, ((Sms.Conv) o).address);
        else if (o instanceof Sms.Msg) openChat(((Sms.Msg) o).thread, ((Sms.Msg) o).address);
        else if (o instanceof OtpStore.Otp) copyOtp(((OtpStore.Otp) o).code);
        else if (o instanceof Calls.Call && Contacts.looksLikePhone(((Calls.Call) o).number)) call(((Calls.Call) o).number);
    }

    private void onRowLongClick(Object o) {
        if (o instanceof Sms.Conv) {
            Sms.Conv c = (Sms.Conv) o;
            List<String> items = new ArrayList<>();
            List<Runnable> acts = new ArrayList<>();
            if (Contacts.looksLikePhone(c.address)) { items.add("📞  Call"); acts.add(() -> call(c.address)); }
            items.add("🗑  Delete conversation");
            acts.add(() -> confirmDelete(c));
            choose(c.name, items, acts);
        } else if (o instanceof Sms.Msg) {
            Sms.Msg m = (Sms.Msg) o;
            List<String> items = new ArrayList<>();
            List<Runnable> acts = new ArrayList<>();
            if (m.info.otp != null) { items.add("Copy OTP " + m.info.otp); acts.add(() -> copy(m.info.otp)); }
            items.add("Copy message"); acts.add(() -> copy(m.body));
            items.add("Open conversation"); acts.add(() -> openChat(m.thread, m.address));
            choose(m.name, items, acts);
        } else if (o instanceof OtpStore.Otp) {
            OtpStore.Otp p = (OtpStore.Otp) o;
            List<String> items = new ArrayList<>();
            List<Runnable> acts = new ArrayList<>();
            items.add("Copy OTP " + p.code); acts.add(() -> copyOtp(p.code));
            items.add("Copy whole message"); acts.add(() -> copy(p.text));
            choose(p.app, items, acts);
        } else if (o instanceof Calls.Call) {
            Calls.Call k = (Calls.Call) o;
            if (!Contacts.looksLikePhone(k.number)) return;
            List<String> items = new ArrayList<>();
            List<Runnable> acts = new ArrayList<>();
            items.add("📞  Call"); acts.add(() -> call(k.number));
            items.add("💬  Send SMS"); acts.add(() -> openChat(-1, k.number));
            items.add("Copy number"); acts.add(() -> copy(k.number));
            choose(k.name, items, acts);
        }
    }

    private void choose(String title, List<String> items, List<Runnable> acts) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(items.toArray(new String[0]), (d, w) -> acts.get(w).run())
                .show();
    }

    private void confirmDelete(Sms.Conv c) {
        if (!Sms.isDefault(this)) {
            Toast.makeText(this, "Deleting works only when this is the main SMS app.", Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage("Delete all messages with " + c.name + "?")
                .setPositiveButton("Delete", (d, w) -> io.execute(() -> {
                    Sms.deleteThread(getApplicationContext(), c.id);
                    main.post(this::load);
                }))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openChat(long thread, String address) {
        startActivity(new Intent(this, ConversationActivity.class)
                .putExtra("thread", thread).putExtra("address", address));
    }

    private void call(String number) {
        try {
            startActivity(Notif.callIntent(this, number));
        } catch (RuntimeException e) {
            Toast.makeText(this, "Could not start the call", Toast.LENGTH_SHORT).show();
        }
    }

    private void copy(String s) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("text", s));
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- setup: permissions & default SMS app

    private void renderBanner() {
        banner.removeAllViews();
        if (!missingPerms().isEmpty()) {
            banner.addView(card("Allow access to SMS, contacts and call log so messages, names and missed calls can be shown.",
                    "Allow", v -> requestPerms()));
        }
        if (!Sms.isDefault(this)) {
            banner.addView(card("Set Private Messages as the main SMS app. Then every new SMS, bank alert and OTP comes here.",
                    "Set as main SMS app", v -> askDefault()));
        }
    }

    private View card(String msg, String action, View.OnClickListener click) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.round(Ui.YELLOW_BG, dp(14)));
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        c.addView(Ui.text(this, msg, 16, Ui.DARK));
        Button b = Ui.button(this, action, Ui.BLUE, Ui.WHITE);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46));
        blp.setMargins(0, dp(10), 0, 0);
        c.addView(b, blp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(12), dp(10), dp(12), 0);
        c.setLayoutParams(lp);
        return c;
    }

    private String[] wantedPerms() {
        List<String> p = new ArrayList<>();
        p.add(Manifest.permission.READ_SMS);
        p.add(Manifest.permission.SEND_SMS);
        p.add(Manifest.permission.RECEIVE_SMS);
        p.add(Manifest.permission.READ_CONTACTS);
        p.add(Manifest.permission.READ_CALL_LOG);
        p.add(Manifest.permission.WRITE_CALL_LOG);
        p.add(Manifest.permission.READ_PHONE_STATE);
        p.add(Manifest.permission.CALL_PHONE);
        if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS);
        return p.toArray(new String[0]);
    }

    private List<String> missingPerms() {
        List<String> miss = new ArrayList<>();
        for (String s : wantedPerms()) {
            if (checkSelfPermission(s) != PackageManager.PERMISSION_GRANTED) miss.add(s);
        }
        return miss;
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("main", MODE_PRIVATE);
    }

    private void requestPerms() {
        List<String> miss = missingPerms();
        if (miss.isEmpty()) return;
        boolean askedBefore = prefs().getBoolean("askedPerms", false);
        boolean canAsk = !askedBefore;
        for (String s : miss) if (shouldShowRequestPermissionRationale(s)) canAsk = true;
        if (canAsk) {
            prefs().edit().putBoolean("askedPerms", true).apply();
            requestPermissions(miss.toArray(new String[0]), REQ_PERMS);
        } else {
            Toast.makeText(this, "Tap Permissions and allow SMS, Contacts, Call logs, Phone", Toast.LENGTH_LONG).show();
            openAppSettings();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_PERMS) {
            renderBanner();
            load();
            maybeAskDefaultOnce();
        }
    }

    private void maybeAskDefaultOnce() {
        if (Sms.isDefault(this) || prefs().getBoolean("askedDefault", false)) return;
        prefs().edit().putBoolean("askedDefault", true).apply();
        askDefault();
    }

    private void askDefault() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                RoleManager rm = getSystemService(RoleManager.class);
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_SMS) && !rm.isRoleHeld(RoleManager.ROLE_SMS)) {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_SMS), REQ_DEFAULT);
                    return;
                }
            } else {
                Intent i = new Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                        .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, getPackageName());
                startActivityForResult(i, REQ_DEFAULT);
                return;
            }
        } catch (RuntimeException ignored) {
        }
        showDefaultHelp();
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == REQ_DEFAULT) {
            renderBanner();
            load();
            if (!Sms.isDefault(this)) showDefaultHelp();
        }
    }

    private void showDefaultHelp() {
        new AlertDialog.Builder(this)
                .setTitle("Set main SMS app")
                .setMessage("If the switch did not happen, open:\n\nSettings → Apps → Manage apps → ⋮ → Default apps → "
                        + "Messaging (SMS app) → choose “Private Messages”.\n\nYou can switch back to the old app the same way at any time.")
                .setPositiveButton("Open settings", (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
                    } catch (RuntimeException e) {
                        openAppSettings();
                    }
                })
                .setNegativeButton("Later", null)
                .show();
    }

    private void openAppSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        } catch (RuntimeException ignored) {
        }
    }

    private void showMenu() {
        String[] items = {"Set as main SMS app", "Open UPI Voice", "Show UPI QR", "App settings (permissions, notifications)", "Poco / MIUI tips", "About"};
        new AlertDialog.Builder(this)
                .setItems(items, (d, w) -> {
                    if (w == 0) {
                        if (Sms.isDefault(this)) Toast.makeText(this, "Already the main SMS app ✓", Toast.LENGTH_SHORT).show();
                        else askDefault();
                    } else if (w == 1) launch(Voice.openApp(this));
                    else if (w == 2) launch(Voice.openQr());
                    else if (w == 3) openAppSettings();
                    else if (w == 4) showMiuiTips();
                    else showAbout();
                })
                .show();
    }

    private void showMiuiTips() {
        new AlertDialog.Builder(this)
                .setTitle("Poco / MIUI tips")
                .setMessage("So MIUI never stops notifications:\n\n"
                        + "1. Settings → Apps → Manage apps → Private Messages → Autostart: ON\n"
                        + "2. Same screen → Battery saver → No restrictions\n"
                        + "3. Same screen → Notifications → allow, and turn on Lock screen and Floating notifications\n"
                        + "4. Open Recent apps, pull Private Messages down a little and tap the lock icon\n\n"
                        + "Do the same for UPI Voice, so it can speak the moment a bank SMS arrives.")
                .setPositiveButton("Open app settings", (d, w) -> openAppSettings())
                .setNegativeButton("OK", null)
                .show();
    }

    private void showAbout() {
        new AlertDialog.Builder(this)
                .setTitle("Private Messages")
                .setMessage("SMS app with a Bank tab and Missed calls tab.\n\n"
                        + "• No internet permission: messages never leave this phone\n"
                        + "• No ads, no tracking\n"
                        + "• Links inside SMS are not clickable, to protect from fraud links\n"
                        + "• Never share an OTP with anyone who calls you — banks never ask for it.")
                .setPositiveButton("OK", null)
                .show();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }
}
