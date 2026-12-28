package ru.trud1.smswater;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

public class ReadingDb extends SQLiteOpenHelper {
    private static ReadingDb instance;
    public static synchronized ReadingDb get(Context c) {
        if (instance == null) instance = new ReadingDb(c.getApplicationContext());
        return instance;
    }
    private ReadingDb(Context c) { super(c, "readings.db", null, 1); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE readings (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "sender TEXT NOT NULL DEFAULT ''," +
                "sms_time INTEGER NOT NULL," +
                "raw_text TEXT NOT NULL DEFAULT ''," +
                "plot TEXT NOT NULL DEFAULT ''," +
                "value TEXT NOT NULL DEFAULT ''," +
                "cold TEXT NOT NULL DEFAULT ''," +
                "hot TEXT NOT NULL DEFAULT ''," +
                "parse_status TEXT NOT NULL DEFAULT 'check'," +
                "reasons TEXT NOT NULL DEFAULT ''," +
                "sync_status TEXT NOT NULL DEFAULT 'pending'," +
                "sync_message TEXT NOT NULL DEFAULT ''," +
                "edited INTEGER NOT NULL DEFAULT 0," +
                "UNIQUE(sender, sms_time, raw_text))");
    }
    @Override public void onUpgrade(SQLiteDatabase db, int o, int n) {}

    /** @return id новой записи или -1, если такой SMS уже есть (дедупликация). */
    public synchronized long insertIfNew(String sender, long time, String raw, SmsParser.Result p) {
        ContentValues v = new ContentValues();
        v.put("sender", sender == null ? "" : sender);
        v.put("sms_time", time);
        v.put("raw_text", raw == null ? "" : raw);
        v.put("plot", p.plot);
        v.put("value", p.value);
        v.put("cold", p.cold);
        v.put("hot", p.hot);
        v.put("parse_status", p.status);
        v.put("reasons", join(p.reasons));
        // Одна и та же SMS может прийти с разным временем: при приёме — время SMS-центра,
        // при сканировании входящих — время телефона. Поэтому дублем считаем и совпадение
        // отправителя + текста в пределах 15 минут.
        String key = SmsParser.phoneKey(sender);
        try (Cursor c = getReadableDatabase().query("readings", new String[]{"sender", "sms_time"},
                "raw_text=?", new String[]{raw == null ? "" : raw}, null, null, null)) {
            while (c.moveToNext()) {
                String s2 = c.getString(0);
                boolean sameSender = key.equals(SmsParser.phoneKey(s2)) || (sender != null && sender.equals(s2));
                if (sameSender && Math.abs(c.getLong(1) - time) <= 15 * 60 * 1000L) return -1;
            }
        }
        return getWritableDatabase().insertWithOnConflict("readings", null, v, SQLiteDatabase.CONFLICT_IGNORE);
    }

    static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) { if (sb.length() > 0) sb.append("; "); sb.append(s); }
        return sb.toString();
    }

    private Reading from(Cursor c) {
        Reading r = new Reading();
        r.id = c.getLong(c.getColumnIndexOrThrow("id"));
        r.sender = c.getString(c.getColumnIndexOrThrow("sender"));
        r.smsTime = c.getLong(c.getColumnIndexOrThrow("sms_time"));
        r.rawText = c.getString(c.getColumnIndexOrThrow("raw_text"));
        r.plot = c.getString(c.getColumnIndexOrThrow("plot"));
        r.value = c.getString(c.getColumnIndexOrThrow("value"));
        r.cold = c.getString(c.getColumnIndexOrThrow("cold"));
        r.hot = c.getString(c.getColumnIndexOrThrow("hot"));
        r.parseStatus = c.getString(c.getColumnIndexOrThrow("parse_status"));
        r.reasons = c.getString(c.getColumnIndexOrThrow("reasons"));
        r.syncStatus = c.getString(c.getColumnIndexOrThrow("sync_status"));
        r.syncMessage = c.getString(c.getColumnIndexOrThrow("sync_message"));
        r.edited = c.getInt(c.getColumnIndexOrThrow("edited")) != 0;
        return r;
    }

    public synchronized List<Reading> all() {
        List<Reading> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("readings", null, null, null, null, null, "sms_time DESC, id DESC")) {
            while (c.moveToNext()) out.add(from(c));
        }
        return out;
    }

    public synchronized List<Reading> unsent() {
        List<Reading> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("readings", null, "sync_status<>?", new String[]{Reading.SYNC_SENT}, null, null, "sms_time ASC")) {
            while (c.moveToNext()) out.add(from(c));
        }
        return out;
    }

    public synchronized void updateManual(long id, String plot, String value, String cold, String hot) {
        ContentValues v = new ContentValues();
        v.put("plot", plot); v.put("value", value); v.put("cold", cold); v.put("hot", hot);
        boolean ok = !plot.trim().isEmpty() && !value.trim().isEmpty();
        v.put("parse_status", ok ? SmsParser.STATUS_OK : SmsParser.STATUS_CHECK);
        v.put("reasons", ok ? "Исправлено вручную" : "Заполните участок и показание");
        v.put("edited", 1);
        v.put("sync_status", Reading.SYNC_PENDING);
        getWritableDatabase().update("readings", v, "id=?", new String[]{String.valueOf(id)});
    }

    public synchronized void setSync(long id, String status, String msg) {
        ContentValues v = new ContentValues();
        v.put("sync_status", status);
        v.put("sync_message", msg == null ? "" : msg);
        getWritableDatabase().update("readings", v, "id=?", new String[]{String.valueOf(id)});
    }

    public synchronized void delete(long id) {
        getWritableDatabase().delete("readings", "id=?", new String[]{String.valueOf(id)});
    }
}
