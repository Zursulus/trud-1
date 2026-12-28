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
import java.util.ArrayList;
import java.util.List;

/** Работа с тестовой таблицей показаний на trud-1.ru: список за месяц, правка, удаление, CSV. */
public final class ServerApi {
    private ServerApi() {}

    public static class ServerReading {
        public long id;
        public long smsTime;
        public String smsTimeMsk = "";
        public String sender = "";
        public String plot = "";
        public String plotHint = "";
        public String value = "";
        public String cold = "";
        public String hot = "";
        public String parseStatus = "check";
        public String rawText = "";
        public String note = "";
    }

    public static class MonthData {
        public boolean ok;
        public String message = "";
        public String month = "";
        public int total, okCount, needsCheck;
        public final List<String> months = new ArrayList<>();
        public final List<ServerReading> readings = new ArrayList<>();
    }

    public static class Resp { int code; byte[] body; String error; }

    static String base(Context c) {
        String u = Prefs.url(c).trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    static Resp request(Context c, String method, String url, byte[] body) {
        Resp r = new Resp();
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            // HttpURLConnection не знает PATCH: шлём POST на запасной адрес /update.
            conn.setRequestMethod(method);
            String key = Prefs.token(c).trim();
            if (!key.isEmpty()) {
                conn.setRequestProperty("X-Api-Key", key);
                conn.setRequestProperty("Authorization", "Bearer " + key);
            }
            conn.setRequestProperty("Accept", "application/json, text/csv");
            if (body != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream os = conn.getOutputStream()) { os.write(body); }
            }
            r.code = conn.getResponseCode();
            InputStream in = r.code < 400 ? conn.getInputStream() : conn.getErrorStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            if (in != null) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                in.close();
            }
            r.body = bos.toByteArray();
        } catch (Exception e) {
            r.code = -1;
            r.error = "Нет связи с сайтом (" + e.getClass().getSimpleName() + ")";
        } finally {
            if (conn != null) conn.disconnect();
        }
        return r;
    }

    static String explain(Resp r) {
        if (r.code == -1) return r.error;
        if (r.code == 401 || r.code == 403) return "Сайт не принял ключ доступа. Проверьте ключ в Настройках.";
        if (r.code == 404) return "Запись или адрес не найдены (HTTP 404)";
        return "Ошибка сервера HTTP " + r.code;
    }

    public static MonthData loadMonth(Context c, String month) {
        MonthData d = new MonthData();
        d.month = month;
        Resp r = request(c, "GET", base(c) + "?month=" + month, null);
        if (r.code != 200) { d.message = explain(r); return d; }
        try {
            JSONObject o = new JSONObject(new String(r.body, StandardCharsets.UTF_8));
            d.month = o.optString("month", month);
            JSONArray ms = o.optJSONArray("months");
            if (ms != null) for (int i = 0; i < ms.length(); i++) d.months.add(ms.getString(i));
            JSONObject s = o.optJSONObject("summary");
            if (s != null) { d.total = s.optInt("total"); d.okCount = s.optInt("ok"); d.needsCheck = s.optInt("needs_check"); }
            JSONArray arr = o.optJSONArray("readings");
            if (arr != null) for (int i = 0; i < arr.length(); i++) {
                JSONObject x = arr.getJSONObject(i);
                ServerReading sr = new ServerReading();
                sr.id = x.optLong("id");
                sr.smsTime = x.optLong("sms_time");
                sr.smsTimeMsk = x.optString("sms_time_msk", "");
                sr.sender = x.optString("sender", "");
                sr.plot = x.optString("plot", "");
                sr.plotHint = x.optString("plot_hint", "");
                sr.value = x.optString("value", "");
                sr.cold = x.optString("cold", "");
                sr.hot = x.optString("hot", "");
                sr.parseStatus = x.optString("parse_status", "check");
                sr.rawText = x.optString("raw_text", "");
                sr.note = x.optString("note", "");
                d.readings.add(sr);
            }
            d.ok = true;
        } catch (Exception e) {
            d.message = "Непонятный ответ сайта";
        }
        return d;
    }

    public static String update(Context c, long id, String plot, String value, String cold, String hot, String status, String note) {
        try {
            JSONObject o = new JSONObject();
            o.put("plot", plot); o.put("value", value); o.put("cold", cold); o.put("hot", hot);
            o.put("parse_status", status); o.put("note", note);
            Resp r = request(c, "POST", base(c) + "/" + id + "/update", o.toString().getBytes(StandardCharsets.UTF_8));
            return r.code == 200 ? null : explain(r);
        } catch (Exception e) { return "Ошибка: " + e.getMessage(); }
    }

    public static String delete(Context c, long id) {
        Resp r = request(c, "DELETE", base(c) + "/" + id, null);
        if (r.code == 200) return null;
        // запасной путь, если DELETE где-то режется
        Resp r2 = request(c, "POST", base(c) + "/" + id + "/delete", "{}".getBytes(StandardCharsets.UTF_8));
        return r2.code == 200 ? null : explain(r);
    }

    public static class Csv { public byte[] data; public String error; }

    public static Csv downloadCsv(Context c, String month) {
        Csv out = new Csv();
        Resp r = request(c, "GET", base(c) + "/export.csv?month=" + month, null);
        if (r.code == 200) out.data = r.body; else out.error = explain(r);
        return out;
    }
}
