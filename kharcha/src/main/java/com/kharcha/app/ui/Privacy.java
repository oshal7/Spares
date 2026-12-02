package com.kharcha.app.ui;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Hides money on screen so someone else holding the phone doesn't see it.
 * In the app: amounts show as "₹ •••" until the eye is tapped, and hide again when you leave the app.
 * On the widget: only a count shows, unless revealed with the widget's eye (which times out).
 */
public final class Privacy {

    public static final String MASK = "₹ •••";

    private static final String PREFS = "kharcha";
    private static final String KEY_HIDE_ON_OPEN = "privacy_hide_on_open";
    private static final String KEY_WIDGET_DETAILS = "privacy_widget_details";
    private static final String KEY_WIDGET_REVEAL_UNTIL = "privacy_widget_reveal_until";

    private static Boolean hidden;

    private Privacy() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ───────────── in the app ─────────────

    public static synchronized boolean hidden(Context c) {
        if (hidden == null) hidden = hideOnOpen(c);
        return hidden;
    }

    public static synchronized void toggle(Context c) {
        hidden = !hidden(c);
    }

    /** Called when the whole app goes to the background. */
    public static synchronized void appLeft(Context c) {
        if (hideOnOpen(c)) hidden = true;
    }

    /** "₹1,250" or "₹ •••" */
    public static String money(Context c, double v) {
        return hidden(c) ? MASK : Money.fmt(v);
    }

    public static boolean hideOnOpen(Context c) {
        return prefs(c).getBoolean(KEY_HIDE_ON_OPEN, true);
    }

    public static void setHideOnOpen(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_HIDE_ON_OPEN, on).apply();
    }

    // ───────────── on the widget ─────────────

    public static boolean widgetAlwaysDetails(Context c) {
        return prefs(c).getBoolean(KEY_WIDGET_DETAILS, false);
    }

    public static void setWidgetAlwaysDetails(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_WIDGET_DETAILS, on).apply();
    }

    public static boolean widgetRevealed(Context c) {
        return widgetAlwaysDetails(c) || prefs(c).getLong(KEY_WIDGET_REVEAL_UNTIL, 0) > System.currentTimeMillis();
    }

    /** Shows widget details until the given time (0 hides them now). */
    public static void setWidgetRevealUntil(Context c, long until) {
        prefs(c).edit().putLong(KEY_WIDGET_REVEAL_UNTIL, until).apply();
    }
}
