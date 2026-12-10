package com.ascend.life;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import androidx.core.content.ContextCompat;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        boolean on = context.getSharedPreferences(MonitorService.PREFS, Context.MODE_PRIVATE).getBoolean("enabled", false);
        if (!on) return;
        try { ContextCompat.startForegroundService(context, new Intent(context, MonitorService.class)); }
        catch (Exception ignored) {}
    }
}
