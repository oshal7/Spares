package com.kharcha.app.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/**
 * Local SQLite database. Nothing leaves the phone.
 *
 * Upgrades only ever ADD tables/columns, so data saved by older versions is kept.
 *  v1 (app 0.1): tags, trips, txns, dues, deleted_sms
 *  v2 (app 1.1): trips become groups with rules; group_members, group_addons; txns.auto_tag
 */
public final class Db extends SQLiteOpenHelper {

    private static final String NAME = "kharcha.db";
    static final int VERSION = 2;

    private static Db instance;

    public static synchronized Db get(Context ctx) {
        if (instance == null) instance = new Db(ctx.getApplicationContext());
        return instance;
    }

    private Db(Context ctx) {
        super(ctx, NAME, null, VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        createV1(db);
        upgradeToV2(db);
        seedTags(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) upgradeToV2(db);
    }

    private static void createV1(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE tags ("
            + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
            + "name TEXT NOT NULL,"
            + "emoji TEXT,"
            + "is_default INTEGER NOT NULL DEFAULT 0,"
            + "use_count INTEGER NOT NULL DEFAULT 0,"
            + "sort INTEGER NOT NULL DEFAULT 0)");

        // "trips" is the groups table (name kept so old data stays where it is)
        db.execSQL("CREATE TABLE trips ("
            + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
            + "name TEXT NOT NULL,"
            + "start_ts INTEGER NOT NULL,"
            + "end_ts INTEGER NOT NULL DEFAULT 0,"
            + "created_ts INTEGER NOT NULL)");

        db.execSQL("CREATE TABLE txns ("
            + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
            + "direction INTEGER NOT NULL,"
            + "kind INTEGER NOT NULL DEFAULT 0,"
            + "amount REAL NOT NULL,"
            + "my_share REAL NOT NULL,"
            + "merchant TEXT,"
            + "sender TEXT,"
            + "body TEXT,"
            + "ts INTEGER NOT NULL,"
            + "tag_id INTEGER NOT NULL DEFAULT 0,"
            + "trip_id INTEGER NOT NULL DEFAULT 0,"
            + "note TEXT,"
            + "source INTEGER NOT NULL DEFAULT 0,"
            + "person TEXT,"
            + "created_ts INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX idx_txns_ts ON txns(ts)");
        db.execSQL("CREATE INDEX idx_txns_trip ON txns(trip_id)");

        db.execSQL("CREATE TABLE dues ("
            + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
            + "person TEXT NOT NULL,"
            + "amount REAL NOT NULL,"
            + "direction INTEGER NOT NULL,"
            + "note TEXT,"
            + "txn_id INTEGER NOT NULL DEFAULT 0,"
            + "created_ts INTEGER NOT NULL,"
            + "settled INTEGER NOT NULL DEFAULT 0,"
            + "settled_ts INTEGER NOT NULL DEFAULT 0)");

        db.execSQL("CREATE TABLE deleted_sms (body TEXT NOT NULL, ts INTEGER NOT NULL)");
    }

    /** v1 -> v2. Runs inside the upgrade transaction: all of it applies, or none of it. */
    private static void upgradeToV2(SQLiteDatabase db) {
        // Group rules (a v1 trip = a group whose only rule is its dates)
        db.execSQL("ALTER TABLE trips ADD COLUMN use_dates INTEGER NOT NULL DEFAULT 1");
        db.execSQL("ALTER TABLE trips ADD COLUMN tag_ids TEXT");
        db.execSQL("ALTER TABLE trips ADD COLUMN merchant_kw TEXT");
        db.execSQL("ALTER TABLE trips ADD COLUMN min_amt REAL NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE trips ADD COLUMN max_amt REAL NOT NULL DEFAULT 0");

        // 1 = auto-tagged from an earlier spend at the same shop
        db.execSQL("ALTER TABLE txns ADD COLUMN auto_tag INTEGER NOT NULL DEFAULT 0");

        // Spends added to (mode 1) or removed from (mode -1) a group by hand
        db.execSQL("CREATE TABLE group_members ("
            + "group_id INTEGER NOT NULL,"
            + "txn_id INTEGER NOT NULL,"
            + "mode INTEGER NOT NULL,"
            + "PRIMARY KEY (group_id, txn_id))");

        // Extra amounts in a group that didn't come from my account (e.g. what my wife paid)
        db.execSQL("CREATE TABLE group_addons ("
            + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
            + "group_id INTEGER NOT NULL,"
            + "amount REAL NOT NULL,"
            + "note TEXT,"
            + "paid_by TEXT,"
            + "ts INTEGER NOT NULL,"
            + "created_ts INTEGER NOT NULL)");

        // Keep every v1 trip exactly as it was: its spends stay in it...
        db.execSQL("INSERT OR IGNORE INTO group_members (group_id, txn_id, mode) "
            + "SELECT trip_id, id, 1 FROM txns WHERE trip_id > 0 AND direction = 0");
        // ...and spends inside its dates that belonged elsewhere stay out of it.
        db.execSQL("INSERT OR IGNORE INTO group_members (group_id, txn_id, mode) "
            + "SELECT g.id, t.id, -1 FROM trips g JOIN txns t ON t.direction = 0 AND t.ts >= g.start_ts "
            + "AND (g.end_ts = 0 OR t.ts <= g.end_ts) AND t.trip_id != g.id");
    }

    /** Defaults modelled on what SMS expense apps ship with, plus tea and fuel for daily use. */
    private static void seedTags(SQLiteDatabase db) {
        String[][] defaults = {
            {"☕", "Tea & Snacks"},
            {"🍽️", "Food & Dining"},
            {"🛒", "Groceries"},
            {"⛽", "Fuel"},
            {"🛺", "Commute"},
            {"🛍️", "Shopping"},
            {"📱", "Bills & Recharge"},
            {"🏠", "Rent & Home"},
            {"🎬", "Entertainment"},
            {"💊", "Health"},
            {"✈️", "Travel & Stay"},
            {"📚", "Education"},
            {"💇", "Personal Care"},
            {"🎁", "Gifts"},
            {"📦", "Others"},
        };
        for (int i = 0; i < defaults.length; i++) {
            ContentValues v = new ContentValues();
            v.put("emoji", defaults[i][0]);
            v.put("name", defaults[i][1]);
            v.put("is_default", 1);
            v.put("sort", i);
            db.insert("tags", null, v);
        }
    }
}
