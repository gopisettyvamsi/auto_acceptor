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
    static final int VERSION = 2;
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
                case 2: // per-app, per-day time, distance and fuel (existing tables and rows are untouched)
                    db.execSQL("CREATE TABLE IF NOT EXISTS app_day(day TEXT NOT NULL, app TEXT NOT NULL, online_ms INTEGER NOT NULL DEFAULT 0,"
                        + " trip_ms INTEGER NOT NULL DEFAULT 0, trip_est_ms INTEGER NOT NULL DEFAULT 0, km REAL NOT NULL DEFAULT 0,"
                        + " gps_km REAL NOT NULL DEFAULT 0, rides INTEGER NOT NULL DEFAULT 0, earned REAL NOT NULL DEFAULT 0,"
                        + " fuel_l REAL NOT NULL DEFAULT 0, fuel_cost REAL NOT NULL DEFAULT 0, km_source TEXT NOT NULL DEFAULT 'none',"
                        + " PRIMARY KEY(day, app))");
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
            } catch (Exception e) { Diag.err("db:the-log-is-optional", e); }
        });
    }

    /** Marks the newest offer with this key as accepted. */
    void markAccepted(final String key) {
        IO.execute(() -> {
            try {
                getWritableDatabase().execSQL("UPDATE offers SET accepted = 1 WHERE id = (SELECT id FROM offers WHERE k = ? ORDER BY ts DESC LIMIT 1)", new Object[]{key});
            } catch (Exception e) { Diag.err("db:the-log-is-optional", e); }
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
        } catch (Exception e) { Diag.err("db:empty-list-the-screens-s", e); }
        return out;
    }

    void clear() { IO.execute(() -> { try { getWritableDatabase().execSQL("DELETE FROM offers"); } catch (Exception e) { Diag.err("db:nothing-to-clear", e); } }); }

    // ---------- per app, per day (see AppDay) ----------
    private static void ensureRow(SQLiteDatabase db, String day, String app) {
        db.execSQL("INSERT OR IGNORE INTO app_day(day, app) VALUES(?, ?)", new Object[]{day, app});
    }

    /** Adds closed time pieces (already split at midnight by AppDay.pieces) to the day totals. */
    void addPieces(final List<AppDay.Piece> ps) {
        if (ps.isEmpty()) return;
        IO.execute(() -> {
            try {
                SQLiteDatabase db = getWritableDatabase();
                db.beginTransaction();
                try {
                    for (AppDay.Piece p : ps) {
                        ensureRow(db, p.day, p.pkg);
                        db.execSQL("UPDATE app_day SET " + (p.trip ? "trip_ms" : "online_ms") + " = " + (p.trip ? "trip_ms" : "online_ms") + " + ? WHERE day = ? AND app = ?",
                            new Object[]{p.ms, p.day, p.pkg});
                    }
                    db.setTransactionSuccessful();
                } finally { db.endTransaction(); }
            } catch (Exception e) { Diag.err("db:app-day-is-optional", e); }
        });
    }

    /** Adds location distance (km) gathered while a session was active. */
    void addGps(final String day, final String app, final double km) {
        if (km <= 0) return;
        IO.execute(() -> {
            try {
                SQLiteDatabase db = getWritableDatabase();
                ensureRow(db, day, app);
                db.execSQL("UPDATE app_day SET gps_km = gps_km + ? WHERE day = ? AND app = ?", new Object[]{km, day, app});
            } catch (Exception e) { Diag.err("db:app-day-is-optional", e); }
        });
    }

    /**
     * Recomputes rides, earnings, km, fuel and km source for one app on one day from the accepted offers between from (inclusive) and to (exclusive).
     * Safe to call as often as wanted (after an accept, when a session closes, when the Timetable opens).
     */
    void refreshDay(final String day, final String app, final long from, final long to, final AppDay.Mileage m, final double price, final String defType) {
        IO.execute(() -> {
            try {
                SQLiteDatabase db = getWritableDatabase();
                ensureRow(db, day, app);
                AppDay.Row r = new AppDay.Row(day, app);
                try (Cursor c = db.rawQuery("SELECT gps_km FROM app_day WHERE day = ? AND app = ?", new String[]{day, app})) { if (c.moveToFirst()) r.gpsKm = c.getDouble(0); }
                List<AppDay.RideIn> rides = new ArrayList<>();
                try (Cursor c = db.rawQuery("SELECT fare, pickup, drop_km, mins, type FROM offers WHERE accepted = 1 AND app = ? AND ts >= ? AND ts < ?",
                        new String[]{app, String.valueOf(from), String.valueOf(to)})) {
                    while (c.moveToNext())
                        rides.add(new AppDay.RideIn((c.isNull(1) ? 0 : c.getDouble(1)) + (c.isNull(2) ? 0 : c.getDouble(2)), c.getDouble(0),
                            c.isNull(3) ? -1 : c.getInt(3), c.getString(4) == null ? defType : c.getString(4)));
                }
                AppDay.finish(r, rides, m, price, defType);
                db.execSQL("UPDATE app_day SET km = ?, rides = ?, earned = ?, fuel_l = ?, fuel_cost = ?, km_source = ?, trip_est_ms = ? WHERE day = ? AND app = ?",
                    new Object[]{r.km, r.rides, r.earned, r.fuelL, r.fuelCost, r.kmSource, r.tripEstMs, day, app});
            } catch (Exception e) { Diag.err("db:app-day-is-optional", e); }
        });
    }

    /** Rows for days on or after fromDay ("yyyy-MM-dd"), for AppDay.cards. Call from a background thread. */
    List<AppDay.Row> appDays(String fromDay) {
        List<AppDay.Row> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT day, app, online_ms, trip_ms, trip_est_ms, km, gps_km, rides, earned, fuel_l, fuel_cost, km_source"
                + " FROM app_day WHERE day >= ? ORDER BY day DESC, app", new String[]{fromDay})) {
            while (c.moveToNext()) {
                AppDay.Row r = new AppDay.Row(c.getString(0), c.getString(1));
                r.onlineMs = c.getLong(2); r.tripMs = c.getLong(3); r.tripEstMs = c.getLong(4); r.km = c.getDouble(5); r.gpsKm = c.getDouble(6);
                r.rides = c.getInt(7); r.earned = c.getDouble(8); r.fuelL = c.getDouble(9); r.fuelCost = c.getDouble(10); r.kmSource = c.getString(11);
                out.add(r);
            }
        } catch (Exception e) { Diag.err("db:empty-list-the-screens-s", e); }
        return out;
    }
}
