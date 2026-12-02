package com.kharcha.app.notify;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.kharcha.app.data.Models.Txn;
import com.kharcha.app.data.Repo;
import com.kharcha.app.ui.DataBus;
import com.kharcha.app.widget.SpendWidget;

/** Handles a tag button pressed on the notification. */
public class TagActionReceiver extends BroadcastReceiver {

    public static final String EXTRA_TXN = "txn_id";
    public static final String EXTRA_TAG = "tag_id";

    @Override
    public void onReceive(Context context, Intent intent) {
        final long txnId = intent.getLongExtra(EXTRA_TXN, 0);
        final long tagId = intent.getLongExtra(EXTRA_TAG, 0);
        if (txnId <= 0) return;
        final Context app = context.getApplicationContext();
        Notifier.cancel(app, txnId);
        final PendingResult pending = goAsync();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Repo repo = Repo.get(app);
                    repo.setTag(txnId, tagId);
                    Txn t = repo.txn(txnId);
                    if (t != null) repo.tagSameShop(t.merchant, tagId, txnId);
                    SpendWidget.refreshAll(app);
                    DataBus.post();
                } catch (Throwable t) {
                    Log.e("KharchaTag", "tag failed", t);
                } finally {
                    pending.finish();
                }
            }
        }).start();
    }
}
