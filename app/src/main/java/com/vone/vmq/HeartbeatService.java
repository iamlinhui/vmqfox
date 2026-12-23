package com.vone.vmq;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.text.TextUtils;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.vone.qrcode.R;

import java.io.IOException;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 独立于通知监听生命周期的常驻心跳服务。
 *
 * <p>普通后台线程在锁屏后会被休眠，Handler 也不能单独保证按时执行。前台服务配合局部
 * WakeLock 保持 CPU 调度；网络可用性仍需用户允许后台联网并加入电池优化白名单。</p>
 */
public class HeartbeatService extends Service {
    private static final String TAG = "HeartbeatService";
    private static final String CHANNEL_ID = "heartbeat_service";
    private static final int NOTIFICATION_ID = 1001;
    private static final long HEARTBEAT_INTERVAL_MILLIS = 30_000L;
    private static final long OVERLAY_REFRESH_MILLIS = 3_000L;
    private static final long HEARTBEAT_HEALTH_WINDOW_MILLIS = 75_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wakeLock;
    private Call currentCall;
    private volatile boolean running;
    private MonitorOverlay overlay;
    private long httpHeartbeatConfirmedAt = -1L;
    private String httpHeartbeatHost;
    private String httpHeartbeatKey;
    private final Runnable refreshOverlayTask = this::refreshOverlay;

    private final Runnable heartbeatRunnable = new Runnable() {
        @Override
        public void run() {
            sendHeartbeat();
        }
    };

    public static void start(Context context) {
        if (context == null) {
            return;
        }
        Context appContext = context.getApplicationContext();
        SharedPreferences preferences = appContext.getSharedPreferences("vone", MODE_PRIVATE);
        if (TextUtils.isEmpty(preferences.getString("host", ""))
                || TextUtils.isEmpty(preferences.getString("key", ""))) {
            return;
        }
        try {
            ContextCompat.startForegroundService(appContext, new Intent(appContext, HeartbeatService.class));
        } catch (RuntimeException e) {
            // 某些 ROM 会额外限制后台启动；记录后由下次打开页面或监听重连再次启动。
            Log.w(TAG, "无法启动前台心跳服务: " + e.getMessage());
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        createNotificationChannel();
        Notification notification = createNotification();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        acquireWakeLock();
        overlay = new MonitorOverlay(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!hasConfiguration()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        scheduleHeartbeat(0L);
        // START_STICKY 重建后恢复 WS 长连接与尚未 ACK 的本地队列。
        MonitorTransport.get(this).start();
        refreshOverlay();
        return START_STICKY;
    }

    private void refreshOverlay() {
        handler.removeCallbacks(refreshOverlayTask);
        if (!running || overlay == null) return;
        if (!MonitorOverlay.isEnabled(this)) {
            overlay.update(MonitorOverlay.State.INACTIVE);
            return;
        }
        SharedPreferences settings = getSharedPreferences("vone", MODE_PRIVATE);
        String host = settings.getString("host", "");
        String key = settings.getString("key", "");
        MonitorTransport transport = MonitorTransport.get(this);
        boolean connected = !transport.activeProtocol(host, key).isEmpty();
        boolean wsConfirmed = connected && transport.hasRecentHeartbeatAck(HEARTBEAT_HEALTH_WINDOW_MILLIS);
        boolean httpConfirmed = !connected && host.equals(httpHeartbeatHost) && key.equals(httpHeartbeatKey)
                && httpHeartbeatConfirmedAt >= 0L
                && android.os.SystemClock.elapsedRealtime() - httpHeartbeatConfirmedAt <= HEARTBEAT_HEALTH_WINDOW_MILLIS;
        overlay.update(overlayState(NeNotificationService2.isRunning, wsConfirmed || httpConfirmed));
        handler.postDelayed(refreshOverlayTask, OVERLAY_REFRESH_MILLIS);
    }

    static MonitorOverlay.State overlayState(boolean listenerRunning, boolean heartbeatConfirmed) {
        if (!listenerRunning) return MonitorOverlay.State.INACTIVE;
        return heartbeatConfirmed ? MonitorOverlay.State.ACTIVE : MonitorOverlay.State.WAITING;
    }

    private boolean hasConfiguration() {
        SharedPreferences preferences = getSharedPreferences("vone", MODE_PRIVATE);
        return !TextUtils.isEmpty(preferences.getString("host", ""))
                && !TextUtils.isEmpty(preferences.getString("key", ""));
    }

    private void scheduleHeartbeat(long delayMillis) {
        if (!running) {
            return;
        }
        handler.removeCallbacks(heartbeatRunnable);
        handler.postDelayed(heartbeatRunnable, delayMillis);
    }

    private void sendHeartbeat() {
        if (!running) {
            return;
        }
        // WS 心跳由长期连接负责；未连接时保留 HTTP 心跳兼容与在线状态。
        if (MonitorTransport.get(this).isConnected()) {
            scheduleHeartbeat(HEARTBEAT_INTERVAL_MILLIS);
            return;
        }
        SharedPreferences preferences = getSharedPreferences("vone", MODE_PRIVATE);
        String host = preferences.getString("host", "");
        String key = preferences.getString("key", "");
        if (TextUtils.isEmpty(host) || TextUtils.isEmpty(key)) {
            stopSelf();
            return;
        }

        String timestamp = MonitorSign.timestamp();
        String sign = MonitorSign.heartbeat(timestamp, key);
        String url = MonitorEndpoint.heartbeat(host, timestamp, sign);
        Request request = new Request.Builder().url(url).get().build();
        currentCall = Utils.getOkHttpClient().newCall(request);
        currentCall.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                Log.w(TAG, "心跳请求失败，30秒后重试: " + e.getMessage());
                finishHeartbeat(call, host, key, false);
            }

            @Override
            public void onResponse(Call call, Response response) {
                boolean accepted = false;
                try {
                    MonitorResponse result = MonitorResponse.from(response);
                    accepted = result.isSuccessful();
                    if (accepted) {
                        Log.d(TAG, "心跳成功: " + result.summary());
                    } else {
                        Log.w(TAG, "心跳未被服务端接受，30秒后重试: " + result.summary());
                    }
                } catch (Exception e) {
                    Log.w(TAG, "心跳响应解析失败，30秒后重试: " + e.getMessage());
                } finally {
                    response.close();
                    finishHeartbeat(call, host, key, accepted);
                }
            }
        });
    }

    private void finishHeartbeat(Call call, String host, String key, boolean accepted) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (!running || currentCall != call) return;
                currentCall = null;
                httpHeartbeatHost = host;
                httpHeartbeatKey = key;
                httpHeartbeatConfirmedAt = accepted ? android.os.SystemClock.elapsedRealtime() : -1L;
                scheduleHeartbeat(HEARTBEAT_INTERVAL_MILLIS);
                if (MonitorOverlay.isEnabled(HeartbeatService.this)) refreshOverlay();
            }
        });
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "心跳服务", NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            channel.setDescription("保持 V免签监控端在线");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification createNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.app_name))
                .setContentText("心跳服务运行中")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(pendingIntent)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .build();
    }

    @SuppressLint("WakelockTimeout")
    private void acquireWakeLock() {
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        if (powerManager == null) {
            return;
        }
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vmq:heartbeat");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire();
    }

    private void releaseWakeLock() {
        if (wakeLock != null) {
            try {
                if (wakeLock.isHeld()) {
                    wakeLock.release();
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "释放心跳唤醒锁失败: " + e.getMessage());
            }
            wakeLock = null;
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        if (overlay != null) overlay.close();
        if (currentCall != null) {
            currentCall.cancel();
            currentCall = null;
        }
        releaseWakeLock();
        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
