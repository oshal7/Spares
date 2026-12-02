package com.kharcha.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.data.Models;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Models.Trip;
import com.kharcha.app.data.Models.Txn;
import com.kharcha.app.data.Repo;
import com.kharcha.app.notify.Notifier;
import com.kharcha.app.widget.SpendWidget;

import java.util.Calendar;
import java.util.List;

/** Edit one spend or one money-in: tag, split with a group, lent, not a spend, trip, note. */
public class EditTxnActivity extends Activity {

    private static final String EXTRA_ID = "id";
    private static final String EXTRA_NEW_DIR = "new_dir";

    public static void open(Context c, long id) {
        Intent i = new Intent(c, EditTxnActivity.class);
        i.putExtra(EXTRA_ID, id);
        if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    public static void openNew(Context c, int direction) {
        Intent i = new Intent(c, EditTxnActivity.class);
        i.putExtra(EXTRA_NEW_DIR, direction);
        c.startActivity(i);
    }

    private static final class Loaded {
        Txn txn;
        List<Tag> tags;
        List<Trip> trips;
        Trip active;
    }

    private Txn t;
    private boolean isNew;
    private long originalTag;
    private List<Tag> tags;
    private List<Trip> trips;
    private long selTag;
    private long selTrip;
    private int selKind;
    private int selInKind;
    private long when;

    private EditText amount, merchant, note, share, splitPerson, lentPerson;
    private TextView title, whenView, merchantLabel, kindHint, others, tripView, sms;
    private TextView kSpend, kLent, kExcl, iIncome, iExcl;
    private View outBox, inBox, tagBox, splitBox, splitInner, lentBox, delete;
    private FlowLayout tagFlow;
    private Switch split;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_edit_txn);

        title = findViewById(R.id.et_title);
        amount = findViewById(R.id.et_amount);
        whenView = findViewById(R.id.et_when);
        merchantLabel = findViewById(R.id.et_merchant_label);
        merchant = findViewById(R.id.et_merchant);
        outBox = findViewById(R.id.et_out_box);
        inBox = findViewById(R.id.et_in_box);
        kSpend = findViewById(R.id.et_k_spend);
        kLent = findViewById(R.id.et_k_lent);
        kExcl = findViewById(R.id.et_k_excl);
        kindHint = findViewById(R.id.et_kind_hint);
        tagBox = findViewById(R.id.et_tag_box);
        tagFlow = findViewById(R.id.et_tags);
        splitBox = findViewById(R.id.et_split_box);
        split = findViewById(R.id.et_split);
        splitInner = findViewById(R.id.et_split_inner);
        share = findViewById(R.id.et_share);
        others = findViewById(R.id.et_others);
        splitPerson = findViewById(R.id.et_split_person);
        lentBox = findViewById(R.id.et_lent_box);
        lentPerson = findViewById(R.id.et_lent_person);
        tripView = findViewById(R.id.et_trip);
        iIncome = findViewById(R.id.et_i_income);
        iExcl = findViewById(R.id.et_i_excl);
        note = findViewById(R.id.et_note);
        sms = findViewById(R.id.et_sms);
        delete = findViewById(R.id.et_delete);

        findViewById(R.id.et_back).setOnClickListener(v -> finish());
        findViewById(R.id.et_save).setOnClickListener(v -> save());
        delete.setOnClickListener(v -> confirmDelete());
        kSpend.setOnClickListener(v -> setKind(Models.KIND_NORMAL));
        kLent.setOnClickListener(v -> setKind(Models.KIND_LENT));
        kExcl.setOnClickListener(v -> setKind(Models.KIND_EXCLUDED));
        iIncome.setOnClickListener(v -> setInKind(Models.KIND_NORMAL));
        iExcl.setOnClickListener(v -> setInKind(Models.KIND_EXCLUDED));
        tripView.setOnClickListener(v -> pickTrip());
        split.setOnCheckedChangeListener((b, checked) -> {
            splitInner.setVisibility(checked ? View.VISIBLE : View.GONE);
            if (checked && share.getText().toString().trim().isEmpty()) divide(2);
            updateOthers();
        });
        findViewById(R.id.et_div2).setOnClickListener(v -> divide(2));
        findViewById(R.id.et_div3).setOnClickListener(v -> divide(3));
        findViewById(R.id.et_div4).setOnClickListener(v -> divide(4));
        findViewById(R.id.et_div5).setOnClickListener(v -> divide(5));
        TextWatcher watcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                updateOthers();
            }
        };
        share.addTextChangedListener(watcher);
        amount.addTextChangedListener(watcher);

        final long id = getIntent().getLongExtra(EXTRA_ID, 0);
        Ui.async(this, () -> {
            Repo r = Repo.get(this);
            Loaded l = new Loaded();
            l.txn = id > 0 ? r.txn(id) : null;
            l.tags = r.tags();
            l.trips = r.trips();
            l.active = r.activeTrip();
            return l;
        }, this::fill);
    }

    private void fill(Loaded l) {
        long id = getIntent().getLongExtra(EXTRA_ID, 0);
        int newDir = getIntent().getIntExtra(EXTRA_NEW_DIR, Models.OUT);
        tags = l.tags;
        trips = l.trips;
        if (id > 0) {
            if (l.txn == null) {
                Ui.toast(this, "This entry was deleted");
                finish();
                return;
            }
            t = l.txn;
            isNew = false;
        } else {
            t = new Txn();
            t.direction = newDir;
            t.kind = Models.KIND_NORMAL;
            t.source = Models.SRC_MANUAL;
            t.sender = "Manual";
            t.ts = System.currentTimeMillis();
            t.tripId = newDir == Models.OUT && l.active != null ? l.active.id : 0;
            isNew = true;
        }
        originalTag = t.tagId;
        selTag = t.tagId;
        selTrip = t.tripId;
        selKind = t.kind;
        selInKind = t.kind;
        when = t.ts;

        boolean out = t.direction == Models.OUT;
        boolean manual = t.source == Models.SRC_MANUAL;
        title.setText(out ? (isNew ? "Add a cash spend" : "Spend") : (isNew ? "Add money in" : "Money in"));
        delete.setVisibility(isNew ? View.GONE : View.VISIBLE);
        amount.setText(isNew ? "" : Money.plain(t.amount));
        amount.setEnabled(manual);
        if (!manual) amount.setTextColor(getColor(R.color.text));
        showWhen(manual);
        merchantLabel.setText(out ? "Paid to" : "Received from");
        merchant.setText(t.merchant == null ? "" : t.merchant);
        merchant.setHint(out ? "e.g. Tea stall" : "e.g. Salary, Rahul");
        note.setText(t.note == null ? "" : t.note);

        outBox.setVisibility(out ? View.VISIBLE : View.GONE);
        inBox.setVisibility(out ? View.GONE : View.VISIBLE);
        if (out) {
            boolean isSplit = t.isSplit();
            split.setChecked(isSplit);
            splitInner.setVisibility(isSplit ? View.VISIBLE : View.GONE);
            if (isSplit) share.setText(Money.plain(t.myShare));
            if (t.kind == Models.KIND_NORMAL && t.person != null) splitPerson.setText(t.person);
            if (t.kind == Models.KIND_LENT && t.person != null) lentPerson.setText(t.person);
            setKind(t.kind);
            buildTags();
            showTrip();
        } else {
            setInKind(t.kind);
        }

        if (t.body != null && !t.body.isEmpty()) {
            sms.setVisibility(View.VISIBLE);
            sms.setText("From " + (t.sender == null ? "SMS" : t.sender) + "\n\n" + t.body);
        }
        updateOthers();
    }

    private void showWhen(boolean editable) {
        whenView.setText(Dates.full(when) + (editable ? "   ✎ change" : ""));
        if (editable) {
            whenView.setOnClickListener(v -> Ui.pickDate(this, when, picked -> {
                Calendar keep = Calendar.getInstance();
                keep.setTimeInMillis(when);
                Calendar c = Calendar.getInstance();
                c.setTimeInMillis(picked);
                c.set(Calendar.HOUR_OF_DAY, keep.get(Calendar.HOUR_OF_DAY));
                c.set(Calendar.MINUTE, keep.get(Calendar.MINUTE));
                when = c.getTimeInMillis();
                showWhen(true);
            }));
        }
    }

    private void setKind(int kind) {
        selKind = kind;
        kSpend.setSelected(kind == Models.KIND_NORMAL);
        kLent.setSelected(kind == Models.KIND_LENT);
        kExcl.setSelected(kind == Models.KIND_EXCLUDED);
        tagBox.setVisibility(kind == Models.KIND_NORMAL ? View.VISIBLE : View.GONE);
        splitBox.setVisibility(kind == Models.KIND_NORMAL ? View.VISIBLE : View.GONE);
        lentBox.setVisibility(kind == Models.KIND_LENT ? View.VISIBLE : View.GONE);
        if (kind == Models.KIND_NORMAL) {
            kindHint.setText("Counts in your spends.");
        } else if (kind == Models.KIND_LENT) {
            kindHint.setText("You'll get it back. Not your spend; shows under Owed to you in Money flow.");
        } else {
            kindHint.setText("Not counted as a spend. Use for money sent to family, your own accounts or card bill payments.");
        }
    }

    private void setInKind(int kind) {
        selInKind = kind;
        iIncome.setSelected(kind == Models.KIND_NORMAL);
        iExcl.setSelected(kind != Models.KIND_NORMAL);
    }

    private void buildTags() {
        tagFlow.removeAllViews();
        for (final Tag tag : tags) {
            TextView c = Views.chip(this, tag.label(), tag.id == selTag);
            c.setOnClickListener(v -> {
                selTag = selTag == tag.id ? 0 : tag.id;
                buildTags();
            });
            tagFlow.addView(c);
        }
        TextView add = Views.chip(this, "+ New tag", false);
        add.setOnClickListener(v -> Ui.askText(this, "New tag", "e.g. Petrol, Chai, Gym", null, name ->
            Ui.async(this, () -> {
                Repo r = Repo.get(this);
                long id = r.addTag(name, "");
                tags = r.tags();
                return id;
            }, id -> {
                selTag = id;
                buildTags();
            })));
        tagFlow.addView(add);
    }

    private void showTrip() {
        String name = "None";
        for (Trip trip : trips) if (trip.id == selTrip) name = trip.name;
        tripView.setText(name + "   ▾");
    }

    private void pickTrip() {
        final String[] names = new String[trips.size() + 1];
        names[0] = "None";
        for (int i = 0; i < trips.size(); i++) {
            Trip trip = trips.get(i);
            names[i + 1] = trip.name + (trip.isActive() ? "  (on now)" : "  · " + Dates.range(trip.startTs, trip.endTs));
        }
        new AlertDialog.Builder(this)
            .setTitle("Trip / group")
            .setItems(names, (d, which) -> {
                selTrip = which == 0 ? 0 : trips.get(which - 1).id;
                showTrip();
            })
            .show();
    }

    private double currentAmount() {
        if (t == null) return 0;
        if (t.source == Models.SRC_MANUAL) return Math.max(0, Money.parse(amount.getText().toString()));
        return t.amount;
    }

    private void divide(int n) {
        double total = currentAmount();
        if (total <= 0) return;
        double each = Math.round(total / n * 100) / 100.0;
        share.setText(Money.plain(each));
        share.setSelection(share.getText().length());
    }

    private void updateOthers() {
        if (t == null) return;
        double total = currentAmount();
        double mine = Money.parse(share.getText().toString());
        if (!split.isChecked() || mine < 0) {
            others.setText("");
            return;
        }
        double rest = Math.max(0, total - mine);
        others.setText("Others' share: " + Money.fmt(rest) + "  ·  counted as paid for others, not your spend");
    }

    private void save() {
        if (t == null) return;
        double amt = currentAmount();
        if (amt <= 0) {
            Ui.toast(this, "Enter an amount");
            return;
        }
        t.amount = amt;
        String m = merchant.getText().toString().trim();
        t.merchant = m.isEmpty() ? (t.direction == Models.OUT ? "Cash" : "Unknown") : m;
        String n = note.getText().toString().trim();
        t.note = n.isEmpty() ? null : n;
        t.ts = when;

        String duePerson = null;
        double dueAmount = 0;
        if (t.direction == Models.OUT) {
            t.kind = selKind;
            t.tripId = selTrip;
            if (selKind == Models.KIND_NORMAL) {
                t.tagId = selTag;
                if (split.isChecked()) {
                    double mine = Money.parse(share.getText().toString());
                    if (mine < 0) {
                        Ui.toast(this, "Enter your share");
                        return;
                    }
                    t.myShare = Math.min(mine, amt);
                    String p = splitPerson.getText().toString().trim();
                    t.person = p.isEmpty() ? null : p;
                    duePerson = t.person;
                    dueAmount = amt - t.myShare;
                } else {
                    t.myShare = amt;
                    t.person = null;
                }
            } else if (selKind == Models.KIND_LENT) {
                String p = lentPerson.getText().toString().trim();
                if (p.isEmpty()) {
                    Ui.toast(this, "Who did you lend it to?");
                    return;
                }
                t.myShare = 0;
                t.person = p;
                duePerson = p;
                dueAmount = amt;
            } else {
                t.myShare = 0;
                t.person = null;
            }
        } else {
            t.kind = selInKind;
            t.myShare = amt;
            t.tagId = 0;
            t.tripId = 0;
        }

        final String fPerson = duePerson;
        final double fDue = dueAmount;
        final String dueNote = (selKind == Models.KIND_LENT ? "Lent" : "Split") + " · " + t.merchant;
        final Context app = getApplicationContext();
        Ui.async(this, () -> {
            Repo r = Repo.get(app);
            if (isNew) r.insertTxn(t);
            else r.updateTxn(t);
            if (t.direction == Models.OUT) {
                r.syncLinkedDue(t.id, fPerson, fDue, dueNote);
                if (t.tagId > 0 && t.tagId != originalTag) r.bumpTag(t.tagId);
            }
            Notifier.cancel(app, t.id);
            SpendWidget.refreshAll(app);
            return true;
        }, ok -> {
            DataBus.post();
            finish();
        });
    }

    private void confirmDelete() {
        Ui.confirm(this, "Delete this entry?", "It will be removed from your totals. If the SMS is scanned again it won't come back.",
            "Delete", () -> {
                final Context app = getApplicationContext();
                final long id = t.id;
                Ui.async(this, () -> {
                    Repo.get(app).deleteTxn(id);
                    SpendWidget.refreshAll(app);
                    return true;
                }, ok -> {
                    DataBus.post();
                    finish();
                });
            });
    }
}
