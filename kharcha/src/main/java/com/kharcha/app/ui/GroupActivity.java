package com.kharcha.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioGroup;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.data.Models;
import com.kharcha.app.data.Models.Addon;
import com.kharcha.app.data.Models.Group;
import com.kharcha.app.data.Models.GroupSummary;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Models.TagStat;
import com.kharcha.app.data.Models.Txn;
import com.kharcha.app.data.Repo;
import com.kharcha.app.widget.SpendWidget;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One group: total (you + others), by tag, every spend; add amounts or pick spends by hand. */
public class GroupActivity extends Activity {

    private static final String EXTRA_ID = "group_id";

    public static void open(Context c, long id) {
        Intent i = new Intent(c, GroupActivity.class);
        i.putExtra(EXTRA_ID, id);
        c.startActivity(i);
    }

    private static final class Data {
        GroupSummary s;
        List<TagStat> stats;
        Map<Long, Tag> tags;
    }

    private long id;
    private GroupSummary current;
    private TextView title, rules, total, split, sub, empty, addonsLabel, end;
    private LinearLayout bars, list, addons;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_group);
        id = getIntent().getLongExtra(EXTRA_ID, 0);
        title = findViewById(R.id.gd_title);
        rules = findViewById(R.id.gd_rules);
        total = findViewById(R.id.gd_total);
        split = findViewById(R.id.gd_split);
        sub = findViewById(R.id.gd_sub);
        empty = findViewById(R.id.gd_empty);
        addonsLabel = findViewById(R.id.gd_addons_label);
        end = findViewById(R.id.gd_end);
        bars = findViewById(R.id.gd_bars);
        list = findViewById(R.id.gd_list);
        addons = findViewById(R.id.gd_addons);

        findViewById(R.id.gd_back).setOnClickListener(v -> finish());
        findViewById(R.id.gd_edit).setOnClickListener(v -> GroupEditActivity.open(this, id));
        findViewById(R.id.gd_add_amount).setOnClickListener(v -> addAmount());
        findViewById(R.id.gd_add_spends).setOnClickListener(v -> pickSpends());
        findViewById(R.id.gd_delete).setOnClickListener(v -> {
            if (current == null) return;
            Ui.confirm(this, "Delete " + current.group.name + "?",
                "The group and its hand-added amounts go away. Your spends stay as they are.", "Delete", () ->
                    Ui.async(this, () -> {
                        Repo.get(this).deleteGroup(id);
                        return true;
                    }, ok -> {
                        DataBus.post();
                        finish();
                    }));
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        Ui.async(this, () -> {
            Repo r = Repo.get(this);
            Group g = r.group(id);
            Data d = new Data();
            if (g == null) return d;
            d.s = r.summary(g);
            d.stats = r.tagBreakdown(d.s.txns);
            d.tags = r.tagMap();
            return d;
        }, this::show);
    }

    private void show(final Data d) {
        if (d.s == null) {
            finish();
            return;
        }
        current = d.s;
        final GroupSummary s = d.s;
        final Group g = s.group;
        title.setText(g.name);
        rules.setText(Views.rules(g, d.tags) + (g.isOngoing() ? "  ·  on now" : ""));
        total.setText(Privacy.money(this, s.total()));

        // who paid what: me + each person from the add-ons
        Map<String, Double> byPerson = new LinkedHashMap<>();
        byPerson.put("You", s.mine);
        for (Addon a : s.addons) {
            String who = a.paidBy == null || a.paidBy.trim().isEmpty() ? "Others" : a.paidBy.trim();
            Double v = byPerson.get(who);
            byPerson.put(who, (v == null ? 0 : v) + a.amount);
        }
        List<String> who = new ArrayList<>();
        for (Map.Entry<String, Double> e : byPerson.entrySet()) who.add(e.getKey() + " " + Privacy.money(this, e.getValue()));
        split.setText(Views.join(who));

        List<String> parts = new ArrayList<>();
        parts.add(s.count + (s.count == 1 ? " spend" : " spends"));
        if (g.useDates) {
            int days = Dates.daysBetween(g.startTs, g.endTs);
            parts.add(days + (days == 1 ? " day" : " days") + " · " + Privacy.money(this, s.total() / days) + " a day");
        }
        if (s.paidForOthers > 0.005) parts.add(Privacy.money(this, s.paidForOthers) + " paid for others");
        if (s.lent > 0.005) parts.add(Privacy.money(this, s.lent) + " lent");
        sub.setText(Views.join(parts));

        Views.bars(this, bars, d.stats, d.tags, 20);

        addons.removeAllViews();
        addonsLabel.setVisibility(s.addons.isEmpty() ? View.GONE : View.VISIBLE);
        LayoutInflater inf = LayoutInflater.from(this);
        for (final Addon a : s.addons) {
            View row = inf.inflate(R.layout.item_due, addons, false);
            ((TextView) row.findViewById(R.id.du_person)).setText(a.note == null || a.note.isEmpty() ? "Amount" : a.note);
            ((TextView) row.findViewById(R.id.du_note)).setText("Paid by " + (a.paidBy == null || a.paidBy.isEmpty() ? "others" : a.paidBy)
                + " · " + Dates.shortWhen(a.ts));
            ((TextView) row.findViewById(R.id.du_amount)).setText(Privacy.money(this, a.amount));
            ((TextView) row.findViewById(R.id.du_amount)).setTextColor(getColor(R.color.text));
            TextView del = row.findViewById(R.id.du_settle);
            del.setText("Remove");
            del.setOnClickListener(v -> Ui.confirm(this, "Remove this amount?", null, "Remove", () ->
                Ui.async(this, () -> {
                    Repo.get(this).deleteAddon(a.id);
                    return true;
                }, ok -> load())));
            addons.addView(row);
        }

        list.removeAllViews();
        for (final Txn t : s.txns) {
            View row = Views.txnRow(this, list, t, d.tags);
            row.setOnLongClickListener(v -> {
                Ui.confirm(this, "Take out of " + g.name + "?", t.merchant + " · " + Privacy.money(this, t.amount)
                    + "\nThe spend itself stays in your list.", "Take out", () ->
                    Ui.async(this, () -> {
                        Repo.get(this).setMember(g.id, t.id, Models.MEMBER_OUT);
                        return true;
                    }, ok -> {
                        DataBus.post();
                        load();
                    }));
                return true;
            });
            list.addView(row);
        }
        empty.setVisibility(s.txns.isEmpty() ? View.VISIBLE : View.GONE);

        end.setVisibility(g.isOngoing() ? View.VISIBLE : View.GONE);
        end.setOnClickListener(v -> Ui.confirm(this, "End " + g.name + "?", "New spends will stop joining it by date.", "End it", () ->
            Ui.async(this, () -> {
                Repo.get(this).endGroup(g.id);
                return true;
            }, ok -> {
                DataBus.post();
                load();
            })));
    }

    /** Amount paid by someone else (group total only) or by me in cash (also a spend of mine). */
    private void addAmount() {
        if (current == null) return;
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_addon, null);
        final EditText amount = v.findViewById(R.id.da_amount);
        final EditText note = v.findViewById(R.id.da_note);
        final EditText person = v.findViewById(R.id.da_person);
        final RadioGroup who = v.findViewById(R.id.da_who);
        final TextView hint = v.findViewById(R.id.da_hint);
        final Runnable update = () -> {
            boolean me = who.getCheckedRadioButtonId() == R.id.da_me;
            person.setVisibility(me ? View.GONE : View.VISIBLE);
            hint.setText(me ? "Saved as your cash spend and added to this group."
                : "Counts in the group total only, not in your own spends.");
        };
        who.setOnCheckedChangeListener((g, checked) -> update.run());
        update.run();
        new AlertDialog.Builder(this)
            .setTitle("Add an amount to " + current.group.name)
            .setView(v)
            .setPositiveButton("Add", (d, w) -> {
                final double amt = Money.parse(amount.getText().toString());
                if (amt <= 0) {
                    Ui.toast(this, "Enter an amount");
                    return;
                }
                final String what = note.getText().toString().trim();
                final boolean me = who.getCheckedRadioButtonId() == R.id.da_me;
                final String by = person.getText().toString().trim();
                final Group g = current.group;
                Ui.async(this, () -> {
                    Repo r = Repo.get(this);
                    if (me) {
                        Txn t = new Txn();
                        t.direction = Models.OUT;
                        t.kind = Models.KIND_NORMAL;
                        t.source = Models.SRC_MANUAL;
                        t.sender = "Manual";
                        t.amount = amt;
                        t.myShare = amt;
                        t.merchant = what.isEmpty() ? "Cash" : what;
                        long now = System.currentTimeMillis();
                        t.ts = g.useDates && g.endTs != 0 && g.endTs < now ? g.endTs : now;
                        r.insertTxn(t);
                        r.setMember(g.id, t.id, Models.MEMBER_IN);
                        SpendWidget.refreshAll(this);
                    } else {
                        r.addAddon(g.id, amt, what, by.isEmpty() ? "Others" : by);
                    }
                    return true;
                }, ok -> {
                    DataBus.post();
                    load();
                });
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    /** Search all spends and tick the ones to add to this group. */
    private void pickSpends() {
        if (current == null) return;
        final Group g = current.group;
        final Set<Long> already = new HashSet<>();
        for (Txn t : current.txns) already.add(t.id);
        final Set<Long> picked = new HashSet<>();
        final List<Txn> shown = new ArrayList<>();

        View v = LayoutInflater.from(this).inflate(R.layout.dialog_pick, null);
        final EditText search = v.findViewById(R.id.dp_search);
        final ListView lv = v.findViewById(R.id.dp_list);
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(this, R.layout.item_pick, new ArrayList<String>());
        lv.setAdapter(adapter);
        lv.setOnItemClickListener((parent, view, pos, rowId) -> {
            long txnId = shown.get(pos).id;
            if (!picked.remove(txnId)) picked.add(txnId);
            lv.setItemChecked(pos, picked.contains(txnId));
        });

        final Runnable reload = () -> {
            final String q = search.getText().toString();
            Ui.async(this, () -> Repo.get(this).searchSpends(q, 200), found -> {
                shown.clear();
                adapter.clear();
                for (Txn t : found) {
                    if (already.contains(t.id)) continue;
                    shown.add(t);
                    adapter.add(Money.fmt(t.amount) + "  ·  " + t.merchant + "  ·  " + Dates.day(t.ts));
                }
                adapter.notifyDataSetChanged();
                for (int i = 0; i < shown.size(); i++) lv.setItemChecked(i, picked.contains(shown.get(i).id));
            });
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void afterTextChanged(Editable s) {
                search.removeCallbacks(reload);
                search.postDelayed(reload, 250);
            }
        });
        reload.run();

        new AlertDialog.Builder(this)
            .setTitle("Pick spends for " + g.name)
            .setView(v)
            .setPositiveButton("Add", (d, w) -> {
                if (picked.isEmpty()) return;
                final List<Long> ids = new ArrayList<>(picked);
                Ui.async(this, () -> {
                    Repo.get(this).setMembers(g.id, ids, Models.MEMBER_IN);
                    return ids.size();
                }, n -> {
                    Ui.toast(this, "Added " + n + (n == 1 ? " spend" : " spends"));
                    DataBus.post();
                    load();
                });
            })
            .setNegativeButton("Cancel", null)
            .show();
    }
}
