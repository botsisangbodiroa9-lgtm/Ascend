package com.ascend.life;

import android.app.ActivityManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.BatteryManager;
import android.os.Environment;
import android.os.StatFs;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reads real phone data. Needs Usage Access for the usage parts. */
final class Stats {
    private Stats() {}

    static long startOfDay() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static JSONObject today(Context ctx, boolean withUsage) throws JSONException {
        JSONObject out = new JSONObject();
        out.put("battery", battery(ctx));
        out.put("storage", storage());
        out.put("memory", memory(ctx));
        if (withUsage) {
            usage(ctx, out);
            JSONObject s = sleep(ctx);
            if (s != null) out.put("sleep", s);
        }
        return out;
    }

    private static JSONObject battery(Context ctx) throws JSONException {
        JSONObject o = new JSONObject();
        Intent b = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            o.put("percent", scale > 0 ? Math.round(level * 100f / scale) : -1);
            o.put("charging", status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL);
        }
        return o;
    }

    private static JSONObject storage() throws JSONException {
        StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
        JSONObject o = new JSONObject();
        o.put("freeGb", round1(fs.getAvailableBytes() / 1073741824.0));
        o.put("totalGb", round1(fs.getTotalBytes() / 1073741824.0));
        return o;
    }

    private static JSONObject memory(Context ctx) throws JSONException {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        JSONObject o = new JSONObject();
        o.put("freeGb", round1(mi.availMem / 1073741824.0));
        o.put("totalGb", round1(mi.totalMem / 1073741824.0));
        return o;
    }

    private static double round1(double v) { return Math.round(v * 10.0) / 10.0; }

    private static String homePackage(PackageManager pm) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null ? ri.activityInfo.packageName : "";
        } catch (Exception e) { return ""; }
    }

    static void usage(Context ctx, JSONObject out) throws JSONException {
        UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
        long start = startOfDay();
        long now = System.currentTimeMillis();
        UsageEvents ev = usm.queryEvents(start, now);
        UsageEvents.Event e = new UsageEvents.Event();

        Map<String, Long> open = new HashMap<String, Long>();
        final Map<String, Long> total = new HashMap<String, Long>();
        long screenOn = -1;
        long screenTotal = 0;
        int unlocks = 0;

        while (ev.hasNextEvent()) {
            ev.getNextEvent(e);
            int t = e.getEventType();
            long ts = e.getTimeStamp();
            String p = e.getPackageName();
            if (t == 1) {                       // app came to foreground
                open.put(p, ts);
            } else if (t == 2) {                // app went to background
                Long s = open.remove(p);
                if (s != null) add(total, p, ts - s);
            } else if (t == 15) {               // screen on
                screenOn = ts;
            } else if (t == 16) {               // screen off
                if (screenOn >= 0) screenTotal += ts - screenOn;
                screenOn = -1;
                for (Map.Entry<String, Long> en : open.entrySet()) add(total, en.getKey(), ts - en.getValue());
                open.clear();
            } else if (t == 18) {               // unlocked
                unlocks++;
            }
        }
        if (screenOn >= 0) screenTotal += now - screenOn;
        for (Map.Entry<String, Long> en : open.entrySet()) add(total, en.getKey(), now - en.getValue());

        PackageManager pm = ctx.getPackageManager();
        String home = homePackage(pm);
        List<String> keys = new ArrayList<String>();
        for (String k : total.keySet()) {
            if (k.equals(home) || k.startsWith("com.android.systemui")) continue;
            keys.add(k);
        }
        Collections.sort(keys, new Comparator<String>() {
            @Override public int compare(String a, String b) { return Long.compare(total.get(b), total.get(a)); }
        });
        JSONArray apps = new JSONArray();
        for (int i = 0; i < keys.size() && i < 6; i++) {
            String p = keys.get(i);
            String name = p;
            try { name = pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString(); } catch (Exception ignored) {}
            JSONObject a = new JSONObject();
            a.put("name", name);
            a.put("pkg", p);
            a.put("minutes", Math.round(total.get(p) / 60000.0));
            apps.put(a);
        }
        out.put("screenMinutes", Math.round(screenTotal / 60000.0));
        out.put("unlocks", unlocks);
        out.put("apps", apps);
    }

    private static void add(Map<String, Long> m, String k, long v) {
        if (v <= 0) return;
        Long old = m.get(k);
        m.put(k, old == null ? v : old + v);
    }

    /** Best guess: the longest stretch with the screen off since 7pm yesterday (ignoring brief wake-ups). */
    static JSONObject sleep(Context ctx) throws JSONException {
        UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
        long now = System.currentTimeMillis();
        long winStart = startOfDay() - 5L * 3600000L;   // 19:00 yesterday
        UsageEvents ev = usm.queryEvents(winStart, now);
        UsageEvents.Event e = new UsageEvents.Event();

        List<long[]> sessions = new ArrayList<long[]>();
        long on = -1;
        boolean first = true;
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e);
            int t = e.getEventType();
            long ts = e.getTimeStamp();
            if (t == 15) { on = ts; first = false; }
            else if (t == 16) {
                if (on >= 0) sessions.add(new long[]{on, ts});
                else if (first) sessions.add(new long[]{winStart, ts});
                on = -1; first = false;
            }
        }
        if (on >= 0) sessions.add(new long[]{on, now});

        List<long[]> kept = new ArrayList<long[]>();
        for (long[] s : sessions) {
            if (s[1] - s[0] >= 10 * 60000L || s[1] == now) kept.add(s);
        }
        long bestStart = -1, bestEnd = -1;
        for (int i = 0; i + 1 < kept.size(); i++) {
            long gs = kept.get(i)[1], ge = kept.get(i + 1)[0];
            if (ge - gs > bestEnd - bestStart) { bestStart = gs; bestEnd = ge; }
        }
        if (bestStart < 0 || bestEnd - bestStart < 3L * 3600000L) return null;
        JSONObject o = new JSONObject();
        o.put("start", bestStart);
        o.put("end", bestEnd);
        o.put("hours", Math.round((bestEnd - bestStart) / 360000.0) / 10.0);
        return o;
    }
}
