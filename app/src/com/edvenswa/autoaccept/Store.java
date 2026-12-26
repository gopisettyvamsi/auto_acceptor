package com.edvenswa.autoaccept;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Every ride offer the driver saw, accepted or not, kept on the phone for the forecasts and "what if" tests.
 * Rides, expenses and settings stay where they were (SharedPreferences); only this new, larger log lives in SQLite.
 * Writes run on one background thread and never throw, so a database problem can never get in the way of accepting a ride.
 */
final class Store extends SQLiteOpenHelper {
    static final int VERSION = 1;
    static final int KEEP = 20000;
    private static Store inst;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    static synchronized Store get(Context c) {
        if (inst == null) inst = new Store(c.getApplicationContext());
        return inst;
    }

    private Store(Context c) { super(c, "vamsify.db", null, VERSION); }

    // Migrations: one case per version, in order. Never edit an old case, add a new one and raise VERSION.
    @Override public void onCreate(SQLiteDatabase db) { migrate(db, 0, VERSION); }
    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) { migrate(db, from, to); }

    private static void migrate(SQLiteDatabase db, int from, int to) {
        for (int v = from + 1; v <= to; v++) {
            switch (v) {
                case 1:
                    db.execSQL("CREATE TABLE offers(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, app TEXT, k TEXT, fare REAL NOT NULL,"
                        + " pickup REAL, drop_km REAL, mins INTEGER, type TEXT, reason TEXT, accepted INTEGER NOT NULL DEFAULT 0)");
                    db.execSQL("CREATE INDEX offers_ts ON offers(ts)");
                    db.execSQL("CREATE INDEX offers_k ON offers(k)");
                    break;
                default: break;
            }
        }
    }

    /** Saves one offer. key is the card's fare|pickup|drop. */
    void log(final long ts, final String app, final String key, final double fare, final Double pickup, final Double drop,
             final int mins, final String type, final String reason) {
        IO.execute(() -> {
            try {
                SQLiteDatabase db = getWritableDatabase();
                ContentValues v = new ContentValues();
                v.put("ts", ts); v.put("app", app); v.put("k", key); v.put("fare", fare);
                if (pickup != null) v.put("pickup", pickup);
                if (drop != null) v.put("drop_km", drop);
                v.put("mins", mins); v.put("type", type);
                if (reason != null) v.put("reason", reason);
                long id = db.insert("offers", null, v);
                if (id > 0 && id % 500 == 0) db.execSQL("DELETE FROM offers WHERE id <= ?", new Object[]{id - KEEP});
            } catch (Exception e) { /* the log is optional */ }
        });
    }

    /** Marks the newest offer with this key as accepted. */
    void markAccepted(final String key) {
        IO.execute(() -> {
            try {
                getWritableDatabase().execSQL("UPDATE offers SET accepted = 1 WHERE id = (SELECT id FROM offers WHERE k = ? ORDER BY ts DESC LIMIT 1)", new Object[]{key});
            } catch (Exception e) { /* the log is optional */ }
        });
    }

    /** The newest offers first. Call from a background thread. */
    List<Intel.Offer> recent(int limit) {
        List<Intel.Offer> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT ts, fare, pickup, drop_km, mins, type, reason, accepted FROM offers ORDER BY ts DESC LIMIT ?",
                new String[]{String.valueOf(limit)})) {
            while (c.moveToNext())
                out.add(new Intel.Offer(c.getLong(0), c.getDouble(1), c.isNull(2) ? null : c.getDouble(2), c.isNull(3) ? null : c.getDouble(3),
                    c.isNull(4) ? -1 : c.getInt(4), c.getString(5) == null ? "Bike" : c.getString(5), c.getString(6), c.getInt(7) == 1));
        } catch (Exception e) { /* empty list: the screens say "not enough data" */ }
        return out;
    }

    void clear() { IO.execute(() -> { try { getWritableDatabase().execSQL("DELETE FROM offers"); } catch (Exception e) { /* nothing to clear */ } }); }
}
