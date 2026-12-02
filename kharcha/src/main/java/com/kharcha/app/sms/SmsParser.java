package com.kharcha.app.sms;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a bank / UPI / card SMS and works out:
 *  - is it a real transaction (not OTP, promo, reminder, failed txn)
 *  - money OUT (spend) or money IN (credit)
 *  - the amount
 *  - who it was paid to / received from (best effort)
 *
 * Direction rule: whichever debit or credit keyword appears FIRST wins.
 * "Rs 500 debited from A/c ... credited to VPA x" -> OUT
 * "A/c credited with Rs 500 ... debited from VPA x" -> IN
 */
public final class SmsParser {

    public static final int OUT = 0;
    public static final int IN = 1;

    public static final class Result {
        public boolean valid;
        public int direction;
        public double amount;
        public String merchant; // may be null
        public String reason;   // why rejected

        static Result reject(String why) {
            Result r = new Result();
            r.valid = false;
            r.reason = why;
            return r;
        }
    }

    private static Pattern p(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
    }

    // Anything matching these is never a completed transaction.
    private static final Pattern[] BLOCK = {
        p("\\botp\\b"),
        p("\\bone[ -]?time password\\b"),
        p("\\bverification code\\b"),
        p("\\bsecret\\b"),
        p("\\bfailed\\b"),
        p("\\bdeclined\\b"),
        p("\\bunsuccessful\\b"),
        p("\\brejected\\b"),
        p("\\b(collect|payment|money) request\\b"),
        p("\\bhas requested\\b"),
        p("\\brequested (rs|inr|money|payment)"),
        p("\\b(will|to) be (debited|deducted|charged)\\b"),
        p("\\bis due\\b"),
        p("\\bdue (on|by|date)\\b"),
        p("\\bamount due\\b"),
        p("\\bamt due\\b"),
        p("\\bstatement\\b"),
        p("\\blow balance\\b"),
        p("\\bbalance alert\\b"),
        p("\\bminimum balance\\b"),
        p("\\breceived your payment\\b"),
        p("\\bpayment (has been |is )?received\\b"),
        p("\\bpayment of (rs\\.?|inr|₹)\\s*[0-9][0-9,.]*\\s*(has been |is )?received\\b"),
        p("\\breceived towards\\b"),
        p("\\bthank you for (your |the )?payment\\b"),
        p("\\bpre-?approved\\b"),
        p("\\beligible\\b"),
        p("\\bapply now\\b"),
        p("\\bcongratulations\\b"),
    };

    private static final Pattern[] DEBIT = {
        p("\\bdebited\\b"),
        p("\\bdebit (of|for)\\b"),
        p("\\bspent\\b"),
        p("\\bpaid\\b"),
        p("\\bsent\\s*(rs\\.?|inr|₹)"),
        p("\\bdeducted\\b"),
        p("\\bwithdrawn\\b"),
        p("\\bwithdrawal\\b"),
        p("\\bused (at|for|on)\\b"),
        p("\\bpurchase\\b"),
        p("\\btransferred to\\b"),
        p("\\bpayment of\\b"),
        p("\\b(txn|transaction) of\\b"),
    };

    private static final Pattern[] CREDIT = {
        p("\\bcredited\\b"),
        p("\\breceived\\b"),
        p("\\bdeposited\\b"),
        p("\\brefund(ed)?\\b"),
        p("\\brevers(ed|al)\\b"),
        p("\\bcashback of\\b"),
    };

    // Rs / INR / rupee sign followed by a number
    private static final Pattern AMOUNT = p("(?:rs\\.?|inr|₹)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)");
    // "debited by 25.0" style with no currency word (SBI)
    private static final Pattern AMOUNT_BARE = p(
        "(?:debited|deducted|spent|paid|credited|received|sent)\\s+(?:by|for|of|with)?\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\b");

    // words that end a merchant name
    private static final String STOP =
        "(?=\\s+(?:on|via|ref|refno|ref\\.?no|upi|using|avl|avail|available|from|txn|thru|through|is|has|was|dated|at|in|for|bal|info|not)\\b|[.,;:()\\n]|\\s*$)";

    private static final Pattern M_VPA_OUT = p("\\bto\\s+(?:vpa\\s+)?([a-z0-9._-]+)@[a-z0-9.]+");
    private static final Pattern M_VPA_IN = p("\\b(?:from|by)\\s+(?:vpa\\s+)?([a-z0-9._-]+)@[a-z0-9.]+");
    private static final Pattern M_UPI_PATH = p("upi/(?:p2[ma]|[a-z]{2,4})/\\d+/([a-z][^/\\n]{1,40})");
    private static final Pattern M_ICICI = p(";\\s*([a-z][^;\\n]{1,40}?)\\s+credited");
    private static final Pattern M_OUT = p("\\b(?:at|to|towards|trf to)\\s+([a-z][a-z0-9 &'._-]{1,40}?)" + STOP);
    private static final Pattern M_IN = p("\\b(?:from|by)\\s+([a-z][a-z0-9 &'._-]{1,40}?)" + STOP);

    private static final String[] BAD_MERCHANT_START = {
        "rs", "inr", "your", "you", "a/c", "ac ", "acct", "account", "card", "the card",
        "upi", "bank", "a ", "an ", "credit card", "debit card", "ref", "ur ", "u ",
        "neft ", "imps ", "rtgs "
    };

    private SmsParser() {}

    public static Result parse(String body) {
        if (body == null || body.trim().isEmpty()) return Result.reject("empty");

        for (Pattern b : BLOCK) {
            if (b.matcher(body).find()) return Result.reject("blocked: " + b.pattern());
        }

        int debitAt = firstIndex(DEBIT, body);
        int creditAt = firstIndex(CREDIT, body);
        if (debitAt < 0 && creditAt < 0) return Result.reject("no debit/credit word");

        int dir;
        if (debitAt < 0) dir = IN;
        else if (creditAt < 0) dir = OUT;
        else dir = debitAt <= creditAt ? OUT : IN;

        double amount = findAmount(body);
        if (amount <= 0 || amount > 100000000d) return Result.reject("no amount");

        Result r = new Result();
        r.valid = true;
        r.direction = dir;
        r.amount = amount;
        r.merchant = findMerchant(body, dir);
        return r;
    }

    private static int firstIndex(Pattern[] list, String body) {
        int best = -1;
        for (Pattern p : list) {
            Matcher m = p.matcher(body);
            if (m.find()) {
                if (best < 0 || m.start() < best) best = m.start();
            }
        }
        return best;
    }

    static double findAmount(String body) {
        Matcher m = AMOUNT.matcher(body);
        while (m.find()) {
            if (isBalanceContext(body, m.start())) continue;
            double v = toNumber(m.group(1));
            if (v > 0) return v;
        }
        Matcher b = AMOUNT_BARE.matcher(body);
        if (b.find()) {
            double v = toNumber(b.group(1));
            if (v > 0) return v;
        }
        return -1;
    }

    private static boolean isBalanceContext(String body, int start) {
        int from = Math.max(0, start - 16);
        String before = body.substring(from, start).toLowerCase(Locale.US);
        return before.contains("bal") || before.contains("lmt") || before.contains("limit");
    }

    private static double toNumber(String raw) {
        if (raw == null) return -1;
        String s = raw.replace(",", "");
        while (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        if (s.isEmpty()) return -1;
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static String findMerchant(String body, int dir) {
        String found;
        if (dir == OUT) {
            found = firstGood(M_UPI_PATH, body);
            if (found == null) found = firstGood(M_ICICI, body);
            if (found == null) found = firstGood(M_VPA_OUT, body);
            if (found == null) found = firstGood(M_OUT, body);
        } else {
            found = firstGood(M_VPA_IN, body);
            if (found == null) found = firstGood(M_IN, body);
            if (found == null) found = firstGood(M_UPI_PATH, body);
        }
        return found;
    }

    private static String firstGood(Pattern p, String body) {
        Matcher m = p.matcher(body);
        while (m.find()) {
            String c = clean(m.group(1));
            if (c != null) return c;
        }
        return null;
    }

    private static String clean(String raw) {
        if (raw == null) return null;
        String s = raw.replaceAll("\\s+", " ").trim();
        while (!s.isEmpty() && ".,-_'".indexOf(s.charAt(s.length() - 1)) >= 0) {
            s = s.substring(0, s.length() - 1).trim();
        }
        if (s.length() < 2) return null;
        String low = s.toLowerCase(Locale.US);
        for (String bad : BAD_MERCHANT_START) {
            if (low.equals(bad.trim()) || low.startsWith(bad)) return null;
        }
        // reject things that are mostly digits (account / ref numbers)
        int digits = 0;
        for (int i = 0; i < s.length(); i++) if (Character.isDigit(s.charAt(i))) digits++;
        if (digits * 2 > s.length()) return null;
        if (s.length() > 30) s = s.substring(0, 30).trim();
        return titleCase(s);
    }

    private static String titleCase(String s) {
        StringBuilder b = new StringBuilder(s.length());
        boolean start = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetter(c)) {
                b.append(start ? Character.toUpperCase(c) : Character.toLowerCase(c));
                start = false;
            } else {
                b.append(c);
                start = c == ' ' || c == '-' || c == '&';
            }
        }
        return b.toString();
    }

    /** "VM-HDFCBK-S" -> "HDFCBK", "+919876543210" -> "+919876543210" */
    public static String senderLabel(String sender) {
        if (sender == null || sender.trim().isEmpty()) return "Unknown";
        String s = sender.trim();
        if (s.matches("[+0-9 ]+")) return s;
        String[] parts = s.split("-");
        String best = parts[0];
        for (String part : parts) {
            if (part.length() > best.length()) best = part;
        }
        return best.toUpperCase(Locale.US);
    }
}
