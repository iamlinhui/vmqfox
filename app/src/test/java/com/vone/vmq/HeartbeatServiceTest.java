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

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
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
        server.enqueue(success());
        server.enqueue(success());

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
        server.enqueue(new MockResponse().setResponseCode(404));
        controller = Robolectric.buildService(HeartbeatService.class).create().startCommand(0, 0);
        ShadowLooper mainLooper = shadowOf(Looper.getMainLooper());
        mainLooper.idle();

        PowerManager.WakeLock wakeLock = ShadowPowerManager.getLatestWakeLock();
        assertNotNull(wakeLock);
        assertTrue(wakeLock.isHeld());
        assertNotNull("服务启动后应立即发送心跳", takeHeartbeat());

        awaitNextHeartbeatScheduled(mainLooper);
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

    private okhttp3.mockwebserver.RecordedRequest takeHeartbeat() throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end) {
            okhttp3.mockwebserver.RecordedRequest request = server.takeRequest(100, TimeUnit.MILLISECONDS);
            if (request != null && request.getPath().startsWith("/api/monitor/heart")) return request;
        }
        return null;
    }

    private static void awaitNextHeartbeatScheduled(ShadowLooper mainLooper) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (mainLooper.getNextScheduledTaskTime().isZero() && System.nanoTime() < deadline) {
            mainLooper.idle();
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
        }
        assertFalse("首轮请求完成后应安排下一轮心跳", mainLooper.getNextScheduledTaskTime().isZero());
    }

    private static MockResponse success() {
        return new MockResponse()
                .setResponseCode(200)
                .setBody("{\"code\":200,\"msg\":\"ok\"}");
    }
}
