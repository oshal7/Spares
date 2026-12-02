package com.kharcha.app.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.data.Models;
import com.kharcha.app.data.Models.Group;
import com.kharcha.app.data.Models.GroupSummary;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Models.TagStat;
import com.kharcha.app.data.Models.Totals;
import com.kharcha.app.data.Models.Txn;
import com.kharcha.app.data.Repo;
import com.kharcha.app.widget.SpendWidget;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Section 1: what I spent this month. Long-press a spend to select several. */
final class SpendsPage extends Page {

    private TextView sync, month, total, sub, sub2, perm, groupBanner, untagged, empty;
    private LinearLayout bars, list;
    private FlowLayout filters;
    private int filter = Repo.FILTER_ALL;

    private final Set<Long> selected = new LinkedHashSet<>();
    private final Map<Long, View> rows = new HashMap<>();
    private View selBar;
    private TextView selCount;

    SpendsPage(MainActivity a) {
        super(a);
    }

    private static final class Data {
        Totals totals;
        double today;
        List<TagStat> stats;
        List<Txn> list;
        Map<Long, Tag> tags;
        GroupSummary ongoing;
        int untagged;
    }

    @Override
    protected View create(LayoutInflater inf, ViewGroup parent) {
        View v = inf.inflate(R.layout.page_spends, parent, false);
        sync = v.findViewById(R.id.sp_sync);
        month = v.findViewById(R.id.sp_month);
        total = v.findViewById(R.id.sp_total);
        sub = v.findViewById(R.id.sp_sub);
        sub2 = v.findViewById(R.id.sp_sub2);
        perm = v.findViewById(R.id.sp_perm);
        groupBanner = v.findViewById(R.id.sp_trip);
        untagged = v.findViewById(R.id.sp_untagged);
        empty = v.findViewById(R.id.sp_empty);
        bars = v.findViewById(R.id.sp_bars);
        list = v.findViewById(R.id.sp_list);
        filters = v.findViewById(R.id.sp_filters);

        v.findViewById(R.id.sp_refresh).setOnClickListener(x -> a.syncInbox(true));
        v.findViewById(R.id.sp_prev).setOnClickListener(x -> a.shiftMonth(-1));
        v.findViewById(R.id.sp_next).setOnClickListener(x -> a.shiftMonth(1));
        v.findViewById(R.id.sp_add).setOnClickListener(x -> EditTxnActivity.openNew(a, Models.OUT));
        perm.setText("⚠ SMS access is off, so spends can't be read automatically. Tap to allow.");
        perm.setOnClickListener(x -> a.askSmsPermission());
        untagged.setOnClickListener(x -> a.startActivity(QuickTagActivity.intent(a, 0, true)));

        selBar = a.findViewById(R.id.sel_bar);
        selCount = a.findViewById(R.id.sel_count);
        a.findViewById(R.id.sel_close).setOnClickListener(x -> clearSelection());
        a.findViewById(R.id.sel_tag).setOnClickListener(x -> bulkTag());
        a.findViewById(R.id.sel_group).setOnClickListener(x -> bulkGroup());
        a.findViewById(R.id.sel_excl).setOnClickListener(x -> bulkExclude());
        return v;
    }

    private void buildFilters() {
        filters.removeAllViews();
        String[] names = {"All", "Untagged", "Lent & not counted"};
        int[] values = {Repo.FILTER_ALL, Repo.FILTER_UNTAGGED, Repo.FILTER_EXCLUDED};
        for (int i = 0; i < names.length; i++) {
            final int value = values[i];
            TextView c = Views.chip(a, names[i], filter == value);
            c.setOnClickListener(x -> {
                filter = value;
                clearSelection();
                refresh();
            });
            filters.addView(c);
        }
    }

    @Override
    void refresh() {
        if (!isReady()) return;
        final long from = a.monthStart;
        final long to = Dates.addMonths(from, 1);
        final int f = filter;
        month.setText(Dates.monthLabel(from));
        sync.setText(a.syncLabel());
        perm.setVisibility(a.hasSms() ? View.GONE : View.VISIBLE);
        buildFilters();

        Ui.async(a, () -> {
            Repo r = Repo.get(a);
            Data d = new Data();
            d.totals = r.totals(from, to);
            long now = System.currentTimeMillis();
            d.today = r.totals(Dates.dayStart(now), Dates.dayStart(now) + Dates.DAY).mySpend;
            d.stats = r.tagBreakdown(from, to);
            d.list = r.spends(from, to, f);
            d.tags = r.tagMap();
            for (Group g : r.groups()) {
                if (g.isOngoing()) {
                    d.ongoing = r.summary(g);
                    break;
                }
            }
            d.untagged = r.untaggedCount();
            return d;
        }, this::bind);
    }

    private void bind(final Data d) {
        Totals t = d.totals;
        total.setText(Money.fmt(t.mySpend));
        sub.setText(t.spendCount + (t.spendCount == 1 ? " spend" : " spends") + "  ·  " + Money.fmt(d.today) + " today");

        List<String> parts = new ArrayList<>();
        if (t.paidForOthers > 0.005) parts.add(Money.fmt(t.paidForOthers) + " paid for others");
        if (t.lent > 0.005) parts.add(Money.fmt(t.lent) + " lent");
        if (t.excludedOut > 0.005) parts.add(Money.fmt(t.excludedOut) + " not counted");
        if (parts.isEmpty()) {
            sub2.setVisibility(View.GONE);
        } else {
            sub2.setVisibility(View.VISIBLE);
            sub2.setText(join(parts));
        }

        if (d.ongoing != null) {
            groupBanner.setVisibility(View.VISIBLE);
            groupBanner.setText("🧳  " + d.ongoing.group.name + " is on  ·  " + Money.fmt(d.ongoing.total())
                + " so far  ›");
            final long id = d.ongoing.group.id;
            groupBanner.setOnClickListener(x -> GroupActivity.open(a, id));
        } else {
            groupBanner.setVisibility(View.GONE);
        }

        if (d.untagged > 0) {
            untagged.setVisibility(View.VISIBLE);
            untagged.setText("🏷  " + d.untagged + (d.untagged == 1 ? " spend needs" : " spends need")
                + " a tag  ·  Tag now ›");
        } else {
            untagged.setVisibility(View.GONE);
        }

        Views.bars(a, bars, d.stats, d.tags, 6);

        list.removeAllViews();
        rows.clear();
        for (final Txn x : d.list) {
            View row = Views.txnRow(a, list, x, d.tags);
            row.setOnClickListener(v -> {
                if (!selected.isEmpty()) toggle(x.id);
                else EditTxnActivity.open(a, x.id);
            });
            row.setOnLongClickListener(v -> {
                toggle(x.id);
                return true;
            });
            if (selected.contains(x.id)) Views.markSelected(a, row, true);
            rows.put(x.id, row);
            list.addView(row);
        }
        // drop selections that are no longer on screen
        selected.retainAll(rows.keySet());
        updateSelBar();

        if (d.list.isEmpty()) {
            empty.setVisibility(View.VISIBLE);
            empty.setText(filter == Repo.FILTER_UNTAGGED ? "Everything this month is tagged ✓"
                : a.hasSms() ? "No spends this month yet." : "Allow SMS access to see your spends here.");
        } else {
            empty.setVisibility(View.GONE);
        }
    }

    // ───────────── selecting several spends ─────────────

    private void toggle(long id) {
        if (!selected.remove(id)) selected.add(id);
        View row = rows.get(id);
        if (row != null) Views.markSelected(a, row, selected.contains(id));
        updateSelBar();
    }

    private void updateSelBar() {
        if (selBar == null) return;
        selBar.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
        selCount.setText(selected.size() + " selected");
    }

    boolean isSelecting() {
        return !selected.isEmpty();
    }

    void clearSelection() {
        for (Long id : selected) {
            View row = rows.get(id);
            if (row != null) Views.markSelected(a, row, false);
        }
        selected.clear();
        updateSelBar();
    }

    private void bulkTag() {
        final List<Long> ids = new ArrayList<>(selected);
        Pickers.tag(a, "Tag " + ids.size() + " spends as", tagId ->
            Ui.async(a, () -> {
                Repo r = Repo.get(a);
                r.setTagMany(ids, tagId);
                SpendWidget.refreshAll(a);
                return ids.size();
            }, n -> {
                Ui.toast(a, "Tagged " + n + " spends");
                clearSelection();
                refresh();
            }));
    }

    private void bulkGroup() {
        final List<Long> ids = new ArrayList<>(selected);
        Pickers.group(a, "Add " + ids.size() + " spends to", groupId ->
            Ui.async(a, () -> {
                Repo.get(a).setMembers(groupId, ids, Models.MEMBER_IN);
                return Repo.get(a).group(groupId);
            }, g -> {
                Ui.toast(a, "Added " + ids.size() + " spends to " + (g == null ? "the group" : g.name));
                clearSelection();
                refresh();
            }));
    }

    private void bulkExclude() {
        final List<Long> ids = new ArrayList<>(selected);
        Ui.confirm(a, "Mark " + ids.size() + " as not a spend?", "They stay in the list but aren't counted in your spends.",
            "Not a spend", () -> Ui.async(a, () -> {
                Repo.get(a).setKindMany(ids, Models.KIND_EXCLUDED);
                SpendWidget.refreshAll(a);
                return true;
            }, ok -> {
                clearSelection();
                refresh();
            }));
    }

    static String join(List<String> parts) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) b.append("  ·  ");
            b.append(parts.get(i));
        }
        return b.toString();
    }
}
