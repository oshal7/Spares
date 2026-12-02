package com.kharcha.app.widget;

import android.app.AlarmManager;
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
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Models.Txn;
import com.kharcha.app.data.Repo;
import com.kharcha.app.notify.Notifier;
import com.kharcha.app.notify.TagActionReceiver;
import com.kharcha.app.ui.Dates;
import com.kharcha.app.ui.MainActivity;
import com.kharcha.app.ui.Money;
import com.kharcha.app.ui.Privacy;
import com.kharcha.app.ui.QuickTagActivity;

import java.util.List;

/**
 * Home screen widget. Private by default: only "N spends to tag" and a Tag button.
 * The eye shows the latest untagged spend with tag buttons for about a minute, then hides them again.
 */
public class SpendWidget extends AppWidgetProvider {

    private static final String ACTION_EYE = "com.kharcha.app.widget.EYE";
    private static final String ACTION_EXPIRE = "com.kharcha.app.widget.EXPIRE";
    private static final long REVEAL_MS = 60_000;

    // One spend at a time fits the widget's default size; "Tag all" covers the rest
    private static final int[] ROWS = {R.id.w_row1};
    private static final int[] ROW_TEXT = {R.id.w_row1_text};
    private static final int[][] ROW_TAGS = {{R.id.w_row1_t1, R.id.w_row1_t2}};
    private static final int[] ROW_MORE = {R.id.w_row1_more};

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        try {
            RemoteViews v = build(context);
            for (int id : ids) manager.updateAppWidget(id, v);
        } catch (Throwable t) {
            Log.e("KharchaWidget", "update failed", t);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_EYE.equals(action)) {
            if (Privacy.widgetRevealed(context)) {
                Privacy.setWidgetRevealUntil(context, 0);
            } else {
                long until = System.currentTimeMillis() + REVEAL_MS;
                Privacy.setWidgetRevealUntil(context, until);
                scheduleHide(context, until);
            }
            refreshAll(context);
        } else if (ACTION_EXPIRE.equals(action)) {
            refreshAll(context);
        } else {
            super.onReceive(context, intent);
        }
    }

    private static void scheduleHide(Context ctx, long at) {
        AlarmManager am = ctx.getSystemService(AlarmManager.class);
        if (am == null) return;
        Intent i = new Intent(ctx, SpendWidget.class).setAction(ACTION_EXPIRE);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, 2, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        // inexact is fine: Android may run it a little later
        am.set(AlarmManager.RTC, at + 500, pi);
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
        List<Txn> untagged = repo.untaggedRecent(ROWS.length);
        int count = repo.untaggedCount();
        boolean revealed = Privacy.widgetRevealed(ctx);
        boolean always = Privacy.widgetAlwaysDetails(ctx);

        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget_spend);

        Intent open = new Intent(ctx, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(R.id.w_header,
            PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        v.setTextViewText(R.id.w_status, count == 0 ? "All spends tagged ✓"
            : count == 1 ? "1 spend to tag" : count + " spends to tag");

        // eye: hidden when details always show
        v.setViewVisibility(R.id.w_eye, always ? View.GONE : View.VISIBLE);
        v.setImageViewResource(R.id.w_eye, revealed ? R.drawable.ic_visibility_off : R.drawable.ic_visibility);
        Intent eye = new Intent(ctx, SpendWidget.class).setAction(ACTION_EYE);
        v.setOnClickPendingIntent(R.id.w_eye,
            PendingIntent.getBroadcast(ctx, 1, eye, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        if (revealed) {
            long now = System.currentTimeMillis();
            long monthStart = Dates.monthStart(now);
            double today = repo.totals(Dates.dayStart(now), Dates.dayStart(now) + Dates.DAY).mySpend;
            double month = repo.totals(monthStart, Dates.addMonths(monthStart, 1)).mySpend;
            v.setViewVisibility(R.id.w_totals, View.VISIBLE);
            v.setTextViewText(R.id.w_totals, "Today " + Money.fmt(today) + "  ·  Month " + Money.fmt(month));
        } else {
            v.setViewVisibility(R.id.w_totals, View.GONE);
        }

        for (int i = 0; i < ROWS.length; i++) {
            if (!revealed || i >= untagged.size()) {
                v.setViewVisibility(ROWS[i], View.GONE);
                continue;
            }
            Txn t = untagged.get(i);
            v.setViewVisibility(ROWS[i], View.VISIBLE);
            v.setTextViewText(ROW_TEXT[i], Money.fmt(t.amount) + "  ·  " + t.merchant + "  ·  " + Dates.shortWhen(t.ts));
            List<Tag> picks = Notifier.suggestions(repo, t, 2);
            for (int j = 0; j < ROW_TAGS[i].length; j++) {
                if (j >= picks.size()) {
                    v.setViewVisibility(ROW_TAGS[i][j], View.GONE);
                    continue;
                }
                Tag tag = picks.get(j);
                v.setViewVisibility(ROW_TAGS[i][j], View.VISIBLE);
                v.setTextViewText(ROW_TAGS[i][j], tag.label());
                Intent act = new Intent(ctx, TagActionReceiver.class).setAction("com.kharcha.app.widget.TAG." + t.id + "." + j);
                act.putExtra(TagActionReceiver.EXTRA_TXN, t.id);
                act.putExtra(TagActionReceiver.EXTRA_TAG, tag.id);
                v.setOnClickPendingIntent(ROW_TAGS[i][j], PendingIntent.getBroadcast(ctx, (int) (t.id * 10 + j), act,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            }
            v.setOnClickPendingIntent(ROW_MORE[i], QuickTagActivity.pending(ctx, t.id, false));
        }

        boolean showButton = count > 0 && (!revealed || count > untagged.size());
        v.setViewVisibility(R.id.w_tag_now, showButton ? View.VISIBLE : View.GONE);
        if (showButton) {
            v.setTextViewText(R.id.w_tag_now, revealed ? "Tag all " + count : "Tag now");
            v.setOnClickPendingIntent(R.id.w_tag_now, QuickTagActivity.pending(ctx, untagged.isEmpty() ? 0 : untagged.get(0).id, true));
        }
        return v;
    }
}
