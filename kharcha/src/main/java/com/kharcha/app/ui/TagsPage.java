package com.kharcha.app.ui;

import android.app.AlertDialog;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Models.TagStat;
import com.kharcha.app.data.Models.Txn;
import com.kharcha.app.data.Repo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** All tags with this month's spend; add, rename, delete. */
final class TagsPage extends Page {

    private TextView monthLabel;
    private LinearLayout list;

    TagsPage(MainActivity a) {
        super(a);
    }

    private static final class Data {
        List<Tag> tags;
        Map<Long, TagStat> stats = new HashMap<>();
    }

    @Override
    protected View create(LayoutInflater inf, ViewGroup parent) {
        View v = inf.inflate(R.layout.page_tags, parent, false);
        monthLabel = v.findViewById(R.id.tg_month);
        list = v.findViewById(R.id.tg_list);
        v.findViewById(R.id.tg_add).setOnClickListener(x -> editTag(null));
        return v;
    }

    @Override
    void refresh() {
        if (!isReady()) return;
        final long from = a.monthStart;
        final long to = Dates.addMonths(from, 1);
        monthLabel.setText(Dates.monthLabel(from));
        Ui.async(a, () -> {
            Repo r = Repo.get(a);
            Data d = new Data();
            d.tags = r.tags();
            for (TagStat s : r.tagBreakdown(from, to)) d.stats.put(s.tagId, s);
            return d;
        }, this::bind);
    }

    private void bind(final Data d) {
        list.removeAllViews();
        List<Tag> sorted = new ArrayList<>(d.tags);
        Collections.sort(sorted, (x, y) -> Double.compare(sum(d, y.id), sum(d, x.id)));
        LayoutInflater inf = LayoutInflater.from(a);

        TagStat untagged = d.stats.get(0L);
        if (untagged != null && untagged.count > 0) {
            View row = inf.inflate(R.layout.item_tag, list, false);
            ((TextView) row.findViewById(R.id.it_emoji)).setText("?");
            ((TextView) row.findViewById(R.id.it_name)).setText("Untagged");
            ((TextView) row.findViewById(R.id.it_meta)).setText(untagged.count + " spends · tap to tag them");
            ((TextView) row.findViewById(R.id.it_amount)).setText(Privacy.money(a, untagged.sum));
            row.setOnClickListener(x -> a.startActivity(QuickTagActivity.intent(a, 0, true)));
            list.addView(row);
        }

        for (final Tag tag : sorted) {
            View row = inf.inflate(R.layout.item_tag, list, false);
            TagStat s = d.stats.get(tag.id);
            ((TextView) row.findViewById(R.id.it_emoji)).setText(tag.emoji == null || tag.emoji.isEmpty() ? "#" : tag.emoji);
            ((TextView) row.findViewById(R.id.it_name)).setText(tag.name);
            ((TextView) row.findViewById(R.id.it_meta)).setText(s == null ? "No spends this month"
                : s.count + (s.count == 1 ? " spend" : " spends"));
            TextView amt = row.findViewById(R.id.it_amount);
            amt.setText(s == null ? "" : Privacy.money(a, s.sum));
            row.setOnClickListener(x -> showTagSpends(tag));
            row.setOnLongClickListener(x -> {
                editTag(tag);
                return true;
            });
            list.addView(row);
        }

        TextView about = Views.emptyLine(a, "Kharcha " + Ui.version(a) + "  \u00b7  data stays on this phone");
        about.setPadding(0, Ui.dp(a, 24), 0, 0);
        about.setGravity(android.view.Gravity.CENTER);
        list.addView(about, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private static double sum(Data d, long id) {
        TagStat s = d.stats.get(id);
        return s == null ? 0 : s.sum;
    }

    private void showTagSpends(final Tag tag) {
        final long from = a.monthStart;
        final long to = Dates.addMonths(from, 1);
        Ui.async(a, () -> Repo.get(a).tagTxns(tag.id, from, to), txns -> {
            if (txns.isEmpty()) {
                Ui.toast(a, "No " + tag.name + " spends in " + Dates.monthLabel(from));
                return;
            }
            final List<Txn> items = txns;
            String[] lines = new String[items.size()];
            for (int i = 0; i < items.size(); i++) {
                Txn t = items.get(i);
                lines[i] = Privacy.money(a, t.myShare) + "  ·  " + t.merchant + "  ·  " + Dates.shortWhen(t.ts);
            }
            new AlertDialog.Builder(a)
                .setTitle(tag.label() + " · " + Dates.monthLabel(from))
                .setItems(lines, (dlg, which) -> EditTxnActivity.open(a, items.get(which).id))
                .setPositiveButton("Close", null)
                .show();
        });
    }

    /** tag == null adds a new one. */
    private void editTag(final Tag tag) {
        View v = LayoutInflater.from(a).inflate(R.layout.dialog_tag, null);
        final EditText emoji = v.findViewById(R.id.dg_emoji);
        final EditText name = v.findViewById(R.id.dg_name);
        if (tag != null) {
            emoji.setText(tag.emoji);
            name.setText(tag.name);
        }
        AlertDialog.Builder b = new AlertDialog.Builder(a)
            .setTitle(tag == null ? "New tag" : "Edit tag")
            .setView(v)
            .setPositiveButton("Save", (d, w) -> {
                final String n = name.getText().toString().trim();
                final String e = emoji.getText().toString().trim();
                if (n.isEmpty()) {
                    Ui.toast(a, "Give the tag a name");
                    return;
                }
                Ui.async(a, () -> {
                    if (tag == null) Repo.get(a).addTag(n, e);
                    else Repo.get(a).updateTag(tag.id, n, e);
                    return true;
                }, ok -> refresh());
            })
            .setNegativeButton("Cancel", null);
        if (tag != null) {
            b.setNeutralButton("Delete", (d, w) ->
                Ui.confirm(a, "Delete " + tag.name + "?", "Its spends become untagged.", "Delete", () ->
                    Ui.async(a, () -> {
                        Repo.get(a).deleteTag(tag.id);
                        return true;
                    }, ok -> refresh())));
        }
        b.show();
    }
}
