package com.shivarghya.messages;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.telephony.SmsManager;
import android.telephony.SubscriptionInfo;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One chat with a person or bank, or a new message (when no number is given yet). */
public class ConversationActivity extends Activity {

    /** Thread shown on screen right now — its new messages don't need a notification. */
    static volatile long visibleThread = -1;

    private static final int REQ_PICK = 11, REQ_SEND = 12;

    private long thread = -1;
    private String address;
    private String initialBody;
    private boolean simChosenFromHistory;
    private boolean resumed;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private List<Sms.Msg> msgs = new ArrayList<>();
    private final MsgAdapter adapter = new MsgAdapter();
    private ContentObserver observer;
    private final Runnable reload = this::load;

    private TextView title, subtitle;
    private Button callBtn, simBtn;
    private LinearLayout toRow, inputRow;
    private TextView noReply;
    private EditText to, input;
    private ListView list;
    private List<SubscriptionInfo> sims = new ArrayList<>();
    private int simIndex = 0;
    private int maxBubble;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        readIntent(getIntent());
        maxBubble = (int) (getResources().getDisplayMetrics().widthPixels * 0.80f);

        getWindow().setStatusBarColor(Ui.WHITE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        // Top bar: back, name, call
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.WHITE);
        bar.setPadding(dp(4), dp(8), dp(10), dp(8));
        Button back = Ui.button(this, "‹", Ui.WHITE, Ui.DARK);
        back.setTextSize(30);
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        title = Ui.bold(this, "New message", 20, Ui.DARK);
        title.setSingleLine(true);
        subtitle = Ui.text(this, "", 14, Ui.GREY);
        subtitle.setSingleLine(true);
        names.addView(title);
        names.addView(subtitle);
        bar.addView(names, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button clearBtn = Ui.button(this, "🗑", Ui.WHITE, Ui.DARK);
        clearBtn.setTextSize(20);
        clearBtn.setOnClickListener(v -> clearChat());
        bar.addView(clearBtn);
        callBtn = Ui.button(this, "📞  Call", Ui.GREEN, Ui.WHITE);
        callBtn.setOnClickListener(v -> call());
        callBtn.setVisibility(View.GONE);
        bar.addView(callBtn);
        root.addView(bar);

        // "To" row for a new message
        toRow = new LinearLayout(this);
        toRow.setOrientation(LinearLayout.HORIZONTAL);
        toRow.setGravity(Gravity.CENTER_VERTICAL);
        toRow.setBackgroundColor(Ui.WHITE);
        toRow.setPadding(dp(14), 0, dp(10), dp(8));
        to = new EditText(this);
        to.setHint("Phone number");
        to.setTextSize(18);
        to.setInputType(InputType.TYPE_CLASS_PHONE);
        toRow.addView(to, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button pick = Ui.button(this, "Contacts", Ui.LIGHT, Ui.BLUE);
        pick.setOnClickListener(v -> pickContact());
        toRow.addView(pick);
        root.addView(toRow);

        list = new ListView(this);
        list.setDivider(null);
        list.setStackFromBottom(true);
        list.setTranscriptMode(AbsListView.TRANSCRIPT_MODE_NORMAL);
        list.setPadding(0, dp(6), 0, dp(6));
        list.setClipToPadding(false);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> onMsgClick(msgs.get(pos)));
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            onMsgLongClick(msgs.get(pos));
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Bottom: SIM, text box, Send
        inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.BOTTOM);
        inputRow.setBackgroundColor(Ui.WHITE);
        inputRow.setPadding(dp(8), dp(8), dp(8), dp(8));
        simBtn = Ui.button(this, "SIM 1", Ui.LIGHT, Ui.DARK);
        simBtn.setOnClickListener(v -> nextSim());
        simBtn.setVisibility(View.GONE);
        inputRow.addView(simBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
        input = new EditText(this);
        input.setHint("Type message");
        input.setTextSize(18);
        input.setMaxLines(5);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setBackground(Ui.round(Ui.BG, dp(22)));
        input.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.setMargins(dp(6), 0, dp(6), 0);
        inputRow.addView(input, ilp);
        Button send = Ui.button(this, "Send", Ui.BLUE, Ui.WHITE);
        send.setOnClickListener(v -> send());
        inputRow.addView(send, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
        root.addView(inputRow);

        noReply = Ui.text(this, "This sender does not accept replies.", 15, Ui.GREY);
        noReply.setGravity(Gravity.CENTER);
        noReply.setBackgroundColor(Ui.WHITE);
        noReply.setPadding(dp(16), dp(14), dp(16), dp(14));
        root.addView(noReply);

        setContentView(root);

        if (initialBody != null) input.setText(initialBody);
        setupSims();
        refreshHeader();
    }

    private void readIntent(Intent i) {
        thread = i.getLongExtra("thread", -1);
        address = i.getStringExtra("address");
        String body = i.getStringExtra(Intent.EXTRA_TEXT);
        if (body == null) body = i.getStringExtra("sms_body");
        Uri d = i.getData();
        if (d != null && address == null) {
            String ssp = d.getSchemeSpecificPart();
            if (ssp != null) {
                int q = ssp.indexOf('?');
                if (q >= 0) {
                    for (String kv : ssp.substring(q + 1).split("&")) {
                        if (kv.startsWith("body=")) body = Uri.decode(kv.substring(5));
                    }
                    ssp = ssp.substring(0, q);
                }
                ssp = ssp.replace("//", "").trim();
                if (!ssp.isEmpty()) address = ssp;
            }
        }
        if (address != null && address.trim().isEmpty()) address = null;
        initialBody = body;
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        visibleThread = thread;
        load();
        observer = new ContentObserver(main) {
            @Override
            public void onChange(boolean selfChange) {
                main.removeCallbacks(reload);
                main.postDelayed(reload, 300);
            }
        };
        try {
            getContentResolver().registerContentObserver(Telephony.Sms.CONTENT_URI, true, observer);
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        visibleThread = -1;
        if (observer != null) getContentResolver().unregisterContentObserver(observer);
        observer = null;
        main.removeCallbacks(reload);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }

    private void refreshHeader() {
        boolean isNew = address == null;
        toRow.setVisibility(isNew ? View.VISIBLE : View.GONE);
        boolean phone = isNew || Contacts.looksLikePhone(address);
        inputRow.setVisibility(phone ? View.VISIBLE : View.GONE);
        noReply.setVisibility(phone ? View.GONE : View.VISIBLE);
        callBtn.setVisibility(!isNew && phone ? View.VISIBLE : View.GONE);
        if (isNew) {
            title.setText("New message");
            subtitle.setVisibility(View.GONE);
        }
    }

    private void load() {
        if (io.isShutdown()) return;
        final Context app = getApplicationContext();
        final long t0 = thread;
        final String addr = address;
        io.execute(() -> {
            long t = t0;
            if (t <= 0 && addr != null && Sms.canRead(app)) t = Sms.findThread(app, addr);
            List<Sms.Msg> m = t > 0 && Sms.canRead(app) ? Sms.messages(app, t) : new ArrayList<>();
            String a = addr;
            if (a == null && !m.isEmpty()) a = m.get(m.size() - 1).address;
            String name = a == null ? null : Contacts.name(app, a);
            boolean bank = a != null && Bank.isBank(a, m.isEmpty() ? "" : m.get(m.size() - 1).body);
            for (Sms.Msg x : m) {
                if (x.incoming()) x.shield = Shield.check(app, x.address, x.body);
                if (bank) x.info = Bank.info(x.body);                                   // amount + OTP
                else if (x.incoming()) x.info = new Bank.Info("NONE", -1, Bank.otp(x.body)); // OTP only
            }
            if (t > 0) Sms.markRead(app, t);
            final long ft = t;
            final String fa = a, fn = name;
            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                boolean grew = m.size() > msgs.size();
                thread = ft;
                if (isResumedSafe()) visibleThread = ft;
                if (fa != null) address = fa;
                msgs = m;
                adapter.notifyDataSetChanged();
                if (grew) list.setSelection(msgs.size() - 1);
                if (fa != null) {
                    title.setText(fn);
                    subtitle.setText(fn != null && !fn.equals(fa) ? fa : "");
                    subtitle.setVisibility(subtitle.getText().length() > 0 ? View.VISIBLE : View.GONE);
                }
                refreshHeader();
                chooseSimFromHistory();
                Notif.cancelThread(this, ft);
            });
        });
    }

    private boolean isResumedSafe() {
        return resumed && !isFinishing();
    }

    // ---------------------------------------------------------------- bubbles

    private final class MsgAdapter extends BaseAdapter {
        @Override public int getCount() { return msgs.size(); }
        @Override public Object getItem(int i) { return msgs.get(i); }
        @Override public long getItemId(int i) { return msgs.get(i).id; }

        @Override
        public View getView(int i, View convert, ViewGroup parent) {
            return bubble(msgs.get(i));
        }
    }

    private View bubble(Sms.Msg m) {
        boolean in = m.incoming();
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(in ? Gravity.START : Gravity.END);
        wrap.setPadding(dp(10), dp(4), dp(10), dp(4));

        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(Ui.round(in ? Ui.WHITE : Ui.OUT_BUBBLE, dp(18)));
        b.setPadding(dp(14), dp(10), dp(14), dp(10));

        if (m.shield != null && m.shield.level != Shield.OK) {
            TextView w = Ui.bold(this, "⚠ Possible fraud: " + m.shield.reason
                    + "\nNever pay, share OTP or install apps because of this message.", 15, Ui.RED);
            w.setMaxWidth(maxBubble);
            b.addView(w);
        }
        String label = m.info == null ? null : m.info.label();
        if (label != null) {
            TextView l = Ui.bold(this, label, 19, m.info.color());
            l.setMaxWidth(maxBubble);
            b.addView(l);
        }
        TextView body = Ui.text(this, m.body, 18, Ui.DARK);
        body.setMaxWidth(maxBubble);
        b.addView(body);

        String status = "";
        int statusColor = Ui.GREY;
        switch (m.type) {
            case Telephony.Sms.MESSAGE_TYPE_OUTBOX:
            case Telephony.Sms.MESSAGE_TYPE_QUEUED:
                status = "  ·  Sending…";
                break;
            case Telephony.Sms.MESSAGE_TYPE_FAILED:
                status = "  ·  ⚠ Not sent — tap to retry";
                statusColor = Ui.RED;
                break;
            case Telephony.Sms.MESSAGE_TYPE_SENT:
                status = "  ·  Sent";
                break;
            default:
                break;
        }
        if (sims.size() >= 2 && m.subId >= 0) {
            for (SubscriptionInfo s : sims) {
                if (s.getSubscriptionId() == m.subId) status += "  ·  SIM " + (s.getSimSlotIndex() + 1);
            }
        }
        TextView meta = Ui.text(this, Ui.full(m.date) + status, 12, statusColor);
        meta.setPadding(dp(4), dp(3), dp(4), 0);

        wrap.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrap.addView(meta);
        return wrap;
    }

    private void onMsgClick(Sms.Msg m) {
        if (m.type != Telephony.Sms.MESSAGE_TYPE_FAILED) return;
        new AlertDialog.Builder(this)
                .setMessage("Send this message again?")
                .setPositiveButton("Send again", (d, w) -> {
                    final Context app = getApplicationContext();
                    final int sub = currentSub();
                    io.execute(() -> {
                        Sms.deleteMessage(app, m.id);
                        SmsSender.send(app, m.address, m.body, sub);
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void onMsgLongClick(Sms.Msg m) {
        List<String> items = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        if (m.info != null && m.info.otp != null) {
            items.add("Copy OTP " + m.info.otp);
            acts.add(() -> copy(m.info.otp));
        }
        items.add("Copy message");
        acts.add(() -> copy(m.body));
        items.add("🗑  Delete message");
        acts.add(() -> {
            if (!Sms.isDefault(this)) {
                Toast.makeText(this, "Deleting works only when this is the main SMS app.", Toast.LENGTH_LONG).show();
                return;
            }
            final Context app = getApplicationContext();
            io.execute(() -> Sms.deleteMessage(app, m.id));
        });
        new AlertDialog.Builder(this)
                .setItems(items.toArray(new String[0]), (d, w) -> acts.get(w).run())
                .show();
    }

    private void clearChat() {
        if (thread <= 0 || msgs.isEmpty()) {
            Toast.makeText(this, "Nothing to clear", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!Sms.isDefault(this)) {
            Toast.makeText(this, "Clearing works only when this is the main SMS app.", Toast.LENGTH_LONG).show();
            return;
        }
        final long t = thread;
        new AlertDialog.Builder(this)
                .setMessage("Clear all messages in this chat?\n\nThis cannot be undone.")
                .setPositiveButton("Clear", (d, w) -> {
                    final Context app = getApplicationContext();
                    io.execute(() -> {
                        Sms.deleteThread(app, t);
                        main.post(this::finish);
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void copy(String s) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("text", s));
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- sending

    private void send() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        String dest = address != null ? address : to.getText().toString().trim();
        if (dest.isEmpty()) {
            Toast.makeText(this, "Type a phone number first", Toast.LENGTH_SHORT).show();
            to.requestFocus();
            return;
        }
        if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.SEND_SMS}, REQ_SEND);
            return;
        }
        if (address == null) {
            address = dest;
            title.setText(Contacts.name(this, dest));
            refreshHeader();
        }
        input.setText("");
        final Context app = getApplicationContext();
        final int sub = currentSub();
        io.execute(() -> {
            boolean ok = SmsSender.send(app, dest, text, sub);
            main.post(() -> {
                if (!ok) Toast.makeText(this, "Could not send. Check SIM and signal.", Toast.LENGTH_LONG).show();
                load();
                main.postDelayed(reload, 1500);   // non-default mode: the phone saves the sent SMS a moment later
            });
        });
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_SEND && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) send();
    }

    private void setupSims() {
        sims = SmsSender.sims(this);
        if (sims.size() < 2) {
            simBtn.setVisibility(View.GONE);
            return;
        }
        int def = SmsManager.getDefaultSmsSubscriptionId();
        simIndex = 0;
        for (int i = 0; i < sims.size(); i++) if (sims.get(i).getSubscriptionId() == def) simIndex = i;
        simBtn.setVisibility(View.VISIBLE);
        showSim();
    }

    /** Reply from the SIM the last message came in on. */
    private void chooseSimFromHistory() {
        if (simChosenFromHistory || sims.size() < 2 || msgs.isEmpty()) return;
        simChosenFromHistory = true;
        for (int j = msgs.size() - 1; j >= 0; j--) {
            Sms.Msg m = msgs.get(j);
            if (!m.incoming() || m.subId < 0) continue;
            for (int i = 0; i < sims.size(); i++) {
                if (sims.get(i).getSubscriptionId() == m.subId) {
                    simIndex = i;
                    showSim();
                    return;
                }
            }
            return;
        }
    }

    private void nextSim() {
        if (sims.size() < 2) return;
        simIndex = (simIndex + 1) % sims.size();
        showSim();
    }

    private void showSim() {
        SubscriptionInfo s = sims.get(simIndex);
        simBtn.setText("SIM " + (s.getSimSlotIndex() + 1));
    }

    private int currentSub() {
        return sims.size() >= 2 ? sims.get(simIndex).getSubscriptionId() : -1;
    }

    // ---------------------------------------------------------------- call & contacts

    private void call() {
        if (address == null) return;
        try {
            startActivity(Notif.callIntent(this, address));
        } catch (RuntimeException e) {
            Toast.makeText(this, "Could not start the call", Toast.LENGTH_SHORT).show();
        }
    }

    private void pickContact() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_PICK,
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI), REQ_PICK);
        } catch (RuntimeException e) {
            Toast.makeText(this, "No contacts app found", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != REQ_PICK || result != RESULT_OK || data == null || data.getData() == null) return;
        try (Cursor c = getContentResolver().query(data.getData(),
                new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String number = c.getString(0);
                to.setText(number);
                address = number;
                thread = -1;
                refreshHeader();
                load();
                input.requestFocus();
            }
        } catch (RuntimeException e) {
            Toast.makeText(this, "Could not read that contact", Toast.LENGTH_SHORT).show();
        }
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }
}
