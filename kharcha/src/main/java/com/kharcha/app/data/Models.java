package com.kharcha.app.data;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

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

    // group_members.mode
    public static final int MEMBER_IN = 1;
    public static final int MEMBER_OUT = -1;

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
        public boolean autoTag; // tag was filled in from an earlier spend at the same shop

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

    /**
     * A group of spends (a trip, "office chai", a party...).
     * A spend is in the group if it matches ALL the rules set, unless removed by hand;
     * spends can also be added by hand. A group with no rules only has hand-added spends.
     */
    public static final class Group {
        public long id;
        public String name;
        public boolean useDates;
        public long startTs;
        public long endTs;          // 0 = still going on
        public Set<Long> tagIds = new HashSet<>();
        public String merchantKw;   // comma separated, any match
        public double minAmt;       // 0 = no limit
        public double maxAmt;       // 0 = no limit

        public boolean isOngoing() {
            return useDates && endTs == 0;
        }

        public boolean hasRules() {
            return useDates || !tagIds.isEmpty() || (merchantKw != null && !merchantKw.trim().isEmpty())
                || minAmt > 0 || maxAmt > 0;
        }

        public boolean matches(Txn t) {
            if (!hasRules() || t.direction != OUT) return false;
            if (useDates) {
                if (t.ts < startTs) return false;
                if (endTs != 0 && t.ts > endTs) return false;
            }
            if (!tagIds.isEmpty() && !tagIds.contains(t.tagId)) return false;
            if (merchantKw != null && !merchantKw.trim().isEmpty()) {
                String m = t.merchant == null ? "" : t.merchant.toLowerCase(Locale.ROOT);
                boolean any = false;
                for (String kw : merchantKw.split(",")) {
                    String k = kw.trim().toLowerCase(Locale.ROOT);
                    if (!k.isEmpty() && m.contains(k)) {
                        any = true;
                        break;
                    }
                }
                if (!any) return false;
            }
            if (minAmt > 0 && t.amount < minAmt) return false;
            if (maxAmt > 0 && t.amount > maxAmt) return false;
            return true;
        }
    }

    /** An amount in a group that didn't leave my account, e.g. what my wife paid. */
    public static final class Addon {
        public long id;
        public long groupId;
        public double amount;
        public String note;
        public String paidBy;
        public long ts;
    }

    /** Everything about one group, worked out from its spends and add-ons. */
    public static final class GroupSummary {
        public Group group;
        public List<Txn> txns = new ArrayList<>();
        public List<Addon> addons = new ArrayList<>();
        public double mine;           // my share of my spends
        public double paidForOthers;
        public double lent;
        public double notCounted;
        public double others;         // add-ons paid by other people
        public int count;             // my counted spends

        public double total() {
            return mine + others;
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
