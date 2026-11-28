package com.shivarghya.messages;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Telephony;

/** Result of sending: marks the saved message Sent or Failed. */
public class SmsStatusReceiver extends BroadcastReceiver {
    static final String ACTION = "com.shivarghya.messages.SMS_SENT";

    @Override
    public void onReceive(Context c, Intent intent) {
        Uri u = intent.getData();
        if (u == null) return;
        boolean failed = getResultCode() != Activity.RESULT_OK;
        boolean last = intent.getBooleanExtra("last", true);
        ContentValues v = new ContentValues();
        if (failed) {
            v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_FAILED);
            v.put(Telephony.Sms.ERROR_CODE, getResultCode());
        } else if (last) {
            if (currentType(c, u) == Telephony.Sms.MESSAGE_TYPE_FAILED) return;  // an earlier part failed
            v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT);
        } else {
            return;
        }
        try {
            c.getContentResolver().update(u, v, null, null);
        } catch (RuntimeException ignored) {
        }
    }

    private static int currentType(Context c, Uri u) {
        try (Cursor cur = c.getContentResolver().query(u, new String[]{Telephony.Sms.TYPE}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) return cur.getInt(0);
        } catch (RuntimeException ignored) {
        }
        return -1;
    }
}
