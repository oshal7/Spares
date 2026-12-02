package com.kharcha.app.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.data.Models;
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

/** Every spend, month by month, grouped by day. Long-press to select several. */
public class AllSpendsActivity extends Activity {

    private static final String EXTRA_MONTH = "month";
    private static final String EXTRA_FILTER = "filter";

    public static void open(Context c, long monthStart, int filter) {
        Intent i = new Intent(c, AllSpendsActivity.class);
        i.putExtra(EXTRA_MONTH, monthStart);
        i.putExtra(EXTRA_FILTER, filter);
        c.startActivity(i);
    }

    private static final class Data {
        Totals totals;
        List<TagStat> stats;
        List<Txn> list;
        Map<Long, Tag> tags;
    }

    private long monthStart;
    private int filter;
    private TextView month, total, sub, sub2, empty;
    private LinearLayout bars, list;
    private FlowLayout filters;
    private ImageView eye;

    private final Set<Long> selected = new LinkedHashSet<>();
    private final Map<Long, View> rows = new HashMap<>();
    private View selBar;
    private TextView selCount;

    private final Runnable onData = this::refresh;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_all_spends);
        monthStart = getIntent().getLongExtra(EXTRA_MONTH, Dates.monthStart(System.currentTimeMillis()));
        filter = getIntent().getIntExtra(EXTRA_FILTER, Repo.FILTER_ALL);

        month = findViewById(R.id.sp_month);
        total = findViewById(R.id.sp_total);
        sub = findViewById(R.id.sp_sub);
        sub2 = findViewById(R.id.sp_sub2);
        empty = findViewById(R.id.sp_empty);
        bars = findViewById(R.id.sp_bars);
        list = findViewById(R.id.sp_list);
        filters = findViewById(R.id.sp_filters);
        eye = findViewById(R.id.as_eye);
        selBar = findViewById(R.id.sel_bar);
        selCount = findViewById(R.id.sel_count);

        findViewById(R.id.as_back).setOnClickListener(v -> finish());
        eye.setOnClickListener(v -> {
            Privacy.toggle(this);
            refresh();
        });
        findViewById(R.id.sp_prev).setOnClickListener(v -> shiftMonth(-1));
        findViewById(R.id.sp_next).setOnClickListener(v -> shiftMonth(1));
        findViewById(R.id.sp_add).setOnClickListener(v -> EditTxnActivity.openNew(this, Models.OUT));
        findViewById(R.id.sel_close).setOnClickListener(v -> clearSelection());
        findViewById(R.id.sel_tag).setOnClickListener(v -> bulkTag());
        findViewById(R.id.sel_group).setOnClickListener(v -> bulkGroup());
        findViewById(R.id.sel_excl).setOnClickListener(v -> bulkExclude());
    }

    @Override
    protected void onResume() {
        super.onResume();
        DataBus.add(onData);
        refresh();
    }

    @Override
    protected void onPause() {
        super.onPause();
        DataBus.remove(onData);
    }

    @Override
    public void onBackPressed() {
        if (!selected.isEmpty()) clearSelection();
        else super.onBackPressed();
    }

    private void shiftMonth(int n) {
        monthStart = Dates.addMonths(monthStart, n);
        clearSelection();
        refresh();
    }

    private void buildFilters() {
        filters.removeAllViews();
        String[] names = {"All", "Untagged", "Lent & not counted"};
        int[] values = {Repo.FILTER_ALL, Repo.FILTER_UNTAGGED, Repo.FILTER_EXCLUDED};
        for (int i = 0; i < names.length; i++) {
            final int value = values[i];
            TextView c = Views.chip(this, names[i], filter == value);
            c.setOnClickListener(x -> {
                filter = value;
                clearSelection();
                refresh();
            });
            filters.addView(c);
        }
    }

    private void refresh() {
        final long from = monthStart;
        final long to = Dates.addMonths(from, 1);
        final int f = filter;
        month.setText(Dates.monthLabel(from));
        eye.setImageResource(Privacy.hidden(this) ? R.drawable.ic_visibility : R.drawable.ic_visibility_off);
        buildFilters();
        Ui.async(this, () -> {
            Repo r = Repo.get(this);
            Data d = new Data();
            d.totals = r.totals(from, to);
            d.stats = r.tagBreakdown(from, to);
            d.list = r.spends(from, to, f);
            d.tags = r.tagMap();
            return d;
        }, this::bind);
    }

    private void bind(Data d) {
        Totals t = d.totals;
        total.setText(Privacy.money(this, t.mySpend));
        sub.setText(t.spendCount + (t.spendCount == 1 ? " spend" : " spends"));
        List<String> parts = new ArrayList<>();
        if (t.paidForOthers > 0.005) parts.add(Privacy.money(this, t.paidForOthers) + " paid for others");
        if (t.lent > 0.005) parts.add(Privacy.money(this, t.lent) + " lent");
        if (t.excludedOut > 0.005) parts.add(Privacy.money(this, t.excludedOut) + " not counted");
        sub2.setVisibility(parts.isEmpty() ? View.GONE : View.VISIBLE);
        sub2.setText(Views.join(parts));

        Views.bars(this, bars, d.stats, d.tags, 6);

        list.removeAllViews();
        rows.clear();
        long day = -1;
        for (int i = 0; i < d.list.size(); i++) {
            final Txn x = d.list.get(i);
            long thisDay = Dates.dayStart(x.ts);
            if (thisDay != day) {
                day = thisDay;
                list.addView(dayHeader(thisDay, d.list, i));
            }
            View row = Views.txnRow(this, list, x, d.tags);
            row.setOnClickListener(v -> {
                if (!selected.isEmpty()) toggle(x.id);
                else EditTxnActivity.open(this, x.id);
            });
            row.setOnLongClickListener(v -> {
                toggle(x.id);
                return true;
            });
            if (selected.contains(x.id)) Views.markSelected(this, row, true);
            rows.put(x.id, row);
            list.addView(row);
        }
        selected.retainAll(rows.keySet());
        updateSelBar();

        empty.setVisibility(d.list.isEmpty() ? View.VISIBLE : View.GONE);
        empty.setText(filter == Repo.FILTER_UNTAGGED ? "Everything this month is tagged ✓" : "No spends here.");
    }

    /** "Today · ₹340" style header with the day's counted total. */
    private View dayHeader(long day, List<Txn> all, int from) {
        double sum = 0;
        for (int i = from; i < all.size(); i++) {
            Txn t = all.get(i);
            if (Dates.dayStart(t.ts) != day) break;
            if (t.kind == Models.KIND_NORMAL) sum += t.myShare;
        }
        long today = Dates.dayStart(System.currentTimeMillis());
        String name = day == today ? "Today" : day == today - Dates.DAY ? "Yesterday" : Dates.weekdayDay(day);
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4), Ui.dp(this, 8));
        TextView left = new TextView(this);
        left.setText(name);
        left.setTextColor(getColor(R.color.text2));
        left.setTextSize(13);
        left.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        TextView right = new TextView(this);
        right.setText(Privacy.money(this, sum));
        right.setTextColor(getColor(R.color.text3));
        right.setTextSize(13);
        h.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        h.addView(right);
        return h;
    }

    // ───────────── selecting several spends ─────────────

    private void toggle(long id) {
        if (!selected.remove(id)) selected.add(id);
        View row = rows.get(id);
        if (row != null) Views.markSelected(this, row, selected.contains(id));
        updateSelBar();
    }

    private void updateSelBar() {
        selBar.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
        selCount.setText(selected.size() + " selected");
    }

    private void clearSelection() {
        for (Long id : selected) {
            View row = rows.get(id);
            if (row != null) Views.markSelected(this, row, false);
        }
        selected.clear();
        updateSelBar();
    }

    private void bulkTag() {
        final List<Long> ids = new ArrayList<>(selected);
        Pickers.tag(this, "Tag " + ids.size() + " spends as", tagId ->
            Ui.async(this, () -> {
                Repo.get(this).setTagMany(ids, tagId);
                SpendWidget.refreshAll(this);
                return ids.size();
            }, n -> {
                Ui.toast(this, "Tagged " + n + " spends");
                clearSelection();
                DataBus.post();
            }));
    }

    private void bulkGroup() {
        final List<Long> ids = new ArrayList<>(selected);
        Pickers.group(this, "Add " + ids.size() + " spends to", groupId ->
            Ui.async(this, () -> {
                Repo.get(this).setMembers(groupId, ids, Models.MEMBER_IN);
                return Repo.get(this).group(groupId);
            }, g -> {
                Ui.toast(this, "Added " + ids.size() + " spends to " + (g == null ? "the group" : g.name));
                clearSelection();
                DataBus.post();
            }));
    }

    private void bulkExclude() {
        final List<Long> ids = new ArrayList<>(selected);
        Ui.confirm(this, "Mark " + ids.size() + " as not a spend?", "They stay in the list but aren't counted in your spends.",
            "Not a spend", () -> Ui.async(this, () -> {
                Repo.get(this).setKindMany(ids, Models.KIND_EXCLUDED);
                SpendWidget.refreshAll(this);
                return true;
            }, ok -> {
                clearSelection();
                DataBus.post();
            }));
    }
}
