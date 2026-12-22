package com.vone.vmq;

import org.junit.Test;

import java.net.ConnectException;
import java.net.UnknownHostException;

import javax.net.ssl.SSLException;

import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;

import static org.junit.Assert.*;

public class MonitorDiagnosticsTest {
    @Test public void schemeNeverIncludesCredentials() {
        assertEquals("wss", MonitorDiagnostics.scheme("wss://user:secret@example.com/path?sign=secret"));
        assertEquals("ws", MonitorDiagnostics.scheme("ws://example.com/path?key=secret"));
        assertEquals("unknown", MonitorDiagnostics.scheme("secret"));
    }

    @Test public void failureIgnoresExceptionMessageAndResponseUrl() {
        String secret = "https://user:secret@example.com/?sign=secret";
        assertEquals("DNS 解析失败", MonitorDiagnostics.failure(new UnknownHostException(secret), null));
        assertEquals("TLS 错误", MonitorDiagnostics.failure(new SSLException(secret), null));
        assertEquals("连接被拒绝/不可达", MonitorDiagnostics.failure(new ConnectException(secret), null));
        assertEquals("连接或握手失败", MonitorDiagnostics.failure(new IllegalArgumentException(secret), null));
        Response response = new Response.Builder()
                .request(new Request.Builder().url(secret).build())
                .protocol(Protocol.HTTP_1_1).code(401).message(secret).build();
        assertEquals("HTTP 401", MonitorDiagnostics.failure(new RuntimeException(secret), response));
    }

    @Test public void repeatedEventsAreThrottledIndependently() {
        MonitorDiagnostics diagnostics = new MonitorDiagnostics();
        assertTrue(diagnostics.allow(MonitorDiagnostics.ATTEMPT, 0, 60_000));
        assertFalse(diagnostics.allow(MonitorDiagnostics.ATTEMPT, 100, 60_000));
        assertTrue(diagnostics.allow(MonitorDiagnostics.OPEN, 100, 60_000));
        assertTrue(diagnostics.allow(MonitorDiagnostics.ATTEMPT, 60_000, 60_000));
    }

    @Test public void schemeChangeIsVisibleEvenInsideThrottleWindow() {
        MonitorDiagnostics diagnostics = new MonitorDiagnostics();
        assertTrue(diagnostics.allowScheme("ws", 0, 60_000));
        assertFalse(diagnostics.allowScheme("ws", 100, 60_000));
        assertTrue(diagnostics.allowScheme("wss", 200, 60_000));
        assertFalse(diagnostics.allowScheme("wss", 300, 60_000));
    }
}
