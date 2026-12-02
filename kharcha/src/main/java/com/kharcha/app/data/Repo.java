package com.kharcha.app.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.kharcha.app.data.Models.Addon;
import com.kharcha.app.data.Models.Due;
import com.kharcha.app.data.Models.Group;
import com.kharcha.app.data.Models.GroupSummary;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Models.TagStat;
import com.kharcha.app.data.Models.Totals;
import com.kharcha.app.data.Models.Txn;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** All database reads and writes. Call from a background thread. */
public final class Repo {

    public static final int FILTER_ALL = 0;
    public static final int FILTER_UNTAGGED = 1;
    public static final int FILTER_EXCLUDED = 2;

    private static final long DAY = 24L * 60 * 60 * 1000;

    private static Repo instance;
    private final SQLiteDatabase db;

    public static synchronized Repo get(Context ctx) {
        if (instance == null) instance = new Repo(ctx);
        return instance;
    }

    private Repo(Context ctx) {
        db = Db.get(ctx).getWritableDatabase();
    }

    public int schemaVersion() {
        return db.getVersion();
    }

    // ───────────────────────── Tags ─────────────────────────

    public List<Tag> tags() {
        List<Tag> out = new ArrayList<>();
        Cursor c = db.rawQuery("SELECT id, name, emoji, is_default, use_count FROM tags ORDER BY use_count DESC, sort ASC, id ASC", null);
        try {
            while (c.moveToNext()) out.add(readTag(c));
        } finally {
            c.close();
        }
        return out;
    }

    public Map<Long, Tag> tagMap() {
        Map<Long, Tag> m = new HashMap<>();
        for (Tag t : tags()) m.put(t.id, t);
        return m;
    }

    public Tag tag(long id) {
        Cursor c = db.rawQuery("SELECT id, name, emoji, is_default, use_count FROM tags WHERE id = ?", args(id));
        try {
            return c.moveToFirst() ? readTag(c) : null;
        } finally {
            c.close();
        }
    }

    private static Tag readTag(Cursor c) {
        Tag t = new Tag();
        t.id = c.getLong(0);
        t.name = c.getString(1);
        t.emoji = c.getString(2);
        t.isDefault = c.getInt(3) == 1;
        t.useCount = c.getInt(4);
        return t;
    }

    /** Adds a tag, or returns the existing one with the same name. */
    public long addTag(String name, String emoji) {
        String clean = name.trim();
        Cursor c = db.rawQuery("SELECT id FROM tags WHERE LOWER(name) = ?", new String[]{clean.toLowerCase(Locale.ROOT)});
        try {
            if (c.moveToFirst()) return c.getLong(0);
        } finally {
            c.close();
        }
        ContentValues v = new ContentValues();
        v.put("name", clean);
        v.put("emoji", emoji == null ? "" : emoji.trim());
        v.put("is_default", 0);
        v.put("sort", 100);
        return db.insert("tags", null, v);
    }

    public void updateTag(long id, String name, String emoji) {
        ContentValues v = new ContentValues();
        v.put("name", name.trim());
        v.put("emoji", emoji == null ? "" : emoji.trim());
        db.update("tags", v, "id = ?", args(id));
    }

    public void deleteTag(long id) {
        db.execSQL("UPDATE txns SET tag_id = 0, auto_tag = 0 WHERE tag_id = ?", new Object[]{id});
        db.delete("tags", "id = ?", args(id));
    }

    /** Tag used most recently at this shop (case-insensitive), or 0. */
    public long lastTagForMerchant(String merchant) {
        if (merchant == null || merchant.trim().isEmpty()) return 0;
        Cursor c = db.rawQuery("SELECT tag_id FROM txns WHERE merchant = ? COLLATE NOCASE AND tag_id > 0 "
            + "AND direction = 0 ORDER BY ts DESC LIMIT 1", new String[]{merchant});
        try {
            return c.moveToFirst() ? c.getLong(0) : 0;
        } finally {
            c.close();
        }
    }

    // ───────────────────────── Transactions ─────────────────────────

    private static final String TXN_COLS =
        "id, direction, kind, amount, my_share, merchant, sender, body, ts, tag_id, trip_id, note, source, person, auto_tag";

    private static Txn readTxn(Cursor c) {
        Txn t = new Txn();
        t.id = c.getLong(0);
        t.direction = c.getInt(1);
        t.kind = c.getInt(2);
        t.amount = c.getDouble(3);
        t.myShare = c.getDouble(4);
        t.merchant = c.getString(5);
        t.sender = c.getString(6);
        t.body = c.getString(7);
        t.ts = c.getLong(8);
        t.tagId = c.getLong(9);
        // column 10 (trip_id) is the v1 trip link; group membership now lives in group_members
        t.note = c.getString(11);
        t.source = c.getInt(12);
        t.person = c.getString(13);
        t.autoTag = c.getInt(14) == 1;
        return t;
    }

    private static ContentValues txnValues(Txn t) {
        ContentValues v = new ContentValues();
        v.put("direction", t.direction);
        v.put("kind", t.kind);
        v.put("amount", t.amount);
        v.put("my_share", t.myShare);
        v.put("merchant", t.merchant);
        v.put("sender", t.sender);
        v.put("body", t.body);
        v.put("ts", t.ts);
        v.put("tag_id", t.tagId);
        v.put("note", t.note);
        v.put("source", t.source);
        v.put("person", t.person);
        v.put("auto_tag", t.autoTag ? 1 : 0);
        return v;
    }

    public long insertTxn(Txn t) {
        ContentValues v = txnValues(t);
        v.put("created_ts", System.currentTimeMillis());
        t.id = db.insert("txns", null, v);
        return t.id;
    }

    public void updateTxn(Txn t) {
        db.update("txns", txnValues(t), "id = ?", args(t.id));
    }

    public void deleteTxn(long id) {
        Txn t = txn(id);
        if (t != null && t.body != null && !t.body.isEmpty()) {
            ContentValues v = new ContentValues();
            v.put("body", t.body);
            v.put("ts", t.ts);
            db.insert("deleted_sms", null, v);
        }
        db.delete("dues", "txn_id = ? AND settled = 0", args(id));
        db.delete("group_members", "txn_id = ?", args(id));
        db.delete("txns", "id = ?", args(id));
    }

    public Txn txn(long id) {
        Cursor c = db.rawQuery("SELECT " + TXN_COLS + " FROM txns WHERE id = ?", args(id));
        try {
            return c.moveToFirst() ? readTxn(c) : null;
        } finally {
            c.close();
        }
    }

    /** Same SMS text within 2 minutes = already saved (live listener + inbox scan overlap), or deleted by the user. */
    public boolean isDuplicate(String body, long ts) {
        String[] a = {body, String.valueOf(ts - 120000), String.valueOf(ts + 120000)};
        return exists("SELECT COUNT(*) FROM txns WHERE body = ? AND ts BETWEEN ? AND ?", a)
            || exists("SELECT COUNT(*) FROM deleted_sms WHERE body = ? AND ts BETWEEN ? AND ?", a);
    }

    private boolean exists(String sql, String[] a) {
        Cursor c = db.rawQuery(sql, a);
        try {
            return c.moveToFirst() && c.getInt(0) > 0;
        } finally {
            c.close();
        }
    }

    public List<Txn> spends(long from, long to, int filter) {
        String where;
        if (filter == FILTER_UNTAGGED) where = "direction = 0 AND kind = 0 AND tag_id = 0";
        else if (filter == FILTER_EXCLUDED) where = "direction = 0 AND kind != 0";
        else where = "direction = 0";
        return query("SELECT " + TXN_COLS + " FROM txns WHERE " + where + " AND ts >= ? AND ts < ? ORDER BY ts DESC LIMIT 500",
            new String[]{String.valueOf(from), String.valueOf(to)});
    }

    /** Latest spends, newest first. */
    public List<Txn> recentSpends(int limit) {
        return query("SELECT " + TXN_COLS + " FROM txns WHERE direction = 0 ORDER BY ts DESC LIMIT " + limit, new String[0]);
    }

    /** All spends in a time window (for group rules). */
    public List<Txn> spendsBetween(long from, long to) {
        return query("SELECT " + TXN_COLS + " FROM txns WHERE direction = 0 AND ts >= ? AND ts <= ? ORDER BY ts DESC",
            new String[]{String.valueOf(from), String.valueOf(to)});
    }

    /** Spends whose shop or note contains the text; newest first. Empty text = recent spends. */
    public List<Txn> searchSpends(String text, int limit) {
        String q = "%" + (text == null ? "" : text.trim()) + "%";
        return query("SELECT " + TXN_COLS + " FROM txns WHERE direction = 0 AND (merchant LIKE ? OR note LIKE ?) "
            + "ORDER BY ts DESC LIMIT " + limit, new String[]{q, q});
    }

    public List<Txn> txnsByIds(Collection<Long> ids) {
        List<Txn> out = new ArrayList<>();
        for (Long id : ids) {
            Txn t = txn(id);
            if (t != null) out.add(t);
        }
        return out;
    }

    public List<Txn> incomes(long from, long to) {
        return query("SELECT " + TXN_COLS + " FROM txns WHERE direction = 1 AND ts >= ? AND ts < ? ORDER BY ts DESC LIMIT 300",
            new String[]{String.valueOf(from), String.valueOf(to)});
    }

    public List<Txn> tagTxns(long tagId, long from, long to) {
        return query("SELECT " + TXN_COLS + " FROM txns WHERE direction = 0 AND kind = 0 AND tag_id = ? AND ts >= ? AND ts < ? ORDER BY ts DESC",
            new String[]{String.valueOf(tagId), String.valueOf(from), String.valueOf(to)});
    }

    /** Untagged spends from the last 30 days, newest first. */
    public List<Txn> untaggedRecent(int limit) {
        long since = System.currentTimeMillis() - 30 * DAY;
        return query("SELECT " + TXN_COLS + " FROM txns WHERE direction = 0 AND kind = 0 AND tag_id = 0 AND ts >= ? ORDER BY ts DESC LIMIT " + limit,
            new String[]{String.valueOf(since)});
    }

    public int untaggedCount() {
        long since = System.currentTimeMillis() - 30 * DAY;
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM txns WHERE direction = 0 AND kind = 0 AND tag_id = 0 AND ts >= ?",
            new String[]{String.valueOf(since)});
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    private List<Txn> query(String sql, String[] a) {
        List<Txn> out = new ArrayList<>();
        Cursor c = db.rawQuery(sql, a);
        try {
            while (c.moveToNext()) out.add(readTxn(c));
        } finally {
            c.close();
        }
        return out;
    }

    /** User picked a tag: save it and remember it for this shop. */
    public void setTag(long txnId, long tagId) {
        db.execSQL("UPDATE txns SET tag_id = ?, auto_tag = 0 WHERE id = ?", new Object[]{tagId, txnId});
        bumpTag(tagId);
    }

    public void setTagMany(Collection<Long> ids, long tagId) {
        db.beginTransaction();
        try {
            for (Long id : ids) db.execSQL("UPDATE txns SET tag_id = ?, auto_tag = 0 WHERE id = ?", new Object[]{tagId, id});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        bumpTag(tagId);
    }

    /**
     * Gives every other UNTAGGED spend at the same shop this tag (marked as auto).
     * Returns how many were tagged.
     */
    public int tagSameShop(String merchant, long tagId, long exceptId) {
        if (merchant == null || merchant.trim().isEmpty() || tagId <= 0) return 0;
        ContentValues v = new ContentValues();
        v.put("tag_id", tagId);
        v.put("auto_tag", 1);
        return db.update("txns", v, "direction = 0 AND kind = 0 AND tag_id = 0 AND id != ? AND merchant = ? COLLATE NOCASE",
            new String[]{String.valueOf(exceptId), merchant});
    }

    public void bumpTag(long tagId) {
        if (tagId > 0) db.execSQL("UPDATE tags SET use_count = use_count + 1 WHERE id = ?", new Object[]{tagId});
    }

    public void setKind(long txnId, int kind) {
        db.execSQL("UPDATE txns SET kind = ?, my_share = CASE WHEN ? = 0 THEN amount ELSE 0 END WHERE id = ?",
            new Object[]{kind, kind, txnId});
    }

    public void setKindMany(Collection<Long> ids, int kind) {
        db.beginTransaction();
        try {
            for (Long id : ids) setKind(id, kind);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    // ───────────────────────── Totals ─────────────────────────

    private static final String TOTALS_SELECT = "SELECT "
        + "TOTAL(CASE WHEN direction = 0 AND kind = 0 THEN my_share ELSE 0 END), "
        + "TOTAL(CASE WHEN direction = 0 AND kind = 0 THEN amount - my_share ELSE 0 END), "
        + "TOTAL(CASE WHEN direction = 0 AND kind = 2 THEN amount ELSE 0 END), "
        + "TOTAL(CASE WHEN direction = 0 AND kind = 1 THEN amount ELSE 0 END), "
        + "TOTAL(CASE WHEN direction = 0 THEN amount ELSE 0 END), "
        + "TOTAL(CASE WHEN direction = 1 AND kind = 0 THEN amount ELSE 0 END), "
        + "TOTAL(CASE WHEN direction = 1 AND kind != 0 THEN amount ELSE 0 END), "
        + "TOTAL(CASE WHEN direction = 0 AND kind = 0 THEN 1 ELSE 0 END) "
        + "FROM txns WHERE ";

    public Totals totals(long from, long to) {
        Totals t = new Totals();
        Cursor c = db.rawQuery(TOTALS_SELECT + "ts >= ? AND ts < ?", new String[]{String.valueOf(from), String.valueOf(to)});
        try {
            if (c.moveToFirst()) {
                t.mySpend = c.getDouble(0);
                t.paidForOthers = c.getDouble(1);
                t.lent = c.getDouble(2);
                t.excludedOut = c.getDouble(3);
                t.moneyOut = c.getDouble(4);
                t.moneyIn = c.getDouble(5);
                t.excludedIn = c.getDouble(6);
                t.spendCount = (int) Math.round(c.getDouble(7));
            }
        } finally {
            c.close();
        }
        return t;
    }

    public List<TagStat> tagBreakdown(long from, long to) {
        List<TagStat> out = new ArrayList<>();
        Cursor c = db.rawQuery("SELECT tag_id, TOTAL(my_share), COUNT(*) FROM txns "
                + "WHERE direction = 0 AND kind = 0 AND ts >= ? AND ts < ? GROUP BY tag_id ORDER BY 2 DESC",
            new String[]{String.valueOf(from), String.valueOf(to)});
        try {
            while (c.moveToNext()) {
                TagStat s = new TagStat();
                s.tagId = c.getLong(0);
                s.sum = c.getDouble(1);
                s.count = c.getInt(2);
                out.add(s);
            }
        } finally {
            c.close();
        }
        return out;
    }

    // ───────────────────────── Groups ─────────────────────────

    private static final String GROUP_COLS = "id, name, start_ts, end_ts, use_dates, tag_ids, merchant_kw, min_amt, max_amt";

    private static Group readGroup(Cursor c) {
        Group g = new Group();
        g.id = c.getLong(0);
        g.name = c.getString(1);
        g.startTs = c.getLong(2);
        g.endTs = c.getLong(3);
        g.useDates = c.getInt(4) == 1;
        String tags = c.getString(5);
        if (tags != null) {
            for (String s : tags.split(",")) {
                try {
                    if (!s.trim().isEmpty()) g.tagIds.add(Long.parseLong(s.trim()));
                } catch (NumberFormatException ignored) {
                    // skip bad value
                }
            }
        }
        g.merchantKw = c.getString(6);
        g.minAmt = c.getDouble(7);
        g.maxAmt = c.getDouble(8);
        return g;
    }

    private static ContentValues groupValues(Group g) {
        ContentValues v = new ContentValues();
        v.put("name", g.name.trim());
        v.put("start_ts", g.startTs);
        v.put("end_ts", g.endTs);
        v.put("use_dates", g.useDates ? 1 : 0);
        StringBuilder tags = new StringBuilder();
        for (Long id : g.tagIds) {
            if (tags.length() > 0) tags.append(',');
            tags.append(id);
        }
        v.put("tag_ids", tags.toString());
        v.put("merchant_kw", g.merchantKw == null ? "" : g.merchantKw.trim());
        v.put("min_amt", g.minAmt);
        v.put("max_amt", g.maxAmt);
        return v;
    }

    public List<Group> groups() {
        List<Group> out = new ArrayList<>();
        Cursor c = db.rawQuery("SELECT " + GROUP_COLS + " FROM trips ORDER BY (use_dates = 1 AND end_ts = 0) DESC, start_ts DESC, id DESC", null);
        try {
            while (c.moveToNext()) out.add(readGroup(c));
        } finally {
            c.close();
        }
        return out;
    }

    public Group group(long id) {
        Cursor c = db.rawQuery("SELECT " + GROUP_COLS + " FROM trips WHERE id = ?", args(id));
        try {
            return c.moveToFirst() ? readGroup(c) : null;
        } finally {
            c.close();
        }
    }

    public long saveGroup(Group g) {
        if (g.id > 0) {
            db.update("trips", groupValues(g), "id = ?", args(g.id));
            return g.id;
        }
        ContentValues v = groupValues(g);
        v.put("created_ts", System.currentTimeMillis());
        g.id = db.insert("trips", null, v);
        return g.id;
    }

    /** Ends ongoing date groups, then starts a new one from now. */
    public long startGroupNow(String name) {
        long now = System.currentTimeMillis();
        db.execSQL("UPDATE trips SET end_ts = ? WHERE use_dates = 1 AND end_ts = 0", new Object[]{now});
        Group g = new Group();
        g.name = name;
        g.useDates = true;
        g.startTs = now;
        g.endTs = 0;
        return saveGroup(g);
    }

    public void endGroup(long id) {
        db.execSQL("UPDATE trips SET end_ts = ? WHERE id = ?", new Object[]{System.currentTimeMillis(), id});
    }

    public void deleteGroup(long id) {
        db.delete("group_members", "group_id = ?", args(id));
        db.delete("group_addons", "group_id = ?", args(id));
        db.execSQL("UPDATE txns SET trip_id = 0 WHERE trip_id = ?", new Object[]{id});
        db.delete("trips", "id = ?", args(id));
    }

    /** txnId -> MEMBER_IN / MEMBER_OUT for one group. */
    public Map<Long, Integer> members(long groupId) {
        Map<Long, Integer> m = new HashMap<>();
        Cursor c = db.rawQuery("SELECT txn_id, mode FROM group_members WHERE group_id = ?", args(groupId));
        try {
            while (c.moveToNext()) m.put(c.getLong(0), c.getInt(1));
        } finally {
            c.close();
        }
        return m;
    }

    public void setMember(long groupId, long txnId, int mode) {
        db.execSQL("INSERT OR REPLACE INTO group_members (group_id, txn_id, mode) VALUES (?, ?, ?)",
            new Object[]{groupId, txnId, mode});
    }

    public void clearMember(long groupId, long txnId) {
        db.delete("group_members", "group_id = ? AND txn_id = ?", new String[]{String.valueOf(groupId), String.valueOf(txnId)});
    }

    public void setMembers(long groupId, Collection<Long> txnIds, int mode) {
        db.beginTransaction();
        try {
            for (Long id : txnIds) setMember(groupId, id, mode);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public boolean isInGroup(Group g, Txn t) {
        Integer mode = members(g.id).get(t.id);
        if (mode != null) return mode == Models.MEMBER_IN;
        return g.matches(t);
    }

    /** Groups this spend is in. */
    public List<Group> groupsFor(Txn t) {
        List<Group> out = new ArrayList<>();
        Map<Long, Integer> modes = new HashMap<>();
        Cursor c = db.rawQuery("SELECT group_id, mode FROM group_members WHERE txn_id = ?", args(t.id));
        try {
            while (c.moveToNext()) modes.put(c.getLong(0), c.getInt(1));
        } finally {
            c.close();
        }
        for (Group g : groups()) {
            Integer mode = modes.get(g.id);
            boolean in = mode != null ? mode == Models.MEMBER_IN : g.matches(t);
            if (in) out.add(g);
        }
        return out;
    }

    /** All spends in the group, add-ons, and the totals. */
    public GroupSummary summary(Group g) {
        GroupSummary s = new GroupSummary();
        s.group = g;
        Map<Long, Integer> modes = members(g.id);

        List<Txn> candidates;
        if (g.hasRules()) {
            long from = g.useDates ? g.startTs : 0;
            long to = g.useDates && g.endTs != 0 ? g.endTs : Long.MAX_VALUE;
            candidates = spendsBetween(from, to);
        } else {
            candidates = new ArrayList<>();
        }
        Map<Long, Txn> in = new HashMap<>();
        for (Txn t : candidates) {
            Integer mode = modes.get(t.id);
            if (mode != null && mode == Models.MEMBER_OUT) continue;
            if (g.matches(t) || (mode != null && mode == Models.MEMBER_IN)) in.put(t.id, t);
        }
        for (Map.Entry<Long, Integer> e : modes.entrySet()) {
            if (e.getValue() == Models.MEMBER_IN && !in.containsKey(e.getKey())) {
                Txn t = txn(e.getKey());
                if (t != null) in.put(t.id, t);
            }
        }
        s.txns.addAll(in.values());
        java.util.Collections.sort(s.txns, (a, b) -> Long.compare(b.ts, a.ts));
        for (Txn t : s.txns) {
            if (t.kind == Models.KIND_NORMAL) {
                s.mine += t.myShare;
                s.paidForOthers += t.amount - t.myShare;
                s.count++;
            } else if (t.kind == Models.KIND_LENT) {
                s.lent += t.amount;
            } else {
                s.notCounted += t.amount;
            }
        }
        s.addons = addons(g.id);
        for (Addon a : s.addons) s.others += a.amount;
        return s;
    }

    public List<TagStat> tagBreakdown(List<Txn> txns) {
        Map<Long, TagStat> m = new HashMap<>();
        for (Txn t : txns) {
            if (t.kind != Models.KIND_NORMAL) continue;
            TagStat s = m.get(t.tagId);
            if (s == null) {
                s = new TagStat();
                s.tagId = t.tagId;
                m.put(t.tagId, s);
            }
            s.sum += t.myShare;
            s.count++;
        }
        List<TagStat> out = new ArrayList<>(m.values());
        java.util.Collections.sort(out, (a, b) -> Double.compare(b.sum, a.sum));
        return out;
    }

    /** How many spends the rules would pick up right now (for the group editor preview). */
    public double[] previewRules(Group g) {
        if (!g.hasRules()) return new double[]{0, 0};
        long from = g.useDates ? g.startTs : 0;
        long to = g.useDates && g.endTs != 0 ? g.endTs : Long.MAX_VALUE;
        double sum = 0;
        int n = 0;
        for (Txn t : spendsBetween(from, to)) {
            if (g.matches(t) && t.kind == Models.KIND_NORMAL) {
                sum += t.myShare;
                n++;
            }
        }
        return new double[]{n, sum};
    }

    // ───────────────────────── Group add-ons ─────────────────────────

    public List<Addon> addons(long groupId) {
        List<Addon> out = new ArrayList<>();
        Cursor c = db.rawQuery("SELECT id, group_id, amount, note, paid_by, ts FROM group_addons WHERE group_id = ? ORDER BY ts DESC", args(groupId));
        try {
            while (c.moveToNext()) {
                Addon a = new Addon();
                a.id = c.getLong(0);
                a.groupId = c.getLong(1);
                a.amount = c.getDouble(2);
                a.note = c.getString(3);
                a.paidBy = c.getString(4);
                a.ts = c.getLong(5);
                out.add(a);
            }
        } finally {
            c.close();
        }
        return out;
    }

    public long addAddon(long groupId, double amount, String note, String paidBy) {
        ContentValues v = new ContentValues();
        v.put("group_id", groupId);
        v.put("amount", amount);
        v.put("note", note);
        v.put("paid_by", paidBy);
        v.put("ts", System.currentTimeMillis());
        v.put("created_ts", System.currentTimeMillis());
        return db.insert("group_addons", null, v);
    }

    public void deleteAddon(long id) {
        db.delete("group_addons", "id = ?", args(id));
    }

    // ───────────────────────── Dues ─────────────────────────

    private static Due readDue(Cursor c) {
        Due d = new Due();
        d.id = c.getLong(0);
        d.person = c.getString(1);
        d.amount = c.getDouble(2);
        d.direction = c.getInt(3);
        d.note = c.getString(4);
        d.txnId = c.getLong(5);
        d.createdTs = c.getLong(6);
        d.settled = c.getInt(7) == 1;
        return d;
    }

    public List<Due> openDues() {
        List<Due> out = new ArrayList<>();
        Cursor c = db.rawQuery("SELECT id, person, amount, direction, note, txn_id, created_ts, settled FROM dues WHERE settled = 0 ORDER BY created_ts DESC", null);
        try {
            while (c.moveToNext()) out.add(readDue(c));
        } finally {
            c.close();
        }
        return out;
    }

    /** [0] = others owe me, [1] = I owe others. Unsettled only. */
    public double[] dueTotals() {
        Cursor c = db.rawQuery("SELECT TOTAL(CASE WHEN direction = 0 THEN amount ELSE 0 END), "
            + "TOTAL(CASE WHEN direction = 1 THEN amount ELSE 0 END) FROM dues WHERE settled = 0", null);
        try {
            if (c.moveToFirst()) return new double[]{c.getDouble(0), c.getDouble(1)};
            return new double[]{0, 0};
        } finally {
            c.close();
        }
    }

    public long addDue(String person, double amount, int direction, String note, long txnId) {
        ContentValues v = new ContentValues();
        v.put("person", person.trim());
        v.put("amount", amount);
        v.put("direction", direction);
        v.put("note", note);
        v.put("txn_id", txnId);
        v.put("created_ts", System.currentTimeMillis());
        v.put("settled", 0);
        return db.insert("dues", null, v);
    }

    public void settleDue(long id) {
        db.execSQL("UPDATE dues SET settled = 1, settled_ts = ? WHERE id = ?", new Object[]{System.currentTimeMillis(), id});
    }

    public void deleteDue(long id) {
        db.delete("dues", "id = ?", args(id));
    }

    /** Keeps the "they owe me" entry for a split / lent spend in step with the spend. */
    public void syncLinkedDue(long txnId, String person, double amount, String note) {
        db.delete("dues", "txn_id = ? AND settled = 0", args(txnId));
        if (person != null && !person.trim().isEmpty() && amount > 0.005) {
            addDue(person, amount, Models.THEY_OWE, note, txnId);
        }
    }

    private static String[] args(long id) {
        return new String[]{String.valueOf(id)};
    }
}
