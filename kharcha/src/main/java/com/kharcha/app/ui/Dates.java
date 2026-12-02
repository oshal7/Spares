package com.kharcha.app.ui;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

public final class Dates {

    public static final long DAY = 24L * 60 * 60 * 1000;

    private Dates() {}

    public static long dayStart(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static long dayEnd(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(dayStart(ts));
        c.add(Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis() - 1;
    }

    public static long monthStart(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(dayStart(ts));
        c.set(Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis();
    }

    public static long addMonths(long monthStart, int n) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(monthStart);
        c.add(Calendar.MONTH, n);
        return c.getTimeInMillis();
    }

    public static String monthLabel(long ts) {
        return new SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(new Date(ts));
    }

    public static String time(long ts) {
        return new SimpleDateFormat("h:mm a", Locale.getDefault()).format(new Date(ts)).toLowerCase(Locale.getDefault());
    }

    public static String day(long ts) {
        return new SimpleDateFormat("d MMM", Locale.getDefault()).format(new Date(ts));
    }

    public static String dayYear(long ts) {
        return new SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(new Date(ts));
    }

    /** "Mon, 1 Dec" */
    public static String weekdayDay(long ts) {
        return new SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(new Date(ts));
    }

    /** "10:15 am" today, "Yesterday", otherwise "28 Nov" */
    public static String shortWhen(long ts) {
        long today = dayStart(System.currentTimeMillis());
        if (ts >= today) return time(ts);
        if (ts >= today - DAY) return "Yesterday";
        return day(ts);
    }

    /** "Mon, 1 Dec 2026 · 10:15 am" */
    public static String full(long ts) {
        return new SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(new Date(ts)) + " · " + time(ts);
    }

    public static String range(long start, long end) {
        if (end == 0) return "Since " + day(start);
        if (dayStart(start) == dayStart(end)) return day(start);
        return day(start) + " – " + dayYear(end);
    }

    public static int daysBetween(long start, long end) {
        long e = end == 0 ? System.currentTimeMillis() : end;
        return (int) Math.max(1, (dayStart(e) - dayStart(start)) / DAY + 1);
    }
}
