package com.kharcha.app.ui;

import android.app.AlertDialog;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.data.Models.Totals;
import com.kharcha.app.data.Models.Trip;
import com.kharcha.app.data.Repo;
import com.kharcha.app.sms.InboxScanner;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Trips & groups: start one now, or add a past trip with dates. */
final class TripsPage extends Page {

    private LinearLayout activeCard, list;
    private TextView activeName, activeTotal, activeSub, empty;

    TripsPage(MainActivity a) {
        super(a);
    }

    private static final class Data {
        List<Trip> trips;
        Map<Long, Totals> totals = new HashMap<>();
        Trip active;
    }

    @Override
    protected View create(LayoutInflater inf, ViewGroup parent) {
        View v = inf.inflate(R.layout.page_trips, parent, false);
        activeCard = v.findViewById(R.id.tr_active);
        activeName = v.findViewById(R.id.tr_active_name);
        activeTotal = v.findViewById(R.id.tr_active_total);
        activeSub = v.findViewById(R.id.tr_active_sub);
        list = v.findViewById(R.id.tr_list);
        empty = v.findViewById(R.id.tr_empty);
        v.findViewById(R.id.tr_start).setOnClickListener(x -> startTrip());
        v.findViewById(R.id.tr_past).setOnClickListener(x -> addPastTrip());
        return v;
    }

    private void startTrip() {
        Ui.askText(a, "Start a trip or group", "Name, e.g. Goa or Flat party", null, name ->
            Ui.async(a, () -> Repo.get(a).startTrip(name), id -> {
                Ui.toast(a, "Started " + name + ". New spends go into it until you end it.");
                refresh();
            }));
    }

    private void addPastTrip() {
        View v = LayoutInflater.from(a).inflate(R.layout.dialog_trip, null);
        final EditText name = v.findViewById(R.id.dt_name);
        final TextView start = v.findViewById(R.id.dt_start);
        final TextView end = v.findViewById(R.id.dt_end);
        final long[] range = {0, 0};
        start.setOnClickListener(x -> Ui.pickDate(a, range[0] == 0 ? System.currentTimeMillis() - 3 * Dates.DAY : range[0], ts -> {
            range[0] = Dates.dayStart(ts);
            start.setText(Dates.dayYear(ts));
        }));
        end.setOnClickListener(x -> Ui.pickDate(a, range[1] == 0 ? (range[0] == 0 ? System.currentTimeMillis() : range[0]) : range[1], ts -> {
            range[1] = Dates.dayEnd(ts);
            end.setText(Dates.dayYear(ts));
        }));

        new AlertDialog.Builder(a)
            .setTitle("Add a past trip")
            .setView(v)
            .setPositiveButton("Add trip", (d, w) -> {
                final String n = name.getText().toString().trim();
                if (n.isEmpty() || range[0] == 0 || range[1] == 0) {
                    Ui.toast(a, "Add a name and both dates");
                    return;
                }
                if (range[1] < range[0]) {
                    Ui.toast(a, "The end date is before the start date");
                    return;
                }
                final long s = range[0];
                final long e = range[1];
                Ui.toast(a, "Looking for spends…");
                Ui.async(a, () -> {
                    InboxScanner.scan(a, s, e);
                    long id = Repo.get(a).addTrip(n, s, e);
                    return Repo.get(a).tripTotals(id);
                }, t -> {
                    Ui.toast(a, n + " added · " + t.spendCount + " spends · " + Money.fmt(t.mySpend));
                    refresh();
                });
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    @Override
    void refresh() {
        if (!isReady()) return;
        Ui.async(a, () -> {
            Repo r = Repo.get(a);
            Data d = new Data();
            d.trips = r.trips();
            for (Trip t : d.trips) d.totals.put(t.id, r.tripTotals(t.id));
            d.active = r.activeTrip();
            return d;
        }, this::bind);
    }

    private void bind(Data d) {
        if (d.active != null) {
            final Trip t = d.active;
            Totals tot = d.totals.get(t.id);
            activeCard.setVisibility(View.VISIBLE);
            activeName.setText(t.name);
            activeTotal.setText(Money.fmt(tot == null ? 0 : tot.mySpend));
            activeSub.setText(Dates.range(t.startTs, 0) + "  ·  " + (tot == null ? 0 : tot.spendCount) + " spends");
            activeCard.findViewById(R.id.tr_open).setOnClickListener(x -> TripDetailActivity.open(a, t.id));
            activeCard.findViewById(R.id.tr_end).setOnClickListener(x ->
                Ui.confirm(a, "End " + t.name + "?", "New spends will stop going into this trip.", "End trip", () ->
                    Ui.async(a, () -> {
                        Repo.get(a).endTrip(t.id);
                        return true;
                    }, ok -> refresh())));
        } else {
            activeCard.setVisibility(View.GONE);
        }

        list.removeAllViews();
        LayoutInflater inf = LayoutInflater.from(a);
        for (final Trip t : d.trips) {
            Totals tot = d.totals.get(t.id);
            View row = inf.inflate(R.layout.item_trip, list, false);
            ((TextView) row.findViewById(R.id.tp_name)).setText((t.isActive() ? "● " : "") + t.name);
            ((TextView) row.findViewById(R.id.tp_total)).setText(Money.fmt(tot == null ? 0 : tot.mySpend));
            int days = Dates.daysBetween(t.startTs, t.endTs);
            ((TextView) row.findViewById(R.id.tp_sub)).setText(Dates.range(t.startTs, t.endTs) + "  ·  "
                + days + (days == 1 ? " day" : " days") + "  ·  " + (tot == null ? 0 : tot.spendCount) + " spends");
            row.setOnClickListener(x -> TripDetailActivity.open(a, t.id));
            list.addView(row);
        }
        empty.setVisibility(d.trips.isEmpty() ? View.VISIBLE : View.GONE);
    }
}
