package com.vone.vmq;

import android.content.Context;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLog;

import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.WebSocketListener;
import okhttp3.WebSocket;
import org.json.JSONObject;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MonitorTransportTest {
    private MockWebServer server;
    private Context context;

    @Before public void setup() throws Exception {
        ShadowLog.clear();
        server = new MockWebServer();
        server.start();
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("monitor_outbox", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("vone", Context.MODE_PRIVATE).edit()
                .putString("host", server.getHostName() + ":" + server.getPort())
                .putString("key", "testkey123456").commit();
        Field field = MonitorTransport.class.getDeclaredField("instance");
        field.setAccessible(true);
        field.set(null, null);
    }

    @After public void cleanup() throws Exception {
        Field field = MonitorTransport.class.getDeclaredField("instance");
        field.setAccessible(true);
        MonitorTransport transport = (MonitorTransport) field.get(null);
        if (transport != null) {
            Field socket = MonitorTransport.class.getDeclaredField("socket");
            socket.setAccessible(true);
            WebSocket ws = (WebSocket) socket.get(transport);
            if (ws != null) ws.cancel();
        }
        field.set(null, null);
        server.shutdown();
    }

    @Test public void wsRejectFallsBackToHttpWithSameEventIdAndFreshSignature() throws Exception {
        server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
            @Override public void onMessage(WebSocket socket, String text) {
                try {
                    JSONObject message = new JSONObject(text);
                    if ("push".equals(message.optString("action"))) {
                        JSONObject ack = new JSONObject();
                        ack.put("id", message.getString("id"));
                        ack.put("code", 500);
                        ack.put("message", "retry");
                        socket.send(ack.toString());
                    } else {
                        JSONObject ack = new JSONObject();
                        ack.put("id", message.getString("id"));
                        ack.put("code", 200);
                        socket.send(ack.toString());
                    }
                } catch (Exception error) { throw new AssertionError(error); }
            }
        }));
        server.enqueue(new MockResponse().setBody("{\"code\":200,\"msg\":\"ok\"}"));
        MonitorTransport transport = MonitorTransport.get(context);
        transport.enqueue("1", "2.00", "integration-notification");
        shadowOf(Looper.getMainLooper()).idle();
        RecordedRequest ws = server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(ws);
        assertEquals("/api/monitor/ws", ws.getPath());
        RecordedRequest http = null;
        for (int i = 0; i < 100 && http == null; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            http = server.takeRequest(50, TimeUnit.MILLISECONDS);
        }
        assertNotNull("WS rejection must fall back to HTTP", http);
        assertTrue(http.getPath().startsWith("/api/monitor/push?"));
        String eventId = http.getRequestUrl().queryParameter("eventId");
        assertNotNull(eventId);
        assertEquals(MonitorSign.push("1", "2.00", http.getRequestUrl().queryParameter("t"),
                eventId, "testkey123456"), http.getRequestUrl().queryParameter("sign"));
        for (int i = 0; i < 100 && new PendingPushes(context).first() != null; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertNull("HTTP acceptance removes outbox item", new PendingPushes(context).first());
        assertEquals("WS", transport.activeProtocol(server.getHostName() + ":" + server.getPort(), "testkey123456"));
        assertTrue(transport.lastHeartbeatAckMillis() > 0L);
        assertEquals("", transport.activeProtocol("https://different.example", "testkey123456"));
        StringBuilder logs = new StringBuilder();
        for (ShadowLog.LogItem entry : ShadowLog.getLogs()) {
            if ("MonitorTransport".equals(entry.tag)) logs.append(entry.msg).append('\n');
        }
        assertTrue(logs.toString(), logs.toString().contains("尝试连接 WS（ws）"));
        assertTrue(logs.toString(), logs.toString().contains("WS 已连接"));
        assertTrue(logs.toString(), logs.toString().contains("WS 业务心跳 ACK 正常"));
        assertTrue(logs.toString(), logs.toString().contains("推送切换 HTTP 回退"));
        assertFalse(logs.toString().contains("testkey123456"));
        assertFalse(logs.toString().contains("sign="));
    }
}
