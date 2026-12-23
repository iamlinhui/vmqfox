package com.vone.vmq;

import android.content.Context;
import android.os.Looper;
import android.os.PowerManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPowerManager;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.lang.reflect.Field;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class HeartbeatServiceTest {
    private MockWebServer server;
    private ServiceController<HeartbeatService> controller;

    @Before
    public void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest request) {
                return request.getPath().startsWith("/api/monitor/heart")
                        ? success() : new MockResponse().setResponseCode(404);
            }
        });

        RuntimeEnvironment.getApplication()
                .getSharedPreferences("vone", Context.MODE_PRIVATE)
                .edit()
                .putString("host", server.getHostName() + ":" + server.getPort())
                .putString("key", "testkey123456")
                .commit();
    }

    @After
    public void tearDown() throws Exception {
        if (controller != null) {
            controller.destroy();
        }
        server.shutdown();
    }

    @Test
    public void heartbeatRepeatsAfterThirtySecondsAndReleasesWakeLock() throws Exception {
        // HTTP-only fixture: WS upgrade is rejected, heartbeat falls back to HTTP.
        controller = Robolectric.buildService(HeartbeatService.class).create().startCommand(0, 0);
        ShadowLooper mainLooper = shadowOf(Looper.getMainLooper());
        mainLooper.idle();

        PowerManager.WakeLock wakeLock = ShadowPowerManager.getLatestWakeLock();
        assertNotNull(wakeLock);
        assertTrue(wakeLock.isHeld());
        assertNotNull("服务启动后应立即发送心跳", takeHeartbeat());

        awaitNextHeartbeatScheduled(mainLooper, controller.get());
        mainLooper.idleFor(29, TimeUnit.SECONDS);
        okhttp3.mockwebserver.RecordedRequest extra = server.takeRequest(100, TimeUnit.MILLISECONDS);
        assertTrue("29秒时不应提前发送下一次 HTTP 心跳", extra == null
                || !extra.getPath().startsWith("/api/monitor/heart"));

        mainLooper.idleFor(1, TimeUnit.SECONDS);
        assertNotNull("30秒时应发送下一次心跳", takeHeartbeat());

        controller.destroy();
        controller = null;
        assertFalse(wakeLock.isHeld());
    }

    @Test public void overlayNeedsListenerAndConfirmedHeartbeatToLookHealthy() {
        assertFalse(MonitorOverlay.isEnabled(RuntimeEnvironment.getApplication()));
        assertEquals(MonitorOverlay.State.INACTIVE, HeartbeatService.overlayState(false, true));
        assertEquals(MonitorOverlay.State.WAITING, HeartbeatService.overlayState(true, false));
        assertEquals(MonitorOverlay.State.ACTIVE, HeartbeatService.overlayState(true, true));
    }

    private okhttp3.mockwebserver.RecordedRequest takeHeartbeat() throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end) {
            okhttp3.mockwebserver.RecordedRequest request = server.takeRequest(100, TimeUnit.MILLISECONDS);
            if (request != null && request.getPath().startsWith("/api/monitor/heart")) return request;
        }
        return null;
    }

    private static void awaitNextHeartbeatScheduled(ShadowLooper mainLooper, HeartbeatService service) throws Exception {
        Field call = HeartbeatService.class.getDeclaredField("currentCall");
        call.setAccessible(true);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (call.get(service) != null && System.nanoTime() < deadline) {
            mainLooper.idle();
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
        }
        assertTrue("首轮 HTTP 心跳回调应完成", call.get(service) == null);
    }

    private static MockResponse success() {
        return new MockResponse()
                .setResponseCode(200)
                .setBody("{\"code\":200,\"msg\":\"ok\"}");
    }
}
