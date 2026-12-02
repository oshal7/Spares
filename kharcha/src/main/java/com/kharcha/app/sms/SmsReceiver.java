package com.kharcha.app.sms;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.util.Log;

import com.kharcha.app.widget.SpendWidget;

/**
 * Fires the moment an SMS arrives, even when the app is closed.
 * Saves straight to the database on a short background thread (no foreground service needed).
 */
public class SmsReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;

        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (parts == null || parts.length == 0) return;

        StringBuilder body = new StringBuilder();
        String sender = null;
        for (SmsMessage m : parts) {
            if (m == null) continue;
            if (sender == null) sender = m.getDisplayOriginatingAddress();
            if (m.getMessageBody() != null) body.append(m.getMessageBody());
        }
        final String from = sender;
        final String text = body.toString();
        if (text.trim().isEmpty()) return;

        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (Ingest.ingest(app, from, text, System.currentTimeMillis(), true) != null) {
                        SpendWidget.refreshAll(app);
                    }
                } catch (Throwable t) {
                    Log.e("KharchaSms", "ingest failed", t);
                } finally {
                    pending.finish();
                }
            }
        }).start();
    }
}
