package com.kharcha.app.sms;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.util.Log;

import com.kharcha.app.widget.SpendWidget;

/**
 * Reads the SMS inbox to catch anything the live listener missed
 * (phone off, app force-stopped, battery saver...). Safe to run often: duplicates are skipped.
 */
public final class InboxScanner {

    private static final long DAY = 24L * 60 * 60 * 1000;
    private static final String PREFS = "kharcha";
    private static final String KEY_LAST = "last_scan";

    private InboxScanner() {}

    public static boolean canRead(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    /** First run: last 90 days. After that: from 2 days before the previous scan. Returns new txns saved. */
    public static synchronized int scanRecent(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long last = p.getLong(KEY_LAST, 0);
        long from = last == 0 ? now - 90 * DAY : last - 2 * DAY;
        int n = scan(ctx, from, now);
        p.edit().putLong(KEY_LAST, now).apply();
        return n;
    }

    public static long lastScan(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST, 0);
    }

    /** Scan a specific window, e.g. when adding a trip from months ago. */
    public static synchronized int scan(Context ctx, long from, long to) {
        if (!canRead(ctx)) return 0;
        int added = 0;
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                Uri.parse("content://sms/inbox"),
                new String[]{"address", "body", "date"},
                "date >= ? AND date <= ?",
                new String[]{String.valueOf(from), String.valueOf(to)},
                "date ASC");
            if (c == null) return 0;
            int ai = c.getColumnIndex("address");
            int bi = c.getColumnIndex("body");
            int di = c.getColumnIndex("date");
            while (c.moveToNext()) {
                String body = c.getString(bi);
                if (body == null) continue;
                if (Ingest.ingest(ctx, c.getString(ai), body, c.getLong(di), false) != null) added++;
            }
        } catch (Exception e) {
            Log.e("KharchaScan", "inbox scan failed", e);
        } finally {
            if (c != null) c.close();
        }
        if (added > 0) SpendWidget.refreshAll(ctx);
        return added;
    }
}
