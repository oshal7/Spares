package com.kharcha.app.ui;

import android.app.AlertDialog;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.data.Models;
import com.kharcha.app.data.Models.Due;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Models.Totals;
import com.kharcha.app.data.Models.Trip;
import com.kharcha.app.data.Models.Txn;
import com.kharcha.app.data.Repo;

import java.util.List;
import java.util.Map;

/** Section 2: money in vs out, splits, lending, who owes whom. */
final class FlowPage extends Page {

    private TextView month, in, out, net, mine, others, lent, excl, owed, iowe, incomeEmpty;
    private LinearLayout dues, income;

    FlowPage(MainActivity a) {
        super(a);
    }

    private static final class Data {
        Totals totals;
        double[] dueTotals;
        List<Due> dues;
        List<Txn> incomes;
        Map<Long, Tag> tags;
        Map<Long, Trip> trips;
    }

    @Override
    protected View create(LayoutInflater inf, ViewGroup parent) {
        View v = inf.inflate(R.layout.page_flow, parent, false);
        month = v.findViewById(R.id.fl_month);
        in = v.findViewById(R.id.fl_in);
        out = v.findViewById(R.id.fl_out);
        net = v.findViewById(R.id.fl_net);
        mine = v.findViewById(R.id.fl_mine);
        others = v.findViewById(R.id.fl_others);
        lent = v.findViewById(R.id.fl_lent);
        excl = v.findViewById(R.id.fl_excl);
        owed = v.findViewById(R.id.fl_owed);
        iowe = v.findViewById(R.id.fl_iowe);
        dues = v.findViewById(R.id.fl_dues);
        income = v.findViewById(R.id.fl_income);
        incomeEmpty = v.findViewById(R.id.fl_income_empty);
        v.findViewById(R.id.fl_prev).setOnClickListener(x -> a.shiftMonth(-1));
        v.findViewById(R.id.fl_next).setOnClickListener(x -> a.shiftMonth(1));
        v.findViewById(R.id.fl_add_due).setOnClickListener(x -> addDue());
        v.findViewById(R.id.fl_add_income).setOnClickListener(x -> EditTxnActivity.openNew(a, Models.IN));
        return v;
    }

    @Override
    void refresh() {
        if (!isReady()) return;
        final long from = a.monthStart;
        final long to = Dates.addMonths(from, 1);
        month.setText(Dates.monthLabel(from));
        Ui.async(a, () -> {
            Repo r = Repo.get(a);
            Data d = new Data();
            d.totals = r.totals(from, to);
            d.dueTotals = r.dueTotals();
            d.dues = r.openDues();
            d.incomes = r.incomes(from, to);
            d.tags = r.tagMap();
            d.trips = r.tripMap();
            return d;
        }, this::bind);
    }

    private void bind(Data d) {
        Totals t = d.totals;
        in.setText(Money.fmt(t.moneyIn));
        out.setText(Money.fmt(t.moneyOut));
        double diff = t.moneyIn - t.moneyOut;
        String netText = diff >= 0
            ? "You kept " + Money.fmt(diff) + " more than went out"
            : Money.fmt(-diff) + " more went out than came in";
        if (t.excludedIn > 0.005) netText += "\n" + Money.fmt(t.excludedIn) + " received but not counted as income";
        net.setText(netText);
        mine.setText(Money.fmt(t.mySpend));
        others.setText(Money.fmt(t.paidForOthers));
        lent.setText(Money.fmt(t.lent));
        excl.setText(Money.fmt(t.excludedOut));
        owed.setText(Money.fmt(d.dueTotals[0]));
        iowe.setText(Money.fmt(d.dueTotals[1]));

        dues.removeAllViews();
        if (d.dues.isEmpty()) {
            dues.addView(Views.emptyLine(a, "Nobody owes anybody. Splits and money you lend show up here."));
        }
        LayoutInflater inf = LayoutInflater.from(a);
        for (final Due due : d.dues) {
            View row = inf.inflate(R.layout.item_due, dues, false);
            boolean theyOwe = due.direction == Models.THEY_OWE;
            ((TextView) row.findViewById(R.id.du_person)).setText(due.person);
            String note = due.note != null && !due.note.isEmpty() ? due.note
                : (theyOwe ? "owes you" : "you owe") + " · " + Dates.shortWhen(due.createdTs);
            ((TextView) row.findViewById(R.id.du_note)).setText(note);
            TextView amt = row.findViewById(R.id.du_amount);
            amt.setText(Money.fmt(due.amount));
            amt.setTextColor(a.getColor(theyOwe ? R.color.accent : R.color.warn));
            row.findViewById(R.id.du_settle).setOnClickListener(x ->
                Ui.confirm(a, "Mark as settled?", due.person + (theyOwe ? " paid you back " : ", you paid back ")
                    + Money.fmt(due.amount) + ".", "Settled", () ->
                    Ui.async(a, () -> {
                        Repo.get(a).settleDue(due.id);
                        return true;
                    }, ok -> refresh())));
            row.setOnLongClickListener(x -> {
                Ui.confirm(a, "Delete this entry?", "It won't change any spends.", "Delete", () ->
                    Ui.async(a, () -> {
                        Repo.get(a).deleteDue(due.id);
                        return true;
                    }, ok -> refresh()));
                return true;
            });
            dues.addView(row);
        }

        income.removeAllViews();
        for (Txn x : d.incomes) income.addView(Views.txnRow(a, income, x, d.tags, d.trips, false));
        incomeEmpty.setVisibility(d.incomes.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void addDue() {
        View v = LayoutInflater.from(a).inflate(R.layout.dialog_due, null);
        final RadioGroup dir = v.findViewById(R.id.dd_dir);
        final EditText person = v.findViewById(R.id.dd_person);
        final EditText amount = v.findViewById(R.id.dd_amount);
        final EditText note = v.findViewById(R.id.dd_note);
        new AlertDialog.Builder(a)
            .setTitle("Who owes whom")
            .setView(v)
            .setPositiveButton("Save", (d, w) -> {
                final String p = person.getText().toString().trim();
                final double amt = Money.parse(amount.getText().toString());
                if (p.isEmpty() || amt <= 0) {
                    Ui.toast(a, "Add a name and an amount");
                    return;
                }
                final int direction = dir.getCheckedRadioButtonId() == R.id.dd_me ? Models.I_OWE : Models.THEY_OWE;
                final String n = note.getText().toString().trim();
                Ui.async(a, () -> Repo.get(a).addDue(p, amt, direction, n, 0), id -> refresh());
            })
            .setNegativeButton("Cancel", null)
            .show();
    }
}
