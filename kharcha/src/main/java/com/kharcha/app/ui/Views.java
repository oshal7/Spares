package com.kharcha.app.ui;

import android.app.Activity;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.data.Models;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Models.TagStat;
import com.kharcha.app.data.Models.Trip;
import com.kharcha.app.data.Models.Txn;

import java.util.List;
import java.util.Map;

/** Builds the rows and chips used across screens. */
final class Views {

    private Views() {}

    static View txnRow(final Activity a, ViewGroup parent, final Txn t, Map<Long, Tag> tags, Map<Long, Trip> trips, boolean showTrip) {
        View row = LayoutInflater.from(a).inflate(R.layout.item_txn, parent, false);
        TextView emoji = row.findViewById(R.id.tx_emoji);
        TextView title = row.findViewById(R.id.tx_title);
        TextView sub = row.findViewById(R.id.tx_sub);
        TextView amount = row.findViewById(R.id.tx_amount);
        TextView extra = row.findViewById(R.id.tx_extra);

        title.setText(t.merchant == null || t.merchant.isEmpty() ? "Unknown" : t.merchant);
        StringBuilder s = new StringBuilder();
        int color = a.getColor(R.color.text);
        String extraText = null;

        if (t.direction == Models.IN) {
            emoji.setText("↓");
            emoji.setTextColor(a.getColor(R.color.accent));
            s.append(t.kind == Models.KIND_NORMAL ? "Money in" : "Not income");
            amount.setText("+" + Money.fmt(t.amount));
            color = t.kind == Models.KIND_NORMAL ? a.getColor(R.color.accent) : a.getColor(R.color.text3);
        } else {
            Tag tag = tags.get(t.tagId);
            if (t.kind == Models.KIND_LENT) {
                emoji.setText("🤝");
                s.append("Lent");
                if (t.person != null && !t.person.isEmpty()) s.append(" to ").append(t.person);
                amount.setText(Money.fmt(t.amount));
                color = a.getColor(R.color.text3);
                extraText = "not your spend";
            } else if (t.kind == Models.KIND_EXCLUDED) {
                emoji.setText("↷");
                s.append("Not a spend");
                amount.setText(Money.fmt(t.amount));
                color = a.getColor(R.color.text3);
                extraText = "not counted";
            } else {
                if (tag != null) {
                    emoji.setText(tag.emoji == null || tag.emoji.isEmpty() ? tag.name.substring(0, 1) : tag.emoji);
                    s.append(tag.name);
                } else {
                    emoji.setText("?");
                    emoji.setTextColor(a.getColor(R.color.warn));
                    s.append("Untagged");
                }
                amount.setText(Money.fmt(t.myShare));
                if (t.isSplit()) extraText = "your share of " + Money.fmt(t.amount);
            }
            if (showTrip && t.tripId > 0) {
                Trip trip = trips.get(t.tripId);
                if (trip != null) s.append(" · ").append(trip.name);
            }
        }
        s.append(" · ").append(Dates.shortWhen(t.ts));
        sub.setText(s.toString());
        amount.setTextColor(color);
        if (extraText != null) {
            extra.setText(extraText);
            extra.setVisibility(View.VISIBLE);
        }

        row.setOnClickListener(v -> EditTxnActivity.open(a, t.id));
        if (t.direction == Models.OUT) {
            row.setOnLongClickListener(v -> {
                a.startActivity(QuickTagActivity.intent(a, t.id, false));
                return true;
            });
        }
        return row;
    }

    static TextView chip(Context c, String text, boolean selected) {
        TextView v = new TextView(c);
        v.setText(text);
        v.setTextSize(14);
        v.setBackgroundResource(R.drawable.chip_bg);
        v.setTextColor(c.getColorStateList(R.color.chip_text));
        int h = Ui.dp(c, 14);
        int vp = Ui.dp(c, 9);
        v.setPadding(h, vp, h, vp);
        v.setSelected(selected);
        return v;
    }

    /** Horizontal bars showing where the money went, biggest first. */
    static void bars(Activity a, LinearLayout box, List<TagStat> stats, Map<Long, Tag> tags, int max) {
        box.removeAllViews();
        if (stats.isEmpty()) {
            TextView none = new TextView(a);
            none.setText("Nothing spent yet.");
            none.setTextColor(a.getColor(R.color.text3));
            none.setTextSize(14);
            box.addView(none);
            return;
        }
        double top = Math.max(0.01, stats.get(0).sum);
        LayoutInflater inf = LayoutInflater.from(a);
        int shown = Math.min(max, stats.size());
        for (int i = 0; i < shown; i++) {
            TagStat st = stats.get(i);
            View row = inf.inflate(R.layout.item_bar, box, false);
            Tag tag = tags.get(st.tagId);
            String name = tag != null ? tag.label() : "❓ Untagged";
            ((TextView) row.findViewById(R.id.br_name)).setText(name + "  ·  " + st.count);
            ((TextView) row.findViewById(R.id.br_amount)).setText(Money.fmt(st.sum));
            float f = (float) Math.max(0.02, Math.min(1.0, st.sum / top));
            setWeight(row.findViewById(R.id.br_fill), f);
            setWeight(row.findViewById(R.id.br_rest), 1f - f);
            box.addView(row);
        }
        if (stats.size() > shown) {
            double rest = 0;
            for (int i = shown; i < stats.size(); i++) rest += stats.get(i).sum;
            TextView more = new TextView(a);
            more.setText("+ " + (stats.size() - shown) + " more tags · " + Money.fmt(rest));
            more.setTextColor(a.getColor(R.color.text3));
            more.setTextSize(13);
            box.addView(more);
        }
    }

    private static void setWeight(View v, float weight) {
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
        lp.weight = weight;
        v.setLayoutParams(lp);
    }

    static TextView emptyLine(Context c, String text) {
        TextView v = new TextView(c);
        v.setText(text);
        v.setTextColor(c.getColor(R.color.text3));
        v.setTextSize(13);
        v.setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 8));
        return v;
    }
}
