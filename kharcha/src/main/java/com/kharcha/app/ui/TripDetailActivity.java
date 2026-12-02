package com.kharcha.app.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Models.TagStat;
import com.kharcha.app.data.Models.Totals;
import com.kharcha.app.data.Models.Trip;
import com.kharcha.app.data.Models.Txn;
import com.kharcha.app.data.Repo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Everything one trip cost: total, per day, by tag, every spend. */
public class TripDetailActivity extends Activity {

    private static final String EXTRA_ID = "trip_id";

    public static void open(Context c, long id) {
        Intent i = new Intent(c, TripDetailActivity.class);
        i.putExtra(EXTRA_ID, id);
        c.startActivity(i);
    }

    private static final class Data {
        Trip trip;
        Totals totals;
        List<TagStat> stats;
        List<Txn> list;
        Map<Long, Tag> tags;
        Map<Long, Trip> trips;
    }

    private long id;
    private TextView name, dates, total, sub, sub2, empty, end;
    private LinearLayout bars, list;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_trip_detail);
        id = getIntent().getLongExtra(EXTRA_ID, 0);
        name = findViewById(R.id.td_name);
        dates = findViewById(R.id.td_dates);
        total = findViewById(R.id.td_total);
        sub = findViewById(R.id.td_sub);
        sub2 = findViewById(R.id.td_sub2);
        empty = findViewById(R.id.td_empty);
        end = findViewById(R.id.td_end);
        bars = findViewById(R.id.td_bars);
        list = findViewById(R.id.td_list);
        findViewById(R.id.td_back).setOnClickListener(v -> finish());
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        Ui.async(this, () -> {
            Repo r = Repo.get(this);
            Data d = new Data();
            d.trip = r.trip(id);
            if (d.trip == null) return d;
            d.totals = r.tripTotals(id);
            d.stats = r.tripTagBreakdown(id);
            d.list = r.tripTxns(id);
            d.tags = r.tagMap();
            d.trips = r.tripMap();
            return d;
        }, this::show);
    }

    private void show(final Data d) {
        if (d.trip == null) {
            finish();
            return;
        }
        final Trip trip = d.trip;
        Totals t = d.totals;
        int days = Dates.daysBetween(trip.startTs, trip.endTs);
        name.setText(trip.name);
        dates.setText(Dates.range(trip.startTs, trip.endTs) + "  ·  " + days + (days == 1 ? " day" : " days")
            + (trip.isActive() ? "  ·  on now" : ""));
        total.setText(Money.fmt(t.mySpend));
        sub.setText(t.spendCount + (t.spendCount == 1 ? " spend" : " spends") + "  ·  " + Money.fmt(t.mySpend / days) + " a day");

        List<String> parts = new ArrayList<>();
        if (t.paidForOthers > 0.005) parts.add(Money.fmt(t.paidForOthers) + " paid for others");
        if (t.lent > 0.005) parts.add(Money.fmt(t.lent) + " lent");
        if (t.excludedOut > 0.005) parts.add(Money.fmt(t.excludedOut) + " not counted");
        if (parts.isEmpty()) {
            sub2.setVisibility(View.GONE);
        } else {
            sub2.setVisibility(View.VISIBLE);
            sub2.setText("Total out of pocket " + Money.fmt(t.moneyOut) + "\n" + SpendsPage.join(parts));
        }

        Views.bars(this, bars, d.stats, d.tags, 20);
        list.removeAllViews();
        for (Txn x : d.list) list.addView(Views.txnRow(this, list, x, d.tags, d.trips, false));
        empty.setVisibility(d.list.isEmpty() ? View.VISIBLE : View.GONE);

        end.setVisibility(trip.isActive() ? View.VISIBLE : View.GONE);
        end.setOnClickListener(v -> Ui.confirm(this, "End " + trip.name + "?", "New spends will stop going into this trip.", "End trip", () ->
            Ui.async(this, () -> {
                Repo.get(this).endTrip(trip.id);
                return true;
            }, ok -> {
                DataBus.post();
                load();
            })));
        findViewById(R.id.td_rename).setOnClickListener(v -> Ui.askText(this, "Rename trip", "Name", trip.name, n ->
            Ui.async(this, () -> {
                Repo.get(this).renameTrip(trip.id, n);
                return true;
            }, ok -> load())));
        findViewById(R.id.td_delete).setOnClickListener(v -> Ui.confirm(this, "Delete " + trip.name + "?",
            "The trip is removed. Its spends stay, just without the trip.", "Delete", () ->
                Ui.async(this, () -> {
                    Repo.get(this).deleteTrip(trip.id);
                    return true;
                }, ok -> {
                    DataBus.post();
                    finish();
                })));
    }
}
