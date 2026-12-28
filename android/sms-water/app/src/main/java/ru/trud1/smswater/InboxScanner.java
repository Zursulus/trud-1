package ru.trud1.smswater;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

public final class InboxScanner {
    private InboxScanner() {}

    public static class Stats { public int scanned, added, skipped; }

    /** Сканирует входящие SMS за последние days дней. Повторный скан не создаёт дублей. */
    public static Stats scan(Context c, int days) {
        Stats s = new Stats();
        long since = System.currentTimeMillis() - days * 24L * 3600L * 1000L;
        ReadingDb db = ReadingDb.get(c);
        String kw = Prefs.keywords(c);
        boolean only = Prefs.onlyReadings(c);
        try (Cursor cur = c.getContentResolver().query(Uri.parse("content://sms/inbox"),
                new String[]{"address", "date", "body"}, "date>=?", new String[]{String.valueOf(since)}, "date ASC")) {
            if (cur == null) return s;
            while (cur.moveToNext()) {
                s.scanned++;
                String addr = cur.getString(0);
                long date = cur.getLong(1);
                String body = cur.getString(2);
                if (body == null) body = "";
                if (!SmsParser.looksLikeReading(body, kw)) { s.skipped++; continue; } // строгий фильтр «только вода», отключить нельзя
                long id = db.insertIfNew(addr, date, body, SmsParser.parse(body));
                if (id > 0) s.added++;
            }
        }
        return s;
    }
}
