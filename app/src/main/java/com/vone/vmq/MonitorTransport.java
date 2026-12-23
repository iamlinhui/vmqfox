package com.vone.vmq;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * Serializes outbox delivery. WS is preferred, HTTP handles disconnect and missing ACK.
 */
final class MonitorTransport {
    private static final String TAG = "MonitorTransport";
    private static final long ACK_TIMEOUT_MS = 8_000L;
    private static final long RETRY_MS = 10_000L;
    private static final long HEART_INTERVAL_MS = 30_000L;
    private static final long LOG_INTERVAL_MS = 60_000L;
    private static final long HEART_LOG_INTERVAL_MS = 300_000L;
    private static MonitorTransport instance;

    static synchronized MonitorTransport get(Context context) {
        if (instance == null) instance = new MonitorTransport(context.getApplicationContext());
        return instance;
    }

    private final Context context;
    private final PendingPushes outbox;
    private final MonitorDiagnostics diagnostics = new MonitorDiagnostics();
    private final Handler handler = new Handler(Looper.getMainLooper());
    // Do not inherit HTTP's 60-second call deadline: a WS connection must stay open.
    private final OkHttpClient wsClient = Utils.getOkHttpClient().newBuilder().callTimeout(0, TimeUnit.MILLISECONDS).pingInterval(25, TimeUnit.SECONDS).build();
    private WebSocket socket;
    private volatile boolean connected;
    private boolean connecting;
    private boolean started;
    private int reconnectAttempts;
    private PendingPushes.Item sending;
    private String requestId;
    private boolean httpInFlight;
    private Call httpCall;
    private long nextAttempt;
    private String heartId;
    private Runnable heartTimeout;
    private String connectedHost;
    private String connectedKey;
    private boolean socketUsesTls;
    private long lastHeartbeatAckMillis;
    private long lastHeartbeatAckElapsed = -1L;

    private MonitorTransport(Context context) {
        this.context = context;
        this.outbox = new PendingPushes(context);
    }

    void start() {
        handler.post(() -> {
            if (!started) {
                started = true;
                connect();
            } else if (socket != null && (!config()[0].equals(connectedHost) || !config()[1].equals(connectedKey))) {
                socket.cancel();
                disconnected(socket, "配置变更");
                connect();
            }
            drain();
        });
    }

    boolean isConnected() {
        return connected;
    }

    // Dashboard reads this on the same main looper as the WebSocket callbacks.
    String activeProtocol(String host, String key) {
        if (!connected || !host.equals(connectedHost) || !key.equals(connectedKey)) return "";
        return socketUsesTls ? "WSS" : "WS";
    }

    long lastHeartbeatAckMillis() {
        return connected ? lastHeartbeatAckMillis : 0L;
    }

    boolean hasRecentHeartbeatAck(long maxAgeMillis) {
        return connected && lastHeartbeatAckElapsed >= 0L
                && SystemClock.elapsedRealtime() - lastHeartbeatAckElapsed <= maxAgeMillis;
    }

    void enqueue(String type, String price, String notificationFingerprint) {
        if (outbox.add(type, price, notificationFingerprint)) start();
    }

    private String[] config() {
        SharedPreferences prefs = context.getSharedPreferences("vone", Context.MODE_PRIVATE);
        return new String[]{prefs.getString("host", ""), prefs.getString("key", "")};
    }

    private void connect() {
        if (!started || connecting || connected) return;
        String[] config = config();
        String endpoint = MonitorEndpoint.websocket(config[0]);
        if (endpoint.isEmpty() || config[1].isEmpty()) return;
        String scheme = MonitorDiagnostics.scheme(endpoint);
        if (diagnostics.allowScheme(scheme, SystemClock.elapsedRealtime(), LOG_INTERVAL_MS)) {
            Log.i(TAG, "尝试连接 WS（" + scheme + "）");
        }
        connecting = true;
        connectedHost = config[0];
        connectedKey = config[1];
        try {
            final WebSocket candidate = wsClient.newWebSocket(new Request.Builder().url(endpoint).build(), new WebSocketListener() {
                @Override
                public void onOpen(WebSocket webSocket, Response response) {
                    handler.post(() -> {
                        if (!started || socket != webSocket) return;
                        connecting = false;
                        socketUsesTls = response.handshake() != null;
                        lastHeartbeatAckMillis = 0L;
                        lastHeartbeatAckElapsed = -1L;
                        connected = true;
                        reconnectAttempts = 0;
                        logInfo(MonitorDiagnostics.OPEN, LOG_INTERVAL_MS, "WS 已连接");
                        heartbeat();
                        if (sending != null && !httpInFlight) sendWs();
                        else drain();
                    });
                }

                @Override
                public void onMessage(WebSocket webSocket, String text) {
                    handler.post(() -> acknowledge(webSocket, text));
                }

                @Override
                public void onClosed(WebSocket webSocket, int code, String reason) {
                    // The server-supplied reason may include secrets; retain only the numeric code.
                    handler.post(() -> disconnected(webSocket, "远端关闭（code=" + code + "）"));
                }

                @Override
                public void onFailure(WebSocket webSocket, Throwable failure, Response response) {
                    String cause = MonitorDiagnostics.failure(failure, response);
                    handler.post(() -> disconnected(webSocket, cause));
                }
            });
            socket = candidate;
        } catch (RuntimeException e) {
            connecting = false;
            logWarn(MonitorDiagnostics.DISCONNECT, LOG_INTERVAL_MS, "WS 建连失败：" + MonitorDiagnostics.failure(e, null));
            scheduleReconnect();
        }
    }

    private void disconnected(WebSocket candidate, String cause) {
        if (candidate != socket) return;
        logWarn(MonitorDiagnostics.DISCONNECT, LOG_INTERVAL_MS, "WS 已断开：" + cause);
        socket = null;
        connected = false;
        connecting = false;
        handler.removeCallbacks(heartbeatTask);
        if (heartTimeout != null) handler.removeCallbacks(heartTimeout);
        heartId = null;
        handler.removeCallbacks(ackTimeout);
        requestId = null;
        if (sending != null && !httpInFlight) fallback();
        scheduleReconnect();
    }

    private void scheduleReconnect() {
        if (!started) return;
        long base = Math.min(60_000L, 1_000L << Math.min(reconnectAttempts++, 6));
        long delay = base + ThreadLocalRandom.current().nextLong(Math.max(1L, base / 4));
        handler.removeCallbacks(reconnectTask);
        handler.postDelayed(reconnectTask, delay);
    }

    private final Runnable reconnectTask = this::connect;
    private final Runnable heartbeatTask = () -> {
        heartbeat();
        drain();
    };
    private final Runnable ackTimeout = () -> {
        if (sending == null || requestId == null) return;
        // An ACK might arrive after timeout; the server's eventId makes the HTTP retry idempotent.
        WebSocket old = socket;
        socket = null;
        connected = false;
        connecting = false;
        requestId = null;
        if (old != null) old.cancel();
        logWarn(MonitorDiagnostics.DISCONNECT, LOG_INTERVAL_MS, "WS 已断开：推送 ACK 超时");
        fallback();
        scheduleReconnect();
    };

    private void heartbeat() {
        if (!connected || socket == null) return;
        String[] config = config();
        String t = MonitorSign.timestamp();
        try {
            JSONObject message = new JSONObject();
            heartId = UUID.randomUUID().toString();
            message.put("id", heartId);
            message.put("action", "heart");
            message.put("t", t);
            message.put("sign", MonitorSign.heartbeat(t, config[1]));
            if (!socket.send(message.toString())) {
                disconnected(socket, "心跳发送失败");
                return;
            }
            if (heartTimeout != null) handler.removeCallbacks(heartTimeout);
            final String expectedId = heartId;
            heartTimeout = () -> {
                if (!expectedId.equals(heartId)) return;
                heartId = null;
                logWarn(MonitorDiagnostics.DISCONNECT, LOG_INTERVAL_MS, "WS 心跳 ACK 超时");
                httpHeartbeat();
                if (socket != null) {
                    WebSocket old = socket;
                    old.cancel();
                    disconnected(old, "心跳 ACK 超时");
                }
            };
            handler.postDelayed(heartTimeout, ACK_TIMEOUT_MS);
        } catch (JSONException e) {
            Log.e(TAG, "心跳编码失败");
        }
        handler.removeCallbacks(heartbeatTask);
        handler.postDelayed(heartbeatTask, HEART_INTERVAL_MS);
    }

    private void drain() {
        if (!started || sending != null) return;
        if (System.currentTimeMillis() < nextAttempt) {
            handler.postDelayed(this::drain, nextAttempt - System.currentTimeMillis());
            return;
        }
        sending = outbox.first();
        if (sending == null) return;
        if (connected) sendWs();
        else if (!connecting) fallback();
        else handler.postDelayed(() -> {
                if (sending != null && !connected && !httpInFlight) fallback();
            }, ACK_TIMEOUT_MS);
    }

    private void sendWs() {
        if (sending == null || socket == null) return;
        String[] config = config();
        String t = MonitorSign.timestamp();
        requestId = UUID.randomUUID().toString();
        try {
            JSONObject message = new JSONObject();
            message.put("id", requestId);
            message.put("action", "push");
            message.put("type", sending.type);
            message.put("price", sending.price);
            message.put("eventId", sending.eventId);
            message.put("t", t);
            message.put("sign", MonitorSign.push(sending.type, sending.price, t, sending.eventId, config[1]));
            if (!socket.send(message.toString())) {
                disconnected(socket, "推送发送失败");
                return;
            }
            handler.postDelayed(ackTimeout, ACK_TIMEOUT_MS);
        } catch (JSONException e) {
            Log.e(TAG, "推送编码失败");
            requestId = null;
            fallback();
        }
    }

    private void acknowledge(WebSocket candidate, String text) {
        if (candidate != socket) return;
        try {
            JSONObject ack = new JSONObject(text);
            if (heartId != null && heartId.equals(ack.optString("id"))) {
                heartId = null;
                if (heartTimeout != null) handler.removeCallbacks(heartTimeout);
                int code = ack.optInt("code", -1);
                if (code != 200) {
                    logWarn(MonitorDiagnostics.DISCONNECT, LOG_INTERVAL_MS, "WS 心跳 ACK 未接受（code=" + code + "）");
                    httpHeartbeat();
                    WebSocket old = socket;
                    if (old != null) {
                        old.cancel();
                        disconnected(old, "心跳 ACK 未接受");
                    }
                } else {
                    lastHeartbeatAckMillis = System.currentTimeMillis();
                    lastHeartbeatAckElapsed = SystemClock.elapsedRealtime();
                    logInfo(MonitorDiagnostics.HEART_ACK, HEART_LOG_INTERVAL_MS, "WS 业务心跳 ACK 正常");
                }
                return;
            }
            if (sending == null || requestId == null) return;
            if (!requestId.equals(ack.optString("id"))) return;
            handler.removeCallbacks(ackTimeout);
            requestId = null;
            if (ack.optInt("code", -1) == 200) {
                completed();
            } else {
                // A business failure must not silently discard the notification.
                logWarn(MonitorDiagnostics.DISCONNECT, LOG_INTERVAL_MS, "WS 推送 ACK 未接受（code=" + ack.optInt("code", -1) + "）");
                fallback();
            }
        } catch (JSONException ignored) {
            // Ignore malformed or unrelated frames; timeout triggers HTTP fallback.
        }
    }

    private void httpHeartbeat() {
        String[] config = config();
        if (config[0].isEmpty() || config[1].isEmpty()) return;
        logWarn(MonitorDiagnostics.HEART_FALLBACK, LOG_INTERVAL_MS, "心跳切换 HTTP 回退");
        String t = MonitorSign.timestamp();
        String url = MonitorEndpoint.heartbeat(config[0], t, MonitorSign.heartbeat(t, config[1]));
        try {
            Utils.getOkHttpClient().newCall(new Request.Builder().url(url).build()).enqueue(new Callback() {
                @Override
                public void onFailure(Call call, IOException ignored) {
                }

                @Override
                public void onResponse(Call call, Response response) {
                    response.close();
                }
            });
        } catch (RuntimeException ignored) {
        }
    }

    private void fallback() {
        if (sending == null || httpInFlight) return;
        logWarn(MonitorDiagnostics.HTTP_FALLBACK, LOG_INTERVAL_MS, "推送切换 HTTP 回退");
        String[] config = config();
        if (config[0].isEmpty() || config[1].isEmpty()) {
            retry(RETRY_MS);
            return;
        }
        String t = MonitorSign.timestamp();
        String sign = MonitorSign.push(sending.type, sending.price, t, sending.eventId, config[1]);
        String url = MonitorEndpoint.push(config[0], sending.type, sending.price, t, sign, sending.eventId);
        try {
            httpInFlight = true;
            httpCall = Utils.getOkHttpClient().newCall(new Request.Builder().url(url).get().build());
            httpCall.enqueue(new Callback() {
                @Override
                public void onFailure(Call call, IOException error) {
                    handler.post(() -> {
                        httpInFlight = false;
                        httpCall = null;
                        retry(RETRY_MS);
                    });
                }

                @Override
                public void onResponse(Call call, Response response) {
                    boolean success = false;
                    long delay = RETRY_MS;
                    try {
                        MonitorResponse result = MonitorResponse.from(response);
                        success = result.isSuccessful();
                        delay = Math.max(RETRY_MS, result.foregroundRetryDelayMillis(RETRY_MS));
                    } catch (IOException ignored) {
                        // Keep the outbox item for another attempt.
                    } finally {
                        response.close();
                    }
                    final boolean accepted = success;
                    final long retryDelay = delay;
                    handler.post(() -> {
                        httpInFlight = false;
                        httpCall = null;
                        if (accepted) completed();
                        else retry(retryDelay);
                    });
                }
            });
        } catch (RuntimeException error) {
            httpInFlight = false;
            retry(RETRY_MS);
        }
    }

    private void completed() {
        handler.removeCallbacks(ackTimeout);
        requestId = null;
        if (sending != null && outbox.remove(sending.eventId)) {
            Log.i(TAG, "到账事件已确认");
            sending = null;
            nextAttempt = 0;
            drain();
        } else {
            retry(RETRY_MS);
        }
    }

    private void retry(long delay) {
        handler.removeCallbacks(ackTimeout);
        sending = null;
        requestId = null;
        nextAttempt = System.currentTimeMillis() + Math.max(RETRY_MS, delay);
        handler.postDelayed(this::drain, Math.max(RETRY_MS, delay));
    }

    private void logInfo(int event, long interval, String text) {
        if (diagnostics.allow(event, SystemClock.elapsedRealtime(), interval)) Log.i(TAG, text);
    }

    private void logWarn(int event, long interval, String text) {
        if (diagnostics.allow(event, SystemClock.elapsedRealtime(), interval)) Log.w(TAG, text);
    }
}
