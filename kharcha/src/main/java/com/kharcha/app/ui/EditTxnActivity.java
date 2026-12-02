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
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.data.Models;
import com.kharcha.app.data.Models.Group;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Models.Txn;
import com.kharcha.app.data.Repo;
import com.kharcha.app.notify.Notifier;
import com.kharcha.app.widget.SpendWidget;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * One spend (or money in) on one screen. Everything saves as you go:
 * tapping a tag saves at once, option rows save when their dialog closes,
 * and typed text saves when you go back. Only a brand-new entry has an "Add" button.
 */
public class EditTxnActivity extends Activity {

    private static final String EXTRA_ID = "id";
    private static final String EXTRA_NEW_DIR = "new_dir";
    private static final int TOP_TAGS = 9;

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
        List<Group> groups;
        Set<Long> inGroups = new HashSet<>();
    }

    private Txn t;
    private boolean isNew;
    private boolean textDirty;
    private boolean groupsTouched;
    private long savedTag;
    private List<Tag> tags = new ArrayList<>();
    private List<Group> groups = new ArrayList<>();
    private final Set<Long> inGroups = new HashSet<>();

    private EditText amount, merchant;
    private TextView title, when, saved, tagLabel;
    private TextView kSpend, kLent, kExcl, iIncome, iExcl;
    private View kindRow, inRow, tagBox, rowSplit, rowLent, rowGroups, rowNote, rowSms, delete, addButton;
    private FlowLayout tagFlow;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_edit_txn);

        title = findViewById(R.id.et_title);
        saved = findViewById(R.id.et_saved);
        amount = findViewById(R.id.et_amount);
        merchant = findViewById(R.id.et_merchant);
        when = findViewById(R.id.et_when);
        kindRow = findViewById(R.id.et_kind_row);
        inRow = findViewById(R.id.et_in_row);
        kSpend = findViewById(R.id.et_k_spend);
        kLent = findViewById(R.id.et_k_lent);
        kExcl = findViewById(R.id.et_k_excl);
        iIncome = findViewById(R.id.et_i_income);
        iExcl = findViewById(R.id.et_i_excl);
        tagBox = findViewById(R.id.et_tag_box);
        tagLabel = findViewById(R.id.et_tag_label);
        tagFlow = findViewById(R.id.et_tags);
        rowSplit = findViewById(R.id.et_row_split);
        rowLent = findViewById(R.id.et_row_lent);
        rowGroups = findViewById(R.id.et_row_groups);
        rowNote = findViewById(R.id.et_row_note);
        rowSms = findViewById(R.id.et_row_sms);
        delete = findViewById(R.id.et_delete);
        addButton = findViewById(R.id.et_save);

        setupRow(rowSplit, R.drawable.ic_call_split, "Split with others");
        setupRow(rowLent, R.drawable.ic_person, "Lent to");
        setupRow(rowGroups, R.drawable.ic_groups, "Groups");
        setupRow(rowNote, R.drawable.ic_notes, "Note");
        setupRow(rowSms, R.drawable.ic_sms, "Bank SMS");

        findViewById(R.id.et_back).setOnClickListener(v -> finish());
        delete.setOnClickListener(v -> confirmDelete());
        addButton.setOnClickListener(v -> addNew());
        kSpend.setOnClickListener(v -> changeKind(Models.KIND_NORMAL));
        kLent.setOnClickListener(v -> changeKind(Models.KIND_LENT));
        kExcl.setOnClickListener(v -> changeKind(Models.KIND_EXCLUDED));
        iIncome.setOnClickListener(v -> changeKind(Models.KIND_NORMAL));
        iExcl.setOnClickListener(v -> changeKind(Models.KIND_EXCLUDED));
        rowSplit.setOnClickListener(v -> editSplit());
        rowLent.setOnClickListener(v -> editLent());
        rowGroups.setOnClickListener(v -> editGroups());
        rowNote.setOnClickListener(v -> editNote());
        rowSms.setOnClickListener(v -> showSms());

        TextWatcher dirty = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void afterTextChanged(Editable s) {
                textDirty = true;
            }
        };

        final long id = getIntent().getLongExtra(EXTRA_ID, 0);
        Ui.async(this, () -> {
            Repo r = Repo.get(this);
            Loaded l = new Loaded();
            l.txn = id > 0 ? r.txn(id) : null;
            l.tags = r.tags();
            l.groups = r.groups();
            if (l.txn != null) for (Group g : r.groupsFor(l.txn)) l.inGroups.add(g.id);
            return l;
        }, l -> {
            fill(l);
            amount.addTextChangedListener(dirty);
            merchant.addTextChangedListener(dirty);
        });
    }

    private void setupRow(View row, int icon, String label) {
        ((ImageView) row.findViewById(R.id.op_icon)).setImageResource(icon);
        ((TextView) row.findViewById(R.id.op_label)).setText(label);
    }

    private void setRowValue(View row, String value) {
        ((TextView) row.findViewById(R.id.op_value)).setText(value);
    }

    private void fill(Loaded l) {
        long id = getIntent().getLongExtra(EXTRA_ID, 0);
        tags = l.tags;
        groups = l.groups;
        inGroups.addAll(l.inGroups);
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
            t.direction = getIntent().getIntExtra(EXTRA_NEW_DIR, Models.OUT);
            t.kind = Models.KIND_NORMAL;
            t.source = Models.SRC_MANUAL;
            t.sender = "Manual";
            t.ts = System.currentTimeMillis();
            isNew = true;
            // a new cash spend joins the group that's going on now, unless the user changes it
            for (Group g : groups) if (g.isOngoing() && t.direction == Models.OUT) inGroups.add(g.id);
            groupsTouched = true;
        }
        savedTag = t.tagId;

        boolean out = t.direction == Models.OUT;
        boolean manual = t.source == Models.SRC_MANUAL;
        title.setText(out ? (isNew ? "Add a cash spend" : "Spend") : (isNew ? "Add money in" : "Money in"));
        delete.setVisibility(isNew ? View.GONE : View.VISIBLE);
        addButton.setVisibility(isNew ? View.VISIBLE : View.GONE);
        amount.setText(isNew ? "" : Money.fmt(t.amount));
        amount.setEnabled(manual);
        if (isNew) {
            amount.setText("");
            amount.requestFocus();
        } else if (manual) {
            amount.setText(Money.plain(t.amount));
        }
        amount.setTextColor(getColor(R.color.text));
        merchant.setText(t.merchant == null ? "" : t.merchant);
        merchant.setHint(out ? "Paid to (e.g. Tea stall)" : "Received from (e.g. Salary)");
        showWhen();

        kindRow.setVisibility(out ? View.VISIBLE : View.GONE);
        inRow.setVisibility(out ? View.GONE : View.VISIBLE);
        rowGroups.setVisibility(out ? View.VISIBLE : View.GONE);
        rowSms.setVisibility(t.body != null && !t.body.isEmpty() ? View.VISIBLE : View.GONE);
        if (out) setRowValue(rowSms, "View");
        renderKind();
        renderRows();
        textDirty = false;
    }

    private void showWhen() {
        boolean manual = t.source == Models.SRC_MANUAL;
        when.setText(Dates.full(t.ts) + (manual ? "  ·  change" : ""));
        if (manual) {
            when.setOnClickListener(v -> Ui.pickDate(this, t.ts, picked -> {
                Calendar keep = Calendar.getInstance();
                keep.setTimeInMillis(t.ts);
                Calendar c = Calendar.getInstance();
                c.setTimeInMillis(picked);
                c.set(Calendar.HOUR_OF_DAY, keep.get(Calendar.HOUR_OF_DAY));
                c.set(Calendar.MINUTE, keep.get(Calendar.MINUTE));
                t.ts = c.getTimeInMillis();
                showWhen();
                persist(null);
            }));
        }
    }

    private void renderKind() {
        boolean out = t.direction == Models.OUT;
        if (out) {
            kSpend.setSelected(t.kind == Models.KIND_NORMAL);
            kLent.setSelected(t.kind == Models.KIND_LENT);
            kExcl.setSelected(t.kind == Models.KIND_EXCLUDED);
        } else {
            iIncome.setSelected(t.kind == Models.KIND_NORMAL);
            iExcl.setSelected(t.kind != Models.KIND_NORMAL);
        }
        boolean normalOut = out && t.kind == Models.KIND_NORMAL;
        tagBox.setVisibility(normalOut ? View.VISIBLE : View.GONE);
        rowSplit.setVisibility(normalOut ? View.VISIBLE : View.GONE);
        rowLent.setVisibility(out && t.kind == Models.KIND_LENT ? View.VISIBLE : View.GONE);
        if (normalOut) buildTags();
    }

    private void renderRows() {
        setRowValue(rowSplit, t.isSplit()
            ? "Mine " + Money.fmt(t.myShare) + (t.person != null && !t.person.isEmpty() ? " · " + t.person + " owes" : "")
            : "Off");
        setRowValue(rowLent, t.person == null || t.person.isEmpty() ? "Add name" : t.person);
        StringBuilder g = new StringBuilder();
        for (Group grp : groups) {
            if (!inGroups.contains(grp.id)) continue;
            if (g.length() > 0) g.append(", ");
            g.append(grp.name);
        }
        setRowValue(rowGroups, g.length() == 0 ? "None" : g.toString());
        setRowValue(rowNote, t.note == null || t.note.isEmpty() ? "Add" : t.note);
    }

    // ───────────── tags: tap = saved ─────────────

    private void buildTags() {
        tagFlow.removeAllViews();
        tagLabel.setText(isNew ? "Tag" : "Tag · tap to save");
        List<Tag> show = new ArrayList<>();
        for (Tag tag : tags) if (tag.id == t.tagId) show.add(tag);
        for (Tag tag : tags) {
            if (show.size() >= TOP_TAGS) break;
            if (tag.id != t.tagId) show.add(tag);
        }
        for (final Tag tag : show) {
            TextView c = Views.chip(this, tag.label(), tag.id == t.tagId);
            c.setOnClickListener(v -> pickTag(tag.id == t.tagId ? 0 : tag.id));
            tagFlow.addView(c);
        }
        if (tags.size() > show.size()) {
            TextView more = Views.chip(this, "All tags…", false);
            more.setOnClickListener(v -> Pickers.tag(this, "Tag", this::pickTag));
            tagFlow.addView(more);
        }
        TextView add = Views.chip(this, "+ New", false);
        add.setOnClickListener(v -> Ui.askText(this, "New tag", "e.g. Petrol, Chai, Gym", null, name ->
            Ui.async(this, () -> {
                Repo r = Repo.get(this);
                long id = r.addTag(name, "");
                tags = r.tags();
                return id;
            }, this::pickTag)));
        tagFlow.addView(add);
    }

    private void pickTag(long tagId) {
        t.tagId = tagId;
        t.autoTag = false;
        Ui.async(this, () -> Repo.get(this).tags(), list -> {
            tags = list;
            buildTags();
        });
        persist(null);
    }

    // ───────────── kind / split / lent / groups / note ─────────────

    private void changeKind(int kind) {
        t.kind = kind;
        if (t.direction == Models.OUT && kind != Models.KIND_NORMAL) t.myShare = 0;
        if (kind == Models.KIND_NORMAL) t.myShare = t.amount;
        if (kind == Models.KIND_EXCLUDED || kind == Models.KIND_NORMAL) t.person = null;
        renderKind();
        renderRows();
        if (kind == Models.KIND_LENT && (t.person == null || t.person.isEmpty())) {
            editLent();
        } else {
            persist(null);
        }
    }

    private void editSplit() {
        final double total = currentAmount();
        if (total <= 0) {
            Ui.toast(this, "Enter the amount first");
            return;
        }
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_split, null);
        final EditText share = v.findViewById(R.id.ds_share);
        final EditText person = v.findViewById(R.id.ds_person);
        final TextView others = v.findViewById(R.id.ds_others);
        ((TextView) v.findViewById(R.id.ds_total)).setText("You paid " + Money.fmt(total) + " in all");
        share.setText(Money.plain(t.isSplit() ? t.myShare : Math.round(total / 2 * 100) / 100.0));
        if (t.person != null) person.setText(t.person);
        final Runnable update = () -> {
            double mine = Money.parse(share.getText().toString());
            others.setText(mine < 0 ? "" : "Others' share " + Money.fmt(Math.max(0, total - mine)) + " · counted as paid for others");
        };
        share.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void afterTextChanged(Editable s) {
                update.run();
            }
        });
        int[] ids = {R.id.ds_div2, R.id.ds_div3, R.id.ds_div4, R.id.ds_div5};
        for (int i = 0; i < ids.length; i++) {
            final int n = i + 2;
            v.findViewById(ids[i]).setOnClickListener(x -> share.setText(Money.plain(Math.round(total / n * 100) / 100.0)));
        }
        update.run();
        new AlertDialog.Builder(this)
            .setTitle("Split with others")
            .setView(v)
            .setPositiveButton("Save", (d, w) -> {
                double mine = Money.parse(share.getText().toString());
                if (mine < 0) return;
                t.myShare = Math.min(mine, total);
                String p = person.getText().toString().trim();
                t.person = p.isEmpty() ? null : p;
                renderRows();
                persist(null);
            })
            .setNeutralButton("No split", (d, w) -> {
                t.myShare = total;
                t.person = null;
                renderRows();
                persist(null);
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void editLent() {
        Ui.askText(this, "Lent to", "Name", t.person, name -> {
            t.person = name;
            renderRows();
            persist(null);
        });
    }

    private void editGroups() {
        if (groups.isEmpty()) {
            Pickers.group(this, "Add to group", id -> Ui.async(this, () -> Repo.get(this).groups(), list -> {
                groups = list;
                inGroups.add(id);
                groupsTouched = true;
                renderRows();
                persist(null);
            }));
            return;
        }
        final String[] names = new String[groups.size()];
        final boolean[] checked = new boolean[groups.size()];
        for (int i = 0; i < groups.size(); i++) {
            names[i] = groups.get(i).name;
            checked[i] = inGroups.contains(groups.get(i).id);
        }
        new AlertDialog.Builder(this)
            .setTitle("Groups")
            .setMultiChoiceItems(names, checked, (d, which, on) -> checked[which] = on)
            .setPositiveButton("Save", (d, w) -> {
                inGroups.clear();
                for (int i = 0; i < groups.size(); i++) if (checked[i]) inGroups.add(groups.get(i).id);
                groupsTouched = true;
                renderRows();
                persist(null);
            })
            .setNeutralButton("+ New group", (d, w) -> Pickers.group(this, "Add to group", id ->
                Ui.async(this, () -> Repo.get(this).groups(), list -> {
                    groups = list;
                    inGroups.add(id);
                    groupsTouched = true;
                    renderRows();
                    persist(null);
                })))
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void editNote() {
        Ui.askText(this, "Note", "e.g. Dinner with team", t.note, text -> {
            t.note = text;
            renderRows();
            persist(null);
        });
    }

    private void showSms() {
        new AlertDialog.Builder(this)
            .setTitle("From " + (t.sender == null ? "SMS" : t.sender))
            .setMessage(t.body)
            .setPositiveButton("Close", null)
            .show();
    }

    // ───────────── saving ─────────────

    private double currentAmount() {
        if (t == null) return 0;
        if (t.source == Models.SRC_MANUAL) return Math.max(0, Money.parse(amount.getText().toString()));
        return t.amount;
    }

    private void readTextFields() {
        if (t.source == Models.SRC_MANUAL) {
            double amt = currentAmount();
            if (amt > 0) {
                boolean wasFull = t.myShare >= t.amount - 0.005;
                t.amount = amt;
                if (t.kind == Models.KIND_NORMAL && (wasFull || t.myShare > amt)) t.myShare = amt;
            }
        }
        String m = merchant.getText().toString().trim();
        t.merchant = m.isEmpty() ? (t.direction == Models.OUT ? "Cash" : "Unknown") : m;
    }

    /** Writes the current state. Skipped for a new entry until "Add" is pressed. */
    private void persist(final Runnable after) {
        if (t == null || isNew) return;
        readTextFields();
        writeAsync(after);
    }

    private void writeAsync(final Runnable after) {
        final Txn snap = t;
        final boolean tagChanged = snap.tagId != savedTag;
        final long newTag = snap.tagId;
        final Set<Long> groupIds = new HashSet<>(inGroups);
        final List<Group> allGroups = new ArrayList<>(groups);
        final boolean wasNew = isNew;
        final boolean syncGroups = groupsTouched;
        groupsTouched = false;
        final Context app = getApplicationContext();
        savedTag = newTag;
        Ui.async(this, () -> {
            Repo r = Repo.get(app);
            if (wasNew) r.insertTxn(snap);
            else r.updateTxn(snap);
            int alsoTagged = 0;
            if (snap.direction == Models.OUT) {
                double due = 0;
                String note = null;
                if (snap.kind == Models.KIND_LENT) {
                    due = snap.amount;
                    note = "Lent · " + snap.merchant;
                } else if (snap.kind == Models.KIND_NORMAL && snap.isSplit()) {
                    due = snap.amount - snap.myShare;
                    note = "Split · " + snap.merchant;
                }
                r.syncLinkedDue(snap.id, snap.kind == Models.KIND_EXCLUDED ? null : snap.person, due, note);
                if (tagChanged && newTag > 0) {
                    r.bumpTag(newTag);
                    alsoTagged = r.tagSameShop(snap.merchant, newTag, snap.id);
                }
                // Group choices only when the user changed them: store just the differences from each
                // group's rules, so the spend keeps following the rules otherwise (e.g. after a tag change).
                if (syncGroups) {
                    for (Group g : allGroups) {
                        boolean want = groupIds.contains(g.id);
                        if (want == g.matches(snap)) r.clearMember(g.id, snap.id);
                        else r.setMember(g.id, snap.id, want ? Models.MEMBER_IN : Models.MEMBER_OUT);
                    }
                }
            }
            Notifier.cancel(app, snap.id);
            SpendWidget.refreshAll(app);
            return alsoTagged;
        }, also -> {
            textDirty = false;
            DataBus.post();
            flashSaved(also > 0 ? "Saved · " + also + " more from " + snap.merchant + " tagged" : "Saved");
            if (after != null) after.run();
        });
    }

    private void flashSaved(String text) {
        saved.setText(text);
        saved.setVisibility(View.VISIBLE);
        saved.removeCallbacks(hideSaved);
        saved.postDelayed(hideSaved, 2500);
    }

    private final Runnable hideSaved = () -> saved.setVisibility(View.INVISIBLE);

    private void addNew() {
        if (t == null) return;
        if (currentAmount() <= 0) {
            Ui.toast(this, "Enter an amount");
            return;
        }
        readTextFields();
        if (t.direction == Models.IN) t.myShare = t.amount;
        writeAsync(this::finish);
        isNew = false;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (textDirty && !isNew && t != null) persist(null);
    }

    private void confirmDelete() {
        Ui.confirm(this, "Delete this entry?", "It's removed from your totals and won't come back on the next SMS check.",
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
