package ru.trud1.smswater;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Отправка показаний на trud-1.ru пачкой JSON с Bearer-токеном. */
public final class Uploader {
    private Uploader() {}

    public static JSONObject toJson(Reading r) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US);
        f.setTimeZone(TimeZone.getDefault());
        JSONObject o = new JSONObject();
        o.put("client_id", r.id);
        o.put("sender", r.sender);
        o.put("received_at", f.format(new Date(r.smsTime)));
        o.put("sms_timestamp_ms", r.smsTime);
        o.put("plot", r.plot);
        o.put("value", r.value);
        if (!r.cold.isEmpty()) o.put("cold", r.cold);
        if (!r.hot.isEmpty()) o.put("hot", r.hot);
        o.put("parse_status", r.parseStatus);
        o.put("edited", r.edited);
        o.put("raw_text", r.rawText);
        return o;
    }

    public static class Outcome { public boolean ok; public String message = ""; public int sent; }

    /** Отправляет все неотправленные. Повтор при ошибке — просто нажать ещё раз. */
    public static Outcome sendUnsent(Context c) {
        Outcome out = new Outcome();
        ReadingDb db = ReadingDb.get(c);
        List<Reading> list = db.unsent();
        if (list.isEmpty()) { out.ok = true; out.message = "Нет новых показаний для отправки"; return out; }
        String url = Prefs.url(c).trim();
        if (url.isEmpty()) { out.message = "Не указан адрес сервера"; return out; }
        HttpURLConnection conn = null;
        try {
            JSONArray arr = new JSONArray();
            for (Reading r : list) arr.put(toJson(r));
            JSONObject body = new JSONObject();
            body.put("source", "android-sms");
            body.put("readings", arr);
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);

            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "application/json");
            String token = Prefs.token(c).trim();
            if (!token.isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + token);
            if (!token.isEmpty()) conn.setRequestProperty("X-Api-Key", token);
            try (OutputStream os = conn.getOutputStream()) { os.write(data); }
            int code = conn.getResponseCode();
            String resp = read(code < 400 ? conn.getInputStream() : conn.getErrorStream());
            if (code >= 200 && code < 300) {
                for (Reading r : list) db.setSync(r.id, Reading.SYNC_SENT, "HTTP " + code);
                out.ok = true; out.sent = list.size();
                out.message = "Отправлено: " + list.size();
            } else {
                String msg = code == 404 ? "HTTP 404: адрес приёма на сайте не найден" : "HTTP " + code + " " + trim(resp);
                for (Reading r : list) db.setSync(r.id, Reading.SYNC_ERROR, msg);
                out.message = msg;
            }
        } catch (Exception e) {
            String msg = "Нет связи: " + e.getClass().getSimpleName();
            for (Reading r : list) db.setSync(r.id, Reading.SYNC_ERROR, msg);
            out.message = msg;
        } finally {
            if (conn != null) conn.disconnect();
        }
        return out;
    }

    private static String trim(String s) { s = s == null ? "" : s.replaceAll("\\s+", " ").trim(); return s.length() > 120 ? s.substring(0, 120) : s; }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0 && bos.size() < 65536) bos.write(buf, 0, n);
        in.close();
        return bos.toString("UTF-8");
    }
}
