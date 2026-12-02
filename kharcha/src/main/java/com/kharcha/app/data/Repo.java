package com.kharcha.app.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.kharcha.app.data.Models.Due;
import com.kharcha.app.data.Models.Tag;
import com.kharcha.app.data.Models.TagStat;
import com.kharcha.app.data.Models.Totals;
import com.kharcha.app.data.Models.Trip;
import com.kharcha.app.data.Models.Txn;

import java.util.ArrayList;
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
        db.execSQL("UPDATE txns SET tag_id = 0 WHERE tag_id = ?", new Object[]{id});
        db.delete("tags", "id = ?", args(id));
    }

    /** Tag most recently used for this merchant, or 0. */
    public long lastTagForMerchant(String merchant) {
        if (merchant == null || merchant.isEmpty()) return 0;
        Cursor c = db.rawQuery("SELECT tag_id FROM txns WHERE merchant = ? AND tag_id > 0 ORDER BY ts DESC LIMIT 1", new String[]{merchant});
        try {
            return c.moveToFirst() ? c.getLong(0) : 0;
        } finally {
            c.close();
        }
    }

    // ───────────────────────── Transactions ─────────────────────────

    private static final String TXN_COLS =
        "id, direction, kind, amount, my_share, merchant, sender, body, ts, tag_id, trip_id, note, source, person";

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
        t.tripId = c.getLong(10);
        t.note = c.getString(11);
        t.source = c.getInt(12);
        t.person = c.getString(13);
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
        v.put("trip_id", t.tripId);
        v.put("note", t.note);
        v.put("source", t.source);
        v.put("person", t.person);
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

    /** Same SMS text within 2 minutes = already saved (live listener + inbox scan overlap). */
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

    public List<Txn> incomes(long from, long to) {
        return query("SELECT " + TXN_COLS + " FROM txns WHERE direction = 1 AND ts >= ? AND ts < ? ORDER BY ts DESC LIMIT 300",
            new String[]{String.valueOf(from), String.valueOf(to)});
    }

    public List<Txn> tripTxns(long tripId) {
        return query("SELECT " + TXN_COLS + " FROM txns WHERE trip_id = ? ORDER BY ts DESC", args(tripId));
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

    public void setTag(long txnId, long tagId) {
        db.execSQL("UPDATE txns SET tag_id = ? WHERE id = ?", new Object[]{tagId, txnId});
        if (tagId > 0) db.execSQL("UPDATE tags SET use_count = use_count + 1 WHERE id = ?", new Object[]{tagId});
    }

    public void bumpTag(long tagId) {
        if (tagId > 0) db.execSQL("UPDATE tags SET use_count = use_count + 1 WHERE id = ?", new Object[]{tagId});
    }

    public void setKind(long txnId, int kind) {
        db.execSQL("UPDATE txns SET kind = ?, my_share = CASE WHEN ? = 0 THEN amount ELSE 0 END WHERE id = ?",
            new Object[]{kind, kind, txnId});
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
        return readTotals(db.rawQuery(TOTALS_SELECT + "ts >= ? AND ts < ?",
            new String[]{String.valueOf(from), String.valueOf(to)}));
    }

    public Totals tripTotals(long tripId) {
        return readTotals(db.rawQuery(TOTALS_SELECT + "trip_id = ?", args(tripId)));
    }

    private static Totals readTotals(Cursor c) {
        Totals t = new Totals();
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
        return readStats(db.rawQuery("SELECT tag_id, TOTAL(my_share), COUNT(*) FROM txns "
                + "WHERE direction = 0 AND kind = 0 AND ts >= ? AND ts < ? GROUP BY tag_id ORDER BY 2 DESC",
            new String[]{String.valueOf(from), String.valueOf(to)}));
    }

    public List<TagStat> tripTagBreakdown(long tripId) {
        return readStats(db.rawQuery("SELECT tag_id, TOTAL(my_share), COUNT(*) FROM txns "
            + "WHERE direction = 0 AND kind = 0 AND trip_id = ? GROUP BY tag_id ORDER BY 2 DESC", args(tripId)));
    }

    private static List<TagStat> readStats(Cursor c) {
        List<TagStat> out = new ArrayList<>();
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

    // ───────────────────────── Trips ─────────────────────────

    private static Trip readTrip(Cursor c) {
        Trip t = new Trip();
        t.id = c.getLong(0);
        t.name = c.getString(1);
        t.startTs = c.getLong(2);
        t.endTs = c.getLong(3);
        return t;
    }

    public List<Trip> trips() {
        List<Trip> out = new ArrayList<>();
        Cursor c = db.rawQuery("SELECT id, name, start_ts, end_ts FROM trips ORDER BY start_ts DESC", null);
        try {
            while (c.moveToNext()) out.add(readTrip(c));
        } finally {
            c.close();
        }
        return out;
    }

    public Map<Long, Trip> tripMap() {
        Map<Long, Trip> m = new HashMap<>();
        for (Trip t : trips()) m.put(t.id, t);
        return m;
    }

    public Trip trip(long id) {
        Cursor c = db.rawQuery("SELECT id, name, start_ts, end_ts FROM trips WHERE id = ?", args(id));
        try {
            return c.moveToFirst() ? readTrip(c) : null;
        } finally {
            c.close();
        }
    }

    public Trip activeTrip() {
        Cursor c = db.rawQuery("SELECT id, name, start_ts, end_ts FROM trips WHERE end_ts = 0 ORDER BY start_ts DESC LIMIT 1", null);
        try {
            return c.moveToFirst() ? readTrip(c) : null;
        } finally {
            c.close();
        }
    }

    /** The trip running at this moment, or 0. */
    public long tripIdAt(long ts) {
        Cursor c = db.rawQuery("SELECT id FROM trips WHERE start_ts <= ? AND (end_ts = 0 OR end_ts >= ?) ORDER BY start_ts DESC LIMIT 1",
            new String[]{String.valueOf(ts), String.valueOf(ts)});
        try {
            return c.moveToFirst() ? c.getLong(0) : 0;
        } finally {
            c.close();
        }
    }

    /** Starts a trip now. Any trip already running is ended first. */
    public long startTrip(String name) {
        long now = System.currentTimeMillis();
        db.execSQL("UPDATE trips SET end_ts = ? WHERE end_ts = 0", new Object[]{now});
        ContentValues v = new ContentValues();
        v.put("name", name.trim());
        v.put("start_ts", now);
        v.put("end_ts", 0);
        v.put("created_ts", now);
        return db.insert("trips", null, v);
    }

    /** A trip with fixed dates (e.g. one that already happened). Pulls in spends from that window. */
    public long addTrip(String name, long start, long end) {
        ContentValues v = new ContentValues();
        v.put("name", name.trim());
        v.put("start_ts", start);
        v.put("end_ts", end);
        v.put("created_ts", System.currentTimeMillis());
        long id = db.insert("trips", null, v);
        assignWindow(id, start, end);
        return id;
    }

    /** Puts untripped spends between start and end into this trip. Returns how many moved. */
    public int assignWindow(long tripId, long start, long end) {
        long to = end == 0 ? Long.MAX_VALUE : end;
        ContentValues v = new ContentValues();
        v.put("trip_id", tripId);
        return db.update("txns", v, "direction = 0 AND trip_id = 0 AND ts >= ? AND ts <= ?",
            new String[]{String.valueOf(start), String.valueOf(to)});
    }

    public void endTrip(long id) {
        db.execSQL("UPDATE trips SET end_ts = ? WHERE id = ?", new Object[]{System.currentTimeMillis(), id});
    }

    public void renameTrip(long id, String name) {
        ContentValues v = new ContentValues();
        v.put("name", name.trim());
        db.update("trips", v, "id = ?", args(id));
    }

    public void deleteTrip(long id) {
        db.execSQL("UPDATE txns SET trip_id = 0 WHERE trip_id = ?", new Object[]{id});
        db.delete("trips", "id = ?", args(id));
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
