package com.kharcha.app.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.kharcha.app.R;
import com.kharcha.app.data.Models.Group;
import com.kharcha.app.data.Models.GroupSummary;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Repo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Groups: a trip, office chai, a party... by dates, tags, shop, or by hand. */
final class GroupsPage extends Page {

    private LinearLayout activeCard, list;
    private TextView activeName, activeTotal, activeSub, empty;

    GroupsPage(MainActivity a) {
        super(a);
    }

    private static final class Data {
        List<GroupSummary> groups = new ArrayList<>();
        Map<Long, Tag> tags;
    }

    @Override
    protected View create(LayoutInflater inf, ViewGroup parent) {
        View v = inf.inflate(R.layout.page_groups, parent, false);
        activeCard = v.findViewById(R.id.gr_active);
        activeName = v.findViewById(R.id.gr_active_name);
        activeTotal = v.findViewById(R.id.gr_active_total);
        activeSub = v.findViewById(R.id.gr_active_sub);
        list = v.findViewById(R.id.gr_list);
        empty = v.findViewById(R.id.gr_empty);
        v.findViewById(R.id.gr_start).setOnClickListener(x -> startNow());
        v.findViewById(R.id.gr_new).setOnClickListener(x -> GroupEditActivity.open(a, 0));
        return v;
    }

    private void startNow() {
        Ui.askText(a, "Start a group now", "e.g. Goa, Wedding, Flat party", null, name ->
            Ui.async(a, () -> Repo.get(a).startGroupNow(name), id -> {
                Ui.toast(a, name + " started. Spends from now go into it until you end it.");
                refresh();
            }));
    }

    @Override
    void refresh() {
        if (!isReady()) return;
        Ui.async(a, () -> {
            Repo r = Repo.get(a);
            Data d = new Data();
            for (Group g : r.groups()) d.groups.add(r.summary(g));
            d.tags = r.tagMap();
            return d;
        }, this::bind);
    }

    private void bind(Data d) {
        GroupSummary active = null;
        for (GroupSummary s : d.groups) {
            if (s.group.isOngoing()) {
                active = s;
                break;
            }
        }
        if (active != null) {
            final Group g = active.group;
            activeCard.setVisibility(View.VISIBLE);
            activeName.setText(g.name);
            activeTotal.setText(Privacy.money(a, active.total()));
            activeSub.setText(Dates.range(g.startTs, 0) + "  ·  " + active.count + " spends");
            activeCard.findViewById(R.id.gr_open).setOnClickListener(x -> GroupActivity.open(a, g.id));
            activeCard.findViewById(R.id.gr_end).setOnClickListener(x ->
                Ui.confirm(a, "End " + g.name + "?", "New spends will stop joining it by date.", "End it", () ->
                    Ui.async(a, () -> {
                        Repo.get(a).endGroup(g.id);
                        return true;
                    }, ok -> refresh())));
        } else {
            activeCard.setVisibility(View.GONE);
        }

        list.removeAllViews();
        LayoutInflater inf = LayoutInflater.from(a);
        for (final GroupSummary s : d.groups) {
            final Group g = s.group;
            View row = inf.inflate(R.layout.item_group, list, false);
            ((TextView) row.findViewById(R.id.gp_name)).setText((g.isOngoing() ? "● " : "") + g.name);
            ((TextView) row.findViewById(R.id.gp_total)).setText(Privacy.money(a, s.total()));
            ((TextView) row.findViewById(R.id.gp_rules)).setText(Views.rules(g, d.tags));
            String sub = s.count + (s.count == 1 ? " spend" : " spends");
            if (s.others > 0.005) sub += "  ·  " + Privacy.money(a, s.others) + " paid by others";
            ((TextView) row.findViewById(R.id.gp_sub)).setText(sub);
            row.setOnClickListener(x -> GroupActivity.open(a, g.id));
            list.addView(row);
        }
        empty.setVisibility(d.groups.isEmpty() ? View.VISIBLE : View.GONE);
    }
}
