package com.kharcha.app.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/** Local SQLite database. Nothing leaves the phone. */
public final class Db extends SQLiteOpenHelper {

    private static final String NAME = "kharcha.db";
    private static final int VERSION = 1;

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
        db.execSQL("CREATE TABLE tags ("
            + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
            + "name TEXT NOT NULL,"
            + "emoji TEXT,"
            + "is_default INTEGER NOT NULL DEFAULT 0,"
            + "use_count INTEGER NOT NULL DEFAULT 0,"
            + "sort INTEGER NOT NULL DEFAULT 0)");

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

        // SMS the user deleted, so inbox scans don't bring them back
        db.execSQL("CREATE TABLE deleted_sms (body TEXT NOT NULL, ts INTEGER NOT NULL)");

        seedTags(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // version 1 only for now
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
