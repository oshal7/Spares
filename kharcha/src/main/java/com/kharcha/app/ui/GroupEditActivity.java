package com.kharcha.app.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.data.Models.Group;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Repo;

import java.util.List;

/** Create or change a group's rules: dates, tags, shop name, amount range. Shows a live match count. */
public class GroupEditActivity extends Activity {

    private static final String EXTRA_ID = "group_id";

    public static void open(Context c, long id) {
        Intent i = new Intent(c, GroupEditActivity.class);
        i.putExtra(EXTRA_ID, id);
        c.startActivity(i);
    }

    private Group g;
    private List<Tag> tags;

    private EditText name, shop, min, max;
    private Switch useDates;
    private CheckBox ongoing;
    private TextView from, to, preview;
    private View datesBox;
    private FlowLayout tagFlow;

    private final Runnable previewNow = this::updatePreview;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_group_edit);
        name = findViewById(R.id.ge_name);
        shop = findViewById(R.id.ge_shop);
        min = findViewById(R.id.ge_min);
        max = findViewById(R.id.ge_max);
        useDates = findViewById(R.id.ge_use_dates);
        ongoing = findViewById(R.id.ge_ongoing);
        from = findViewById(R.id.ge_from);
        to = findViewById(R.id.ge_to);
        preview = findViewById(R.id.ge_preview);
        datesBox = findViewById(R.id.ge_dates_box);
        tagFlow = findViewById(R.id.ge_tags);

        findViewById(R.id.ge_back).setOnClickListener(v -> finish());
        findViewById(R.id.ge_save).setOnClickListener(v -> save());

        final long id = getIntent().getLongExtra(EXTRA_ID, 0);
        ((TextView) findViewById(R.id.ge_title)).setText(id > 0 ? "Group rules" : "New group");
        Ui.async(this, () -> {
            Repo r = Repo.get(this);
            tags = r.tags();
            Group existing = id > 0 ? r.group(id) : null;
            if (existing != null) return existing;
            Group n = new Group();
            long now = System.currentTimeMillis();
            n.useDates = true;
            n.startTs = Dates.dayStart(now - 3 * Dates.DAY);
            n.endTs = Dates.dayEnd(now);
            return n;
        }, this::fill);
    }

    private void fill(Group group) {
        g = group;
        name.setText(g.name == null ? "" : g.name);
        useDates.setChecked(g.useDates);
        ongoing.setChecked(g.endTs == 0);
        shop.setText(g.merchantKw == null ? "" : g.merchantKw);
        if (g.minAmt > 0) min.setText(Money.plain(g.minAmt));
        if (g.maxAmt > 0) max.setText(Money.plain(g.maxAmt));
        showDates();
        buildTags();

        useDates.setOnCheckedChangeListener((b, on) -> {
            g.useDates = on;
            showDates();
            schedulePreview();
        });
        ongoing.setOnCheckedChangeListener((b, on) -> {
            g.endTs = on ? 0 : Dates.dayEnd(System.currentTimeMillis());
            showDates();
            schedulePreview();
        });
        from.setOnClickListener(v -> Ui.pickDate(this, g.startTs, ts -> {
            g.startTs = Dates.dayStart(ts);
            if (g.endTs != 0 && g.endTs < g.startTs) g.endTs = Dates.dayEnd(ts);
            showDates();
            schedulePreview();
        }));
        to.setOnClickListener(v -> {
            if (g.endTs == 0) return;
            Ui.pickDate(this, g.endTs, ts -> {
                g.endTs = Dates.dayEnd(ts);
                if (g.endTs < g.startTs) g.startTs = Dates.dayStart(ts);
                showDates();
                schedulePreview();
            });
        });
        TextWatcher w = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void afterTextChanged(Editable s) {
                schedulePreview();
            }
        };
        shop.addTextChangedListener(w);
        min.addTextChangedListener(w);
        max.addTextChangedListener(w);
        updatePreview();
    }

    private void showDates() {
        datesBox.setVisibility(g.useDates ? View.VISIBLE : View.GONE);
        from.setText("From  " + Dates.dayYear(g.startTs));
        to.setText(g.endTs == 0 ? "To  now" : "To  " + Dates.dayYear(g.endTs));
        to.setAlpha(g.endTs == 0 ? 0.5f : 1f);
    }

    private void buildTags() {
        tagFlow.removeAllViews();
        for (final Tag tag : tags) {
            TextView c = Views.chip(this, tag.label(), g.tagIds.contains(tag.id));
            c.setOnClickListener(v -> {
                if (!g.tagIds.remove(tag.id)) g.tagIds.add(tag.id);
                v.setSelected(g.tagIds.contains(tag.id));
                schedulePreview();
            });
            tagFlow.addView(c);
        }
    }

    private void readFields() {
        g.merchantKw = shop.getText().toString().trim();
        double lo = Money.parse(min.getText().toString());
        double hi = Money.parse(max.getText().toString());
        g.minAmt = lo > 0 ? lo : 0;
        g.maxAmt = hi > 0 ? hi : 0;
    }

    private void schedulePreview() {
        preview.removeCallbacks(previewNow);
        preview.postDelayed(previewNow, 350);
    }

    private void updatePreview() {
        if (g == null) return;
        readFields();
        final Group snap = copy(g);
        Ui.async(this, () -> Repo.get(this).previewRules(snap), r -> {
            if (!snap.hasRules()) {
                preview.setText("No rules: you'll add spends to it by hand");
            } else {
                int n = (int) r[0];
                preview.setText("Matches " + n + (n == 1 ? " spend" : " spends") + " right now · " + Money.fmt(r[1]));
            }
        });
    }

    private static Group copy(Group src) {
        Group c = new Group();
        c.id = src.id;
        c.name = src.name;
        c.useDates = src.useDates;
        c.startTs = src.startTs;
        c.endTs = src.endTs;
        c.tagIds.addAll(src.tagIds);
        c.merchantKw = src.merchantKw;
        c.minAmt = src.minAmt;
        c.maxAmt = src.maxAmt;
        return c;
    }

    private void save() {
        if (g == null) return;
        String n = name.getText().toString().trim();
        if (n.isEmpty()) {
            Ui.toast(this, "Give the group a name");
            name.requestFocus();
            return;
        }
        readFields();
        if (g.minAmt > 0 && g.maxAmt > 0 && g.maxAmt < g.minAmt) {
            Ui.toast(this, "Max amount is below min amount");
            return;
        }
        g.name = n;
        final Group snap = copy(g);
        final boolean isNew = g.id == 0;
        Ui.async(this, () -> {
            // Ongoing dates for an old group need SMS from that period too
            if (snap.useDates) com.kharcha.app.sms.InboxScanner.scan(this, snap.startTs,
                snap.endTs == 0 ? System.currentTimeMillis() : snap.endTs);
            return Repo.get(this).saveGroup(snap);
        }, id -> {
            DataBus.post();
            if (isNew) GroupActivity.open(this, id);
            finish();
        });
    }
}
