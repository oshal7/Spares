package com.kharcha.app.data;

/** Plain data holders and constants. */
public final class Models {

    private Models() {}

    // Txn.direction
    public static final int OUT = 0;
    public static final int IN = 1;

    // Txn.kind
    public static final int KIND_NORMAL = 0;   // counts as my spend / my income
    public static final int KIND_EXCLUDED = 1; // transfer, sent to family, repayment... not counted
    public static final int KIND_LENT = 2;     // money lent, I'll get it back

    // Txn.source
    public static final int SRC_SMS = 0;
    public static final int SRC_MANUAL = 1;

    // Due.direction
    public static final int THEY_OWE = 0;
    public static final int I_OWE = 1;

    public static final class Txn {
        public long id;
        public int direction;
        public int kind;
        public double amount;   // full amount that left / entered the account
        public double myShare;  // my portion (for group payments)
        public String merchant;
        public String sender;
        public String body;
        public long ts;
        public long tagId;
        public long tripId;
        public String note;
        public int source;
        public String person;   // who owes me (split) or who I lent to

        public boolean isSplit() {
            return direction == OUT && kind == KIND_NORMAL && myShare < amount - 0.005;
        }

        public double othersShare() {
            return Math.max(0, amount - myShare);
        }
    }

    public static final class Tag {
        public long id;
        public String name;
        public String emoji;
        public boolean isDefault;
        public int useCount;

        public String label() {
            return (emoji == null || emoji.isEmpty() ? "" : emoji + " ") + name;
        }
    }

    public static final class Trip {
        public long id;
        public String name;
        public long startTs;
        public long endTs; // 0 = still going on

        public boolean isActive() {
            return endTs == 0;
        }
    }

    public static final class Due {
        public long id;
        public String person;
        public double amount;
        public int direction;
        public String note;
        public long txnId;
        public long createdTs;
        public boolean settled;
    }

    public static final class Totals {
        public double mySpend;        // my share of normal spends
        public double paidForOthers;  // the others' share of group payments
        public double lent;
        public double excludedOut;
        public double moneyOut;       // everything that left the account
        public double moneyIn;        // income
        public double excludedIn;     // credits marked "not income"
        public int spendCount;
    }

    public static final class TagStat {
        public long tagId;
        public double sum;
        public int count;
    }
}
