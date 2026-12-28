package ru.trud1.smswater;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    public static final String DEFAULT_URL = "https://trud-1.ru/work/api/sms-water-readings";
    public static SharedPreferences p(Context c) { return c.getSharedPreferences("settings", Context.MODE_PRIVATE); }
    public static String url(Context c) { String u = p(c).getString("url", DEFAULT_URL); if (u != null && u.trim().equals("https://trud-1.ru/api/sms-water-readings")) return DEFAULT_URL; return u; }
    public static String token(Context c) { String t = p(c).getString("token", ""); return t == null || t.trim().isEmpty() ? BuildConfig.DEFAULT_API_KEY : t; }
    public static boolean autoSend(Context c) { return p(c).getBoolean("auto_send", false); }
    public static boolean background(Context c) { return p(c).getBoolean("background", false); }
    public static String keywords(Context c) { return p(c).getString("keywords", ""); }
    public static boolean onlyReadings(Context c) { return p(c).getBoolean("only_readings", true); }
}
