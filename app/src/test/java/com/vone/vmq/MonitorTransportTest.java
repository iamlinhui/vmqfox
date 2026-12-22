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
    }
}
