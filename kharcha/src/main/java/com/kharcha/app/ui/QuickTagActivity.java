package com.kharcha.app.ui;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.data.Models;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Models.Group;
import com.kharcha.app.data.Models.Txn;
import com.kharcha.app.data.Repo;
import com.kharcha.app.notify.Notifier;
import com.kharcha.app.widget.SpendWidget;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Bottom sheet to tag a spend in one tap. Opened from the notification, the widget,
 * or a long-press. In chain mode it moves on to the next untagged spend.
 */
public class QuickTagActivity extends Activity {

    private static final String EXTRA_TXN = "txn_id";
    private static final String EXTRA_CHAIN = "chain";

    /** txnId 0 with chain=true starts from the newest untagged spend. */
    public static Intent intent(Context c, long txnId, boolean chain) {
        Intent i = new Intent(c, QuickTagActivity.class);
        i.putExtra(EXTRA_TXN, txnId);
        i.putExtra(EXTRA_CHAIN, chain);
        return i;
    }

    public static PendingIntent pending(Context c, long txnId, boolean chain) {
        Intent i = intent(c, txnId, chain);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        int code = (int) (txnId * 2 + (chain ? 1 : 0));
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static final class Snap {
        Txn txn;
        List<Tag> tags;
        long suggested;
        Group group;
        int remaining;
    }

    private boolean chain;
    private final Set<Long> skipped = new HashSet<>();
    private Txn current;
    private volatile int learned;

    private TextView amount, merchant, trip, count;
    private FlowLayout tagFlow;
    private View skip;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_quick_tag);
        Window w = getWindow();
        w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        w.setGravity(Gravity.BOTTOM);

        amount = findViewById(R.id.qt_amount);
        merchant = findViewById(R.id.qt_merchant);
        trip = findViewById(R.id.qt_trip);
        count = findViewById(R.id.qt_count);
        tagFlow = findViewById(R.id.qt_tags);
        skip = findViewById(R.id.qt_skip);

        chain = getIntent().getBooleanExtra(EXTRA_CHAIN, false);
        skip.setVisibility(chain ? View.VISIBLE : View.GONE);

        findViewById(R.id.qt_close).setOnClickListener(v -> finish());
        findViewById(R.id.qt_more).setOnClickListener(v -> {
            if (current == null) return;
            EditTxnActivity.open(this, current.id);
            finish();
        });
        findViewById(R.id.qt_excl).setOnClickListener(v -> {
            if (current == null) return;
            final long id = current.id;
            apply(() -> Repo.get(this).setKind(id, Models.KIND_EXCLUDED));
        });
        skip.setOnClickListener(v -> {
            if (current != null) skipped.add(current.id);
            load(0);
        });

        load(getIntent().getLongExtra(EXTRA_TXN, 0));
    }

    private void load(final long txnId) {
        Ui.async(this, () -> {
            Repo r = Repo.get(this);
            Snap s = new Snap();
            s.tags = r.tags();
            s.txn = txnId > 0 ? r.txn(txnId) : null;
            if (s.txn == null && chain) {
                for (Txn t : r.untaggedRecent(60)) {
                    if (!skipped.contains(t.id)) {
                        s.txn = t;
                        break;
                    }
                }
            }
            if (s.txn != null) {
                s.suggested = r.lastTagForMerchant(s.txn.merchant);
                List<Group> gs = r.groupsFor(s.txn);
                if (!gs.isEmpty()) s.group = gs.get(0);
            }
            s.remaining = r.untaggedCount();
            return s;
        }, this::show);
    }

    private void show(Snap s) {
        if (s.txn == null) {
            Ui.toast(this, chain ? "All spends tagged ✓" : "That spend was deleted");
            finish();
            return;
        }
        current = s.txn;
        amount.setText(Money.fmt(current.amount));
        merchant.setText((current.merchant == null ? "Unknown" : current.merchant) + "  ·  " + Dates.shortWhen(current.ts));
        if (s.group != null) {
            trip.setVisibility(View.VISIBLE);
            trip.setText("In " + s.group.name);
        } else {
            trip.setVisibility(View.GONE);
        }
        count.setText(chain && s.remaining > 1 ? s.remaining + " untagged · pick a tag" : "Pick a tag");

        List<Tag> ordered = new ArrayList<>();
        for (Tag t : s.tags) if (t.id == s.suggested) ordered.add(t);
        for (Tag t : s.tags) if (t.id != s.suggested) ordered.add(t);

        tagFlow.removeAllViews();
        for (final Tag tag : ordered) {
            TextView c = Views.chip(this, tag.label(), tag.id == current.tagId);
            final long tagId = tag.id;
            final long txnId = current.id;
            final String shop = current.merchant;
            c.setOnClickListener(v -> apply(() -> {
                Repo r = Repo.get(this);
                r.setTag(txnId, tagId);
                learned = r.tagSameShop(shop, tagId, txnId);
            }));
            tagFlow.addView(c);
        }
        TextView add = Views.chip(this, "+ New tag", false);
        add.setOnClickListener(v -> {
            final long txnId = current.id;
            final String shop = current.merchant;
            Ui.askText(this, "New tag", "e.g. Petrol, Chai, Gym", null, name ->
                apply(() -> {
                    Repo r = Repo.get(this);
                    long tagId = r.addTag(name, "");
                    r.setTag(txnId, tagId);
                    learned = r.tagSameShop(shop, tagId, txnId);
                }));
        });
        tagFlow.addView(add);
    }

    /** Saves, then either moves to the next untagged spend (chain) or closes. */
    private void apply(final Runnable write) {
        final Context app = getApplicationContext();
        final long id = current.id;
        final String shop = current.merchant;
        learned = 0;
        Ui.async(this, () -> {
            write.run();
            Notifier.cancel(app, id);
            SpendWidget.refreshAll(app);
            return true;
        }, ok -> {
            DataBus.post();
            if (learned > 0) Ui.toast(this, "Also tagged " + learned + " more from " + shop);
            if (chain) load(0);
            else finish();
        });
    }
}
