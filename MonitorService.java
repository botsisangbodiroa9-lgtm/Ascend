package com.ascend.life;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;
import java.util.Random;

/**
 * Runs in the background, checks your day once a minute and, when it matters,
 * pops a message over whatever app you are in. Timing is random on purpose.
 */
public class MonitorService extends Service {
    static final String PREFS = "ascend_monitor";
    static volatile boolean running = false;
    private static final String CHANNEL = "ascend_watch";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();

    private static TextToSpeech tts;
    private static boolean ttsReady = false;
    private static String pendingSpeech = null;
    private static View overlayView = null;
    private static Runnable overlayTimeout = null;
    private static final Handler uiHandler = new Handler(Looper.getMainLooper());

    private final Runnable loop = new Runnable() {
        @Override public void run() {
            try { tick(); } catch (Exception ignored) {}
            handler.postDelayed(this, 60000);
        }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createChannel();
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, n);
        }
        running = true;
        handler.removeCallbacks(loop);
        handler.postDelayed(loop, 5000);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(loop);
        super.onDestroy();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Ascend watching", NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (launch != null) {
            b.setContentIntent(PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        }
        b.setContentTitle("Ascend is watching")
         .setContentText("Tracking your day. Tap to open.")
         .setSmallIcon(android.R.drawable.ic_menu_info_details)
         .setOngoing(true);
        return b.build();
    }

    private static String pick(JSONObject msgs, String kind, String[] fallback, Random r) {
        JSONArray arr = msgs != null ? msgs.optJSONArray(kind) : null;
        if (arr != null && arr.length() > 0) return arr.optString(r.nextInt(arr.length()), fallback[0]);
        return fallback[r.nextInt(fallback.length)];
    }

    private static final String[] D_LIMIT = {
        "Screen time is over your limit. Put the phone down. Now.",
        "That is enough scrolling. Stand up and move.",
        "You said you would be disciplined. Prove it. Phone down."
    };
    private static final String[] D_NEAR = {
        "Heads up: you are close to your screen limit for today.",
        "Almost at your screen limit. Choose wisely."
    };
    private static final String[] D_BED = {
        "It is late. Sleep is part of the plan. Go to bed.",
        "Screens off. Tomorrow's you needs this sleep.",
        "Why are you still awake? Bed. Now."
    };
    private static final String[] D_SURPRISE = {
        "Surprise quest: 10 push-ups. Right now.",
        "Pop quiz: drink a glass of water, then stand up and stretch.",
        "Quick one: write down the one thing you will finish today."
    };

    private void tick() throws Exception {
        Context c = this;
        if (!Settings.canDrawOverlays(c)) return;
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (!pm.isInteractive()) return;

        SharedPreferences sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        JSONObject cfg = new JSONObject(sp.getString("config", "{}"));
        int limit = cfg.optInt("limitMin", 240);
        int bed = cfg.optInt("bedHour", 22);
        int wake = cfg.optInt("wakeHour", 6);
        int max = cfg.optInt("maxPerDay", 8);
        boolean voice = cfg.optBoolean("voice", true);
        JSONObject msgs = cfg.optJSONObject("msgs");

        Calendar cal = Calendar.getInstance();
        String day = cal.get(Calendar.YEAR) + "-" + cal.get(Calendar.DAY_OF_YEAR);
        if (!day.equals(sp.getString("day", ""))) {
            sp.edit().putString("day", day).putInt("count", 0).putLong("last", 0).apply();
        }
        int count = sp.getInt("count", 0);
        long now = System.currentTimeMillis();
        if (count >= max) return;
        if (now - sp.getLong("last", 0) < 10 * 60000L) return;   // never closer than 10 minutes

        int hour = cal.get(Calendar.HOUR_OF_DAY);
        String kind = null;
        if (hour >= bed || hour < wake) {
            if (rnd.nextInt(6) == 0) kind = "bed";
        } else {
            JSONObject u = new JSONObject();
            try { Stats.usage(c, u); } catch (Exception ignored) {}
            int mins = u.optInt("screenMinutes", 0);
            if (mins >= limit) {
                if (rnd.nextInt(15) == 0) kind = "limit";
            } else if (mins >= limit * 0.8 && !sp.getBoolean("near_" + day, false)) {
                kind = "near";
                sp.edit().putBoolean("near_" + day, true).apply();
            }
            if (kind == null && hour >= 9 && hour < 21 && rnd.nextInt(90) == 0) kind = "surprise";
        }
        if (kind == null) return;

        String[] fb = "limit".equals(kind) ? D_LIMIT : "near".equals(kind) ? D_NEAR : "bed".equals(kind) ? D_BED : D_SURPRISE;
        showOverlay(this, pick(msgs, kind, fb, rnd), voice);
        sp.edit().putInt("count", count + 1).putLong("last", now).apply();
    }

    // ---------- overlay + voice ----------
    private static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static void showOverlay(final Context ctx, final String text, final boolean speak) {
        final Context app = ctx.getApplicationContext();
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() {
                try {
                    final WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
                    dismiss(wm);

                    LinearLayout box = new LinearLayout(app);
                    box.setOrientation(LinearLayout.VERTICAL);
                    int pad = dp(app, 22);
                    box.setPadding(pad, pad, pad, pad);
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(0xF2120F22);
                    bg.setCornerRadius(dp(app, 22));
                    bg.setStroke(dp(app, 2), 0xFFF2C75C);
                    box.setBackground(bg);

                    TextView title = new TextView(app);
                    title.setText("ASCEND");
                    title.setTextColor(0xFFF2C75C);
                    title.setTextSize(13);
                    title.setTypeface(Typeface.DEFAULT_BOLD);
                    box.addView(title);

                    TextView msg = new TextView(app);
                    msg.setText(text);
                    msg.setTextColor(0xFFF1F2FB);
                    msg.setTextSize(20);
                    msg.setTypeface(Typeface.DEFAULT_BOLD);
                    msg.setPadding(0, dp(app, 10), 0, dp(app, 16));
                    box.addView(msg);

                    Button ok = new Button(app);
                    ok.setText("OK, I'm on it");
                    ok.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) { dismiss(wm); }
                    });
                    box.addView(ok, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                    int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
                    WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, type,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                    lp.gravity = Gravity.CENTER;
                    lp.horizontalMargin = 0.05f;
                    wm.addView(box, lp);
                    overlayView = box;

                    overlayTimeout = new Runnable() { @Override public void run() { dismiss(wm); } };
                    uiHandler.postDelayed(overlayTimeout, 15000);

                    if (speak) speakText(app, text);
                } catch (Exception ignored) {}
            }
        });
    }

    private static void dismiss(WindowManager wm) {
        if (overlayTimeout != null) uiHandler.removeCallbacks(overlayTimeout);
        try { if (overlayView != null) wm.removeView(overlayView); } catch (Exception ignored) {}
        overlayView = null;
    }

    private static void speakText(Context app, String text) {
        if (tts == null) {
            pendingSpeech = text;
            tts = new TextToSpeech(app, new TextToSpeech.OnInitListener() {
                @Override public void onInit(int status) {
                    if (status == TextToSpeech.SUCCESS && tts != null) {
                        tts.setLanguage(Locale.US);
                        ttsReady = true;
                        if (pendingSpeech != null) {
                            tts.speak(pendingSpeech, TextToSpeech.QUEUE_FLUSH, null, "ascend");
                            pendingSpeech = null;
                        }
                    }
                }
            });
            return;
        }
        if (ttsReady) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ascend");
        else pendingSpeech = text;
    }
}
