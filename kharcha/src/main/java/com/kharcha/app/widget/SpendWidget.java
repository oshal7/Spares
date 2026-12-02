package com.kharcha.app.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.view.View;
import android.widget.RemoteViews;

import com.kharcha.app.R;
import com.kharcha.app.data.Models.Totals;
import com.kharcha.app.data.Models.Txn;
import com.kharcha.app.data.Repo;
import com.kharcha.app.ui.Dates;
import com.kharcha.app.ui.MainActivity;
import com.kharcha.app.ui.Money;
import com.kharcha.app.ui.QuickTagActivity;

import java.util.List;

/** Home screen widget: today / month spend + the latest untagged spends, one tap to tag. */
public class SpendWidget extends AppWidgetProvider {

    private static final int[] ROWS = {R.id.w_row1, R.id.w_row2, R.id.w_row3};
    private static final int[] ROW_TEXT = {R.id.w_row1_text, R.id.w_row2_text, R.id.w_row3_text};

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        try {
            RemoteViews v = build(context);
            for (int id : ids) manager.updateAppWidget(id, v);
        } catch (Throwable t) {
            Log.e("KharchaWidget", "update failed", t);
        }
    }

    /** Call after any change. Safe from any thread. */
    public static void refreshAll(Context ctx) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(ctx);
            if (m == null) return;
            int[] ids = m.getAppWidgetIds(new ComponentName(ctx, SpendWidget.class));
            if (ids == null || ids.length == 0) return;
            m.updateAppWidget(ids, build(ctx));
        } catch (Throwable t) {
            Log.e("KharchaWidget", "refresh failed", t);
        }
    }

    private static RemoteViews build(Context ctx) {
        Repo repo = Repo.get(ctx);
        long now = System.currentTimeMillis();
        Totals today = repo.totals(Dates.dayStart(now), Dates.dayStart(now) + Dates.DAY);
        long monthStart = Dates.monthStart(now);
        Totals month = repo.totals(monthStart, Dates.addMonths(monthStart, 1));
        List<Txn> untagged = repo.untaggedRecent(ROWS.length);
        int untaggedCount = repo.untaggedCount();

        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget_spend);
        v.setTextViewText(R.id.w_today, Money.fmt(today.mySpend));
        v.setTextViewText(R.id.w_month, Money.fmt(month.mySpend));

        Intent open = new Intent(ctx, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(R.id.w_header,
            PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        if (untagged.isEmpty()) {
            v.setTextViewText(R.id.w_status, "All spends tagged ✓");
            v.setViewVisibility(R.id.w_tag_all, View.GONE);
        } else {
            v.setTextViewText(R.id.w_status, untaggedCount == 1 ? "1 spend needs a tag" : untaggedCount + " spends need a tag");
            v.setViewVisibility(R.id.w_tag_all, untaggedCount > 1 ? View.VISIBLE : View.GONE);
            v.setOnClickPendingIntent(R.id.w_tag_all, QuickTagActivity.pending(ctx, untagged.get(0).id, true));
        }

        for (int i = 0; i < ROWS.length; i++) {
            if (i < untagged.size()) {
                Txn t = untagged.get(i);
                v.setViewVisibility(ROWS[i], View.VISIBLE);
                v.setTextViewText(ROW_TEXT[i], Money.fmt(t.amount) + "  ·  " + t.merchant + "  ·  " + Dates.shortWhen(t.ts));
                v.setOnClickPendingIntent(ROWS[i], QuickTagActivity.pending(ctx, t.id, false));
            } else {
                v.setViewVisibility(ROWS[i], View.GONE);
            }
        }
        return v;
    }
}
