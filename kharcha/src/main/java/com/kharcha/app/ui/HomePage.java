package com.kharcha.app.ui;

import android.app.AlertDialog;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.data.Models;
import com.kharcha.app.data.Models.Group;
import com.kharcha.app.data.Models.GroupSummary;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Models.Totals;
import com.kharcha.app.data.Models.Txn;
import com.kharcha.app.data.Repo;
import com.kharcha.app.notify.Notifier;
import com.kharcha.app.widget.SpendWidget;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Home: this month's total, the few spends that still need a tag (tag them right here),
 * and the last few spends. Everything else lives in "All spends".
 */
final class HomePage extends Page {

    private static final int TO_TAG = 4;
    private static final int RECENT = 5;

    private TextView sync, month, total, today, perm, group, toTagLabel, empty;
    private LinearLayout toTagBox, toTag, recent;
    private ImageView eye;

    HomePage(MainActivity a) {
        super(a);
    }

    private static final class Data {
        Totals totals;
        double today;
        List<Txn> untagged;
        int untaggedCount;
        Map<Long, List<Tag>> suggestions = new HashMap<>();
        List<Txn> recent = new ArrayList<>();
        Map<Long, Tag> tags;
        GroupSummary ongoing;
    }

    @Override
    protected View create(LayoutInflater inf, ViewGroup parent) {
        View v = inf.inflate(R.layout.page_home, parent, false);
        sync = v.findViewById(R.id.hm_sync);
        month = v.findViewById(R.id.hm_month);
        total = v.findViewById(R.id.hm_total);
        today = v.findViewById(R.id.hm_today);
        perm = v.findViewById(R.id.hm_perm);
        group = v.findViewById(R.id.hm_group);
        toTagBox = v.findViewById(R.id.hm_totag_box);
        toTagLabel = v.findViewById(R.id.hm_totag_label);
        toTag = v.findViewById(R.id.hm_totag);
        recent = v.findViewById(R.id.hm_recent);
        empty = v.findViewById(R.id.hm_empty);
        eye = v.findViewById(R.id.hm_eye);

        eye.setOnClickListener(x -> {
            Privacy.toggle(a);
            refresh();
        });
        v.findViewById(R.id.hm_refresh).setOnClickListener(x -> a.syncInbox(true));
        v.findViewById(R.id.hm_settings).setOnClickListener(x -> settings());
        v.findViewById(R.id.hm_card).setOnClickListener(x ->
            AllSpendsActivity.open(a, Dates.monthStart(System.currentTimeMillis()), Repo.FILTER_ALL));
        v.findViewById(R.id.hm_all).setOnClickListener(x ->
            AllSpendsActivity.open(a, Dates.monthStart(System.currentTimeMillis()), Repo.FILTER_ALL));
        v.findViewById(R.id.hm_tag_all).setOnClickListener(x -> a.startActivity(QuickTagActivity.intent(a, 0, true)));
        v.findViewById(R.id.hm_add).setOnClickListener(x -> EditTxnActivity.openNew(a, Models.OUT));
        perm.setText("⚠ SMS access is off, so spends can't be read automatically. Tap to allow.");
        perm.setOnClickListener(x -> a.askSmsPermission());
        return v;
    }

    @Override
    void refresh() {
        if (!isReady()) return;
        sync.setText(a.syncLabel());
        perm.setVisibility(a.hasSms() ? View.GONE : View.VISIBLE);
        eye.setImageResource(Privacy.hidden(a) ? R.drawable.ic_visibility : R.drawable.ic_visibility_off);
        final long now = System.currentTimeMillis();
        final long from = Dates.monthStart(now);
        month.setText(Dates.monthLabel(from));
        Ui.async(a, () -> {
            Repo r = Repo.get(a);
            Data d = new Data();
            d.totals = r.totals(from, Dates.addMonths(from, 1));
            d.today = r.totals(Dates.dayStart(now), Dates.dayStart(now) + Dates.DAY).mySpend;
            d.untagged = r.untaggedRecent(TO_TAG);
            d.untaggedCount = r.untaggedCount();
            for (Txn t : d.untagged) d.suggestions.put(t.id, Notifier.suggestions(r, t, 3));
            Set<Long> shown = new HashSet<>();
            for (Txn t : d.untagged) shown.add(t.id);
            for (Txn t : r.recentSpends(RECENT + TO_TAG)) {
                if (d.recent.size() >= RECENT) break;
                if (!shown.contains(t.id)) d.recent.add(t);
            }
            d.tags = r.tagMap();
            for (Group g : r.groups()) {
                if (g.isOngoing()) {
                    d.ongoing = r.summary(g);
                    break;
                }
            }
            return d;
        }, this::bind);
    }

    private void bind(Data d) {
        total.setText(Privacy.money(a, d.totals.mySpend));
        today.setText(Privacy.money(a, d.today) + " today  ·  " + d.totals.spendCount
            + (d.totals.spendCount == 1 ? " spend" : " spends") + " this month");

        if (d.ongoing != null) {
            group.setVisibility(View.VISIBLE);
            group.setText("🧳  " + d.ongoing.group.name + " is on  ·  "
                + Privacy.money(a, d.ongoing.total()) + " so far  ›");
            final long id = d.ongoing.group.id;
            group.setOnClickListener(x -> GroupActivity.open(a, id));
        } else {
            group.setVisibility(View.GONE);
        }

        // "To tag" only when something needs it
        toTag.removeAllViews();
        if (d.untagged.isEmpty()) {
            toTagBox.setVisibility(View.GONE);
        } else {
            toTagBox.setVisibility(View.VISIBLE);
            toTagLabel.setText(d.untaggedCount == 1 ? "1 to tag" : d.untaggedCount + " to tag");
            LayoutInflater inf = LayoutInflater.from(a);
            for (final Txn t : d.untagged) {
                final View card = inf.inflate(R.layout.item_totag, toTag, false);
                ((TextView) card.findViewById(R.id.tt_title)).setText(t.merchant == null ? "Unknown" : t.merchant);
                ((TextView) card.findViewById(R.id.tt_sub)).setText(Dates.shortWhen(t.ts));
                ((TextView) card.findViewById(R.id.tt_amount)).setText(Privacy.money(a, t.amount));
                card.findViewById(R.id.tt_head).setOnClickListener(x -> EditTxnActivity.open(a, t.id));
                FlowLayout chips = card.findViewById(R.id.tt_chips);
                List<Tag> picks = d.suggestions.get(t.id);
                if (picks != null) {
                    for (final Tag tag : picks) {
                        TextView c = Views.chip(a, tag.label(), false);
                        c.setOnClickListener(x -> tagInline(card, t, tag.id));
                        chips.addView(c);
                    }
                }
                TextView more = Views.chip(a, "More…", false);
                more.setOnClickListener(x -> Pickers.tag(a, "Tag " + t.merchant, tagId -> tagInline(card, t, tagId)));
                chips.addView(more);
                toTag.addView(card);
            }
        }

        recent.removeAllViews();
        for (Txn t : d.recent) recent.addView(Views.txnRow(a, recent, t, d.tags));
        boolean nothing = d.recent.isEmpty() && d.untagged.isEmpty();
        empty.setVisibility(nothing ? View.VISIBLE : View.GONE);
        empty.setText(a.hasSms() ? "No spends yet. They show up here as SMS arrive." : "Allow SMS access to see your spends here.");
    }

    /** Saves the tag, fades the card out, and tags other untagged spends from the same shop. */
    private void tagInline(final View card, final Txn t, final long tagId) {
        card.animate().alpha(0f).setDuration(200).start();
        Ui.async(a, () -> {
            Repo r = Repo.get(a);
            r.setTag(t.id, tagId);
            int more = r.tagSameShop(t.merchant, tagId, t.id);
            Notifier.cancel(a, t.id);
            SpendWidget.refreshAll(a);
            return more;
        }, more -> {
            if (more > 0) Ui.toast(a, "Also tagged " + more + " more from " + t.merchant);
            refresh();
        });
    }

    private void settings() {
        final String[] items = {
            "Hide amounts every time I open Kharcha",
            "Show shops and amounts on the home screen widget"
        };
        final boolean[] on = {Privacy.hideOnOpen(a), Privacy.widgetAlwaysDetails(a)};
        new AlertDialog.Builder(a)
            .setTitle("Privacy")
            .setMultiChoiceItems(items, on, (dlg, which, checked) -> on[which] = checked)
            .setPositiveButton("Save", (dlg, w) -> {
                Privacy.setHideOnOpen(a, on[0]);
                Privacy.setWidgetAlwaysDetails(a, on[1]);
                SpendWidget.refreshAll(a);
                refresh();
            })
            .setNegativeButton("Cancel", null)
            .show();
    }
}
