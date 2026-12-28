package ru.trud1.smswater;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import java.util.LinkedHashMap;
import java.util.Map;

public class SmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (parts == null || parts.length == 0) return;
        // Склейка многочастных SMS по отправителю.
        Map<String, StringBuilder> bodies = new LinkedHashMap<>();
        Map<String, Long> times = new LinkedHashMap<>();
        for (SmsMessage m : parts) {
            if (m == null) continue;
            String from = m.getDisplayOriginatingAddress();
            if (from == null) from = "";
            StringBuilder sb = bodies.get(from);
            if (sb == null) { sb = new StringBuilder(); bodies.put(from, sb); times.put(from, m.getTimestampMillis()); }
            String b = m.getDisplayMessageBody();
            if (b != null) sb.append(b);
        }
        ReadingDb db = ReadingDb.get(context);
        String kw = Prefs.keywords(context);
        boolean only = Prefs.onlyReadings(context);
        int added = 0;
        String lastBody = "";
        for (Map.Entry<String, StringBuilder> e : bodies.entrySet()) {
            String body = e.getValue().toString();
            if (!SmsParser.looksLikeReading(body, kw)) continue; // строгий фильтр «только вода», отключить нельзя
            SmsParser.Result p = SmsParser.parse(body);
            if (db.insertIfNew(e.getKey(), times.get(e.getKey()), body, p) > 0) { added++; lastBody = body; }
        }
        if (added > 0) {
            notify(context, added, lastBody);
            if (Prefs.autoSend(context)) {
                final PendingResult pr = goAsync();
                final Context app = context.getApplicationContext();
                new Thread(() -> { try { Uploader.sendUnsent(app); } finally { pr.finish(); } }).start();
            }
        }
    }

    static void notify(Context c, int added, String body) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("sms", "Новые показания из SMS", NotificationManager.IMPORTANCE_DEFAULT));
        }
        SmsParser.Result p = SmsParser.parse(body);
        String text = (p.plot.isEmpty() ? "участок ?" : p.plot) + " · " + (p.value.isEmpty() ? "показание ?" : p.value) + " · " + p.statusLabel();
        PendingIntent pi = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, "sms") : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle(added == 1 ? "Новое показание из SMS" : "Новых показаний из SMS: " + added)
                .setContentText(text)
                .setContentIntent(pi)
                .setAutoCancel(true);
        try { nm.notify((int) System.currentTimeMillis(), b.build()); } catch (SecurityException ignored) {}
    }
}
