package com.ascend.life;

import android.app.AppOpsManager;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

import androidx.core.content.ContextCompat;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name = "Monitor")
public class MonitorPlugin extends Plugin {

    private boolean hasUsage(Context c) {
        try {
            AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), c.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) { return false; }
    }

    @PluginMethod
    public void status(PluginCall call) {
        Context c = getContext();
        JSObject o = new JSObject();
        o.put("usage", hasUsage(c));
        o.put("overlay", Settings.canDrawOverlays(c));
        boolean notif = true;
        try { notif = ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).areNotificationsEnabled(); } catch (Exception ignored) {}
        o.put("notifications", notif);
        boolean batt = false;
        try { batt = ((PowerManager) c.getSystemService(Context.POWER_SERVICE)).isIgnoringBatteryOptimizations(c.getPackageName()); } catch (Exception ignored) {}
        o.put("battery", batt);
        o.put("running", MonitorService.running);
        call.resolve(o);
    }

    @PluginMethod
    public void openSettings(PluginCall call) {
        String which = call.getString("which", "app");
        Context c = getContext();
        String pkg = c.getPackageName();
        Intent i;
        if ("usage".equals(which)) {
            i = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
        } else if ("overlay".equals(which)) {
            i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + pkg));
        } else if ("battery".equals(which)) {
            i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + pkg));
        } else if ("notifications".equals(which)) {
            i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, pkg);
        } else {
            i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
            call.resolve();
        } catch (Exception e) {
            try {
                Intent f = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
                f.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(f);
                call.resolve();
            } catch (Exception e2) { call.reject("Could not open settings"); }
        }
    }

    @PluginMethod
    public void phone(PluginCall call) {
        try {
            boolean u = hasUsage(getContext());
            JSObject o = new JSObject(Stats.today(getContext(), u).toString());
            o.put("usageAllowed", u);
            call.resolve(o);
        } catch (Exception e) {
            call.reject("Could not read phone data: " + e.getMessage());
        }
    }

    /** JS sends one JSON string: messages, limits, bedtime. The service reads it from storage. */
    @PluginMethod
    public void config(PluginCall call) {
        String json = call.getString("json", "{}");
        getContext().getSharedPreferences(MonitorService.PREFS, Context.MODE_PRIVATE)
            .edit().putString("config", json).apply();
        call.resolve();
    }

    @PluginMethod
    public void startMonitor(PluginCall call) {
        try {
            Context c = getContext();
            c.getSharedPreferences(MonitorService.PREFS, Context.MODE_PRIVATE).edit().putBoolean("enabled", true).apply();
            ContextCompat.startForegroundService(c, new Intent(c, MonitorService.class));
            call.resolve();
        } catch (Exception e) { call.reject("Could not start: " + e.getMessage()); }
    }

    @PluginMethod
    public void stopMonitor(PluginCall call) {
        Context c = getContext();
        c.getSharedPreferences(MonitorService.PREFS, Context.MODE_PRIVATE).edit().putBoolean("enabled", false).apply();
        c.stopService(new Intent(c, MonitorService.class));
        call.resolve();
    }

    @PluginMethod
    public void overlay(PluginCall call) {
        if (!Settings.canDrawOverlays(getContext())) { call.reject("Overlay permission is off"); return; }
        MonitorService.showOverlay(getContext(), call.getString("text", "Hey. Ascend here."), call.getBoolean("speak", true));
        call.resolve();
    }
}
