package com.example.batterybridge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 前台服务：定时读取电池状态并 POST 给本机的 AstrBot 电量插件。
 * 目标地址和间隔都是常量的，改完重新编译即可。
 */
public class BatteryService extends Service {

    private static final String TAG = "BatteryBridge";
    private static final String CHANNEL_ID = "battery_bridge";
    private static final int NOTIFICATION_ID = 1001;

    /** 推送间隔（秒） */
    private static final long INTERVAL_SECONDS = 120L;
    /** 接收端地址：AstrBot 电量插件的 Termux 接收端 */
    private static final String ENDPOINT = "http://127.0.0.1:8765/battery";

    private ScheduledExecutorService executor;
    private PowerManager.WakeLock wakeLock;
    private String lastSummary = "尚未发送";

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        startForeground(NOTIFICATION_ID, buildNotification("正在启动…"));

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BatteryBridge::sender");
            wakeLock.setReferenceCounted(false);
        }

        executor = Executors.newSingleThreadScheduledExecutor();
        executor.scheduleWithFixedDelay(this::tick, 0, INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    private void tick() {
        if (wakeLock != null && !wakeLock.isHeld()) {
            wakeLock.acquire(30_000L);
        }
        try {
            JSONObject payload = readBattery();
            boolean ok = post(payload.toString());
            lastSummary = (ok ? "✅ " : "❌ ") + payload.optInt("percentage") + "% · " + payload.optString("status");
            Log.i(TAG, (ok ? "推送成功 " : "推送失败 ") + payload);
        } catch (Exception e) {
            lastSummary = "❌ 异常：" + e.getClass().getSimpleName();
            Log.w(TAG, "读取或推送失败", e);
        } finally {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(NOTIFICATION_ID, buildNotification(lastSummary));
            }
        }
    }

    private JSONObject readBattery() throws Exception {
        Intent sticky = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        JSONObject o = new JSONObject();
        if (sticky == null) {
            return o;
        }

        int level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int percent = scale > 0 ? Math.round(level * 100f / scale) : level;

        o.put("present", true);
        o.put("percentage", percent);
        o.put("level", level);
        o.put("scale", scale);
        o.put("status", mapStatus(sticky.getIntExtra(BatteryManager.EXTRA_STATUS, -1)));
        o.put("health", mapHealth(sticky.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)));
        o.put("plugged", mapPlugged(sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)));

        int tempTenths = sticky.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
        if (tempTenths != Integer.MIN_VALUE) {
            o.put("temperature", Math.round(tempTenths / 10.0 * 10) / 10.0);
        }

        int voltage = sticky.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
        if (voltage > 0) {
            o.put("voltage", voltage);
        }

        String tech = sticky.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY);
        if (tech != null && !tech.isEmpty()) {
            o.put("technology", tech);
        }

        BatteryManager bm = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);
        if (bm != null) {
            int current = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
            if (current != Integer.MIN_VALUE) {
                o.put("current", current);
            }
            int counter = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
            if (counter != Integer.MIN_VALUE && counter > 0) {
                o.put("charge_counter", counter);
            }
        }
        return o;
    }

    private boolean post(String body) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(ENDPOINT);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
            }
            int code = conn.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            Log.w(TAG, "POST 失败：" + e.getMessage());
            return false;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String mapStatus(int v) {
        switch (v) {
            case BatteryManager.BATTERY_STATUS_CHARGING: return "CHARGING";
            case BatteryManager.BATTERY_STATUS_DISCHARGING: return "DISCHARGING";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: return "NOT_CHARGING";
            case BatteryManager.BATTERY_STATUS_FULL: return "FULL";
            default: return "UNKNOWN";
        }
    }

    private static String mapHealth(int v) {
        switch (v) {
            case BatteryManager.BATTERY_HEALTH_GOOD: return "GOOD";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: return "OVERHEAT";
            case BatteryManager.BATTERY_HEALTH_DEAD: return "DEAD";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: return "OVER_VOLTAGE";
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: return "UNSPECIFIED_FAILURE";
            case BatteryManager.BATTERY_HEALTH_COLD: return "COLD";
            default: return "UNKNOWN";
        }
    }

    private static String mapPlugged(int v) {
        if (v == 0) return "UNPLUGGED";
        if ((v & BatteryManager.BATTERY_PLUGGED_AC) != 0) return "AC";
        if ((v & BatteryManager.BATTERY_PLUGGED_USB) != 0) return "USB";
        if ((v & BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0) return "WIRELESS";
        return "UNPLUGGED";
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "电量推送", NotificationManager.IMPORTANCE_MIN);
        channel.setDescription("定时把电量发送给 AstrBot");
        nm.createNotificationChannel(channel);
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, open,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                        ? PendingIntent.FLAG_IMMUTABLE : 0);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        return builder
                .setContentTitle("电量桥")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setOngoing(true)
                .setContentIntent(pi)
                .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
