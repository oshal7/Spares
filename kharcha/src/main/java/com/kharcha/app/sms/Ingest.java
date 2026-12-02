package com.kharcha.app.sms;

import android.content.Context;
import android.util.Log;

import com.kharcha.app.data.Models;
import com.kharcha.app.data.Models.Txn;
import com.kharcha.app.data.Repo;
import com.kharcha.app.notify.Notifier;
import com.kharcha.app.ui.DataBus;

/** One place where an SMS becomes a saved transaction. */
public final class Ingest {

    private static final String TAG = "KharchaIngest";
    private static final Object LOCK = new Object();

    private Ingest() {}

    /**
     * @param live true when the SMS just arrived (shows the quick-tag notification)
     * @return the saved txn, or null if skipped / duplicate
     */
    public static Txn ingest(Context ctx, String sender, String body, long ts, boolean live) {
        if (body == null) return null;
        String text = body.trim();
        SmsParser.Result r = SmsParser.parse(text);
        if (!r.valid) {
            Log.d(TAG, "skip: " + r.reason);
            return null;
        }
        Txn t;
        synchronized (LOCK) {
            Repo repo = Repo.get(ctx);
            if (repo.isDuplicate(text, ts)) return null;
            t = new Txn();
            t.direction = r.direction == SmsParser.OUT ? Models.OUT : Models.IN;
            t.kind = Models.KIND_NORMAL;
            t.amount = r.amount;
            t.myShare = r.amount;
            t.merchant = r.merchant != null ? r.merchant : SmsParser.senderLabel(sender);
            t.sender = sender;
            t.body = text;
            t.ts = ts;
            t.source = Models.SRC_SMS;
            // Same shop as an earlier tagged spend -> same tag (only when the shop was read from the SMS,
            // not the bank-code fallback, which would lump unrelated spends together).
            if (t.direction == Models.OUT && r.merchant != null) {
                long tag = repo.lastTagForMerchant(r.merchant);
                if (tag > 0) {
                    t.tagId = tag;
                    t.autoTag = true;
                }
            }
            repo.insertTxn(t);
        }
        if (live) {
            if (t.direction == Models.OUT) Notifier.promptTag(ctx, t);
            DataBus.post();
        }
        return t;
    }
}
