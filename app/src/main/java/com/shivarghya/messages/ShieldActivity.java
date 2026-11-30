package com.shivarghya.messages;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Power Shield: on/off, scan the inbox, and the list of blocked fraud SMS (restore or delete). */
public class ShieldActivity extends Activity {

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout list;
    private TextView status, count;
    private Button toggle;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Ui.WHITE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(Ui.BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.WHITE);
        bar.setPadding(dp(4), dp(8), dp(16), dp(8));
        Button back = Ui.button(this, "‹", Ui.WHITE, Ui.DARK);
        back.setTextSize(30);
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        bar.addView(Ui.bold(this, "🛡  Power Shield", 22, Ui.DARK));
        outer.addView(bar);

        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(40));
        sv.addView(root);
        outer.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(outer);

        // Status card
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(Ui.WHITE, dp(16)));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        status = Ui.bold(this, "", 20, Ui.GREEN);
        card.addView(status);
        card.addView(Ui.text(this, "Fraud SMS are blocked automatically: they do not appear in Messages and make no sound.\n\n"
                + "Blocks: fake e-challan / traffic fine, KYC / PAN / account-block threats, electricity disconnection, "
                + "parcel / courier, prize / lottery / reward points, tax refund, “money sent by mistake”, "
                + "fake bank SMS from phone numbers, job / loan offers, people asking for your OTP, and any APK app link.\n\n"
                + "Real bank, CESC, Amazon and government SMS are not blocked. Messages from saved contacts are only warned about.\n"
                + "Works without internet.", 15, Ui.GREY));
        toggle = Ui.button(this, "", Ui.LIGHT, Ui.DARK);
        toggle.setOnClickListener(v -> {
            Shield.setOn(this, !Shield.on(this));
            render();
        });
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46));
        tl.setMargins(0, dp(12), 0, 0);
        card.addView(toggle, tl);
        root.addView(card);

        // Actions
        Button scan = Ui.button(this, "🔍  Scan old messages for fraud", Ui.BLUE, Ui.WHITE);
        scan.setOnClickListener(v -> scan());
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, dp(50));
        sl.setMargins(0, dp(14), 0, 0);
        root.addView(scan, sl);
        Button clearAll = Ui.button(this, "🗑  Delete all blocked messages", Ui.WHITE, Ui.RED);
        clearAll.setOnClickListener(v -> deleteAll());
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, dp(50));
        cl.setMargins(0, dp(10), 0, 0);
        root.addView(clearAll, cl);

        count = Ui.bold(this, "", 17, Ui.DARK);
        count.setPadding(0, dp(18), 0, dp(6));
        root.addView(count);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
    }

    @Override
    protected void onResume() {
        super.onResume();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(Notif.TAG_SHIELD, 1);
        render();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }

    private void render() {
        boolean on = Shield.on(this);
        status.setText(on ? "✅  Power Shield is ON" : "⚠  Power Shield is OFF");
        status.setTextColor(on ? Ui.GREEN : Ui.RED);
        toggle.setText(on ? "Turn OFF" : "Turn ON");
        toggle.setBackground(Ui.ripple(on ? Ui.LIGHT : Ui.GREEN, dp(22)));
        toggle.setTextColor(on ? Ui.DARK : Ui.WHITE);

        List<ShieldStore.Item> items = ShieldStore.load(this);
        int total = ShieldStore.total(this);
        count.setText("Blocked messages (" + items.size() + ")" + (total > 0 ? "   ·   " + total + " fraud SMS stopped so far" : ""));
        list.removeAllViews();
        if (items.isEmpty()) {
            list.addView(Ui.text(this, "Nothing blocked yet.", 16, Ui.GREY));
            return;
        }
        for (ShieldStore.Item it : items) list.addView(row(it));
    }

    private View row(ShieldStore.Item it) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setBackground(Ui.ripple(Ui.WHITE, dp(14)));
        r.setPadding(dp(14), dp(12), dp(14), dp(12));
        r.addView(Ui.bold(this, "⛔ " + it.reason, 16, Ui.RED));
        r.addView(Ui.text(this, it.sender + "  ·  " + Ui.full(it.time), 14, Ui.DARK));
        TextView b = Ui.text(this, it.body.replace('\n', ' '), 14, Ui.GREY);
        b.setMaxLines(3);
        b.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(b);
        r.setOnClickListener(v -> itemMenu(it));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(8));
        r.setLayoutParams(lp);
        return r;
    }

    private void itemMenu(ShieldStore.Item it) {
        String[] items = {"Read full message", "✅  Not fraud — move to Messages", "🗑  Delete"};
        new AlertDialog.Builder(this)
                .setTitle(it.reason)
                .setItems(items, (d, w) -> {
                    if (w == 0) showFull(it);
                    else if (w == 1) restore(it);
                    else {
                        ShieldStore.remove(this, it.id);
                        render();
                    }
                })
                .show();
    }

    private void showFull(ShieldStore.Item it) {
        new AlertDialog.Builder(this)
                .setTitle("From " + it.sender)
                .setMessage(it.body + "\n\n⚠ " + it.reason + ". Do not call numbers, open links, pay or share OTP from this message.")
                .setPositiveButton("Close", null)
                .setNeutralButton("Copy", (d, w) -> {
                    ClipboardManager cm = getSystemService(ClipboardManager.class);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("sms", it.body));
                })
                .show();
    }

    private void restore(ShieldStore.Item it) {
        if (!Sms.isDefault(this)) {
            Toast.makeText(this, "Works only when Private Messages is the main SMS app.", Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage("Move this message to Messages and never block " + it.sender + " again?")
                .setPositiveButton("Yes, not fraud", (d, w) -> {
                    final Context app = getApplicationContext();
                    io.execute(() -> {
                        boolean ok = Sms.restore(app, it.sender, it.body, it.time, it.subId);
                        if (ok) {
                            Shield.trust(app, it.sender);
                            ShieldStore.remove(app, it.id);
                        }
                        main.post(() -> {
                            Toast.makeText(this, ok ? "Moved to Messages" : "Could not move", Toast.LENGTH_SHORT).show();
                            render();
                        });
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void scan() {
        if (!Sms.isDefault(this)) {
            Toast.makeText(this, "Set Private Messages as the main SMS app first.", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "Scanning…", Toast.LENGTH_SHORT).show();
        final Context app = getApplicationContext();
        io.execute(() -> {
            int n = Sms.scanForFraud(app);
            main.post(() -> {
                new AlertDialog.Builder(this)
                        .setMessage(n <= 0 ? "No fraud SMS found in your messages. ✅"
                                : n + " fraud SMS moved out of Messages into Power Shield.")
                        .setPositiveButton("OK", null)
                        .show();
                render();
            });
        });
    }

    private void deleteAll() {
        if (ShieldStore.load(this).isEmpty()) return;
        new AlertDialog.Builder(this)
                .setMessage("Delete all blocked fraud messages for ever?")
                .setPositiveButton("Delete", (d, w) -> {
                    ShieldStore.clear(this);
                    render();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }
}
