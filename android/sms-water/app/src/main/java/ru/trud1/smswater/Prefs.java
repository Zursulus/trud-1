package ru.trud1.smswater;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    public static final String DEFAULT_URL = "https://trud-1.ru/api/sms-water-readings";
    public static SharedPreferences p(Context c) { return c.getSharedPreferences("settings", Context.MODE_PRIVATE); }
    public static String url(Context c) { return p(c).getString("url", DEFAULT_URL); }
    public static String token(Context c) { return p(c).getString("token", ""); }
    public static boolean autoSend(Context c) { return p(c).getBoolean("auto_send", false); }
    public static boolean background(Context c) { return p(c).getBoolean("background", false); }
    public static String keywords(Context c) { return p(c).getString("keywords", ""); }
    public static boolean onlyReadings(Context c) { return p(c).getBoolean("only_readings", true); }
}
