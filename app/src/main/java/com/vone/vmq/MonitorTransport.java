package com.vone.vmq;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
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

/** Serializes outbox delivery. WS is preferred, HTTP handles disconnect and missing ACK. */
final class MonitorTransport {
    private static final String TAG = "MonitorTransport";
    private static final long ACK_TIMEOUT_MS = 8_000L;
    private static final long RETRY_MS = 10_000L;
    private static final long HEART_INTERVAL_MS = 30_000L;
    private static MonitorTransport instance;

    static synchronized MonitorTransport get(Context context) {
        if (instance == null) instance = new MonitorTransport(context.getApplicationContext());
        return instance;
    }

    private final Context context;
    private final PendingPushes outbox;
    private final Handler handler = new Handler(Looper.getMainLooper());
    // Do not inherit HTTP's 60-second call deadline: a WS connection must stay open.
    private final OkHttpClient wsClient = Utils.getOkHttpClient().newBuilder()
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(25, TimeUnit.SECONDS).build();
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

    private MonitorTransport(Context context) {
        this.context = context;
        this.outbox = new PendingPushes(context);
    }

    void start() {
        handler.post(() -> {
            if (!started) {
                started = true;
                connect();
            } else if (socket != null && (!config()[0].equals(connectedHost)
                    || !config()[1].equals(connectedKey))) {
                socket.cancel();
                disconnected(socket);
                connect();
            }
            drain();
        });
    }

    boolean isConnected() {
        return connected;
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
        connecting = true;
        connectedHost = config[0];
        connectedKey = config[1];
        try {
            final WebSocket candidate = wsClient.newWebSocket(new Request.Builder().url(endpoint).build(),
                    new WebSocketListener() {
                        @Override public void onOpen(WebSocket webSocket, Response response) {
                            handler.post(() -> {
                                if (!started || socket != webSocket) return;
                                connecting = false;
                                connected = true;
                                reconnectAttempts = 0;
                                heartbeat();
                                if (sending != null && !httpInFlight) sendWs();
                                else drain();
                            });
                        }
                        @Override public void onMessage(WebSocket webSocket, String text) {
                            handler.post(() -> acknowledge(webSocket, text));
                        }
                        @Override public void onClosed(WebSocket webSocket, int code, String reason) {
                            handler.post(() -> disconnected(webSocket));
                        }
                        @Override public void onFailure(WebSocket webSocket, Throwable failure, Response response) {
                            handler.post(() -> disconnected(webSocket));
                        }
                    });
            socket = candidate;
        } catch (RuntimeException e) {
            connecting = false;
            scheduleReconnect();
        }
    }

    private void disconnected(WebSocket candidate) {
        if (candidate != socket) return;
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
    private final Runnable heartbeatTask = () -> { heartbeat(); drain(); };
    private final Runnable ackTimeout = () -> {
        if (sending == null || requestId == null) return;
        // An ACK might arrive after timeout; the server's eventId makes the HTTP retry idempotent.
        WebSocket old = socket;
        socket = null;
        connected = false;
        connecting = false;
        requestId = null;
        if (old != null) old.cancel();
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
                disconnected(socket);
                return;
            }
            if (heartTimeout != null) handler.removeCallbacks(heartTimeout);
            final String expectedId = heartId;
            heartTimeout = () -> {
                if (!expectedId.equals(heartId)) return;
                heartId = null;
                httpHeartbeat();
                if (socket != null) {
                    WebSocket old = socket;
                    old.cancel();
                    disconnected(old);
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
                disconnected(socket);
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
                if (ack.optInt("code", -1) != 200) {
                    httpHeartbeat();
                    WebSocket old = socket;
                    if (old != null) {
                        old.cancel();
                        disconnected(old);
                    }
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
                fallback();
            }
        } catch (JSONException ignored) {
            // Ignore malformed or unrelated frames; timeout triggers HTTP fallback.
        }
    }

    private void httpHeartbeat() {
        String[] config = config();
        if (config[0].isEmpty() || config[1].isEmpty()) return;
        String t = MonitorSign.timestamp();
        String url = MonitorEndpoint.heartbeat(config[0], t, MonitorSign.heartbeat(t, config[1]));
        try {
            Utils.getOkHttpClient().newCall(new Request.Builder().url(url).build()).enqueue(new Callback() {
                @Override public void onFailure(Call call, IOException ignored) { }
                @Override public void onResponse(Call call, Response response) { response.close(); }
            });
        } catch (RuntimeException ignored) { }
    }

    private void fallback() {
        if (sending == null || httpInFlight) return;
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
                @Override public void onFailure(Call call, IOException error) {
                    handler.post(() -> { httpInFlight = false; httpCall = null; retry(RETRY_MS); });
                }
                @Override public void onResponse(Call call, Response response) {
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
                        if (accepted) completed(); else retry(retryDelay);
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
}
