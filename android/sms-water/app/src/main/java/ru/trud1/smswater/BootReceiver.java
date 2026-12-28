package ru.trud1.smswater;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) && Prefs.background(context)) {
            try { SmsSyncService.start(context); } catch (Exception ignored) {}
        }
    }
}
