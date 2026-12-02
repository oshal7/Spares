package com.kharcha.app.ui;

import java.util.Locale;

/** ₹ formatting with Indian grouping: ₹1,23,456 / ₹25.50 */
public final class Money {

    private Money() {}

    public static String fmt(double v) {
        boolean neg = v < -0.004;
        long paise = Math.round(Math.abs(v) * 100);
        long rupees = paise / 100;
        int p = (int) (paise % 100);
        String s = "₹" + group(rupees) + (p == 0 ? "" : String.format(Locale.US, ".%02d", p));
        return neg ? "−" + s : s;
    }

    static String group(long n) {
        String s = Long.toString(n);
        if (s.length() <= 3) return s;
        String last3 = s.substring(s.length() - 3);
        String rest = s.substring(0, s.length() - 3);
        StringBuilder b = new StringBuilder();
        int len = rest.length();
        for (int i = 0; i < len; i++) {
            b.append(rest.charAt(i));
            int remaining = len - i - 1;
            if (remaining > 0 && remaining % 2 == 0) b.append(',');
        }
        return b.append(',').append(last3).toString();
    }

    /** Parses user input like "1,250.50". Returns -1 if not a number. */
    public static double parse(String s) {
        if (s == null) return -1;
        String t = s.replace(",", "").replace("₹", "").trim();
        if (t.isEmpty()) return -1;
        try {
            return Double.parseDouble(t);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** For pre-filling inputs: 25 -> "25", 25.5 -> "25.50" */
    public static String plain(double v) {
        long paise = Math.round(v * 100);
        if (paise % 100 == 0) return Long.toString(paise / 100);
        return String.format(Locale.US, "%.2f", v);
    }
}
