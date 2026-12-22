package com.vone.vmq;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class MonitorEndpointTest {

    @Test
    public void httpsHeartbeatPreservesScheme() {
        assertEquals("https://pay.example.com/api/monitor/heart?t=123&sign=abc",
                MonitorEndpoint.heartbeat("https://pay.example.com/", "123", "abc"));
    }

    @Test
    public void bareHostKeepsLegacyHttpBehavior() {
        assertEquals("http://192.168.1.10:8080/api/monitor/heart?t=123&sign=abc",
                MonitorEndpoint.heartbeat("192.168.1.10:8080", "123", "abc"));
    }

    @Test
    public void httpsPushPreservesScheme() {
        assertEquals("https://pay.example.com/api/monitor/push?t=123&type=1&price=1.00&sign=abc",
                MonitorEndpoint.push("https://pay.example.com", "1", "1.00", "123", "abc"));
    }

    @Test
    public void websocketSchemeAndEncodedEventId() {
        assertEquals("wss://pay.example.com/api/monitor/ws",
                MonitorEndpoint.websocket("https://pay.example.com/"));
        assertEquals("ws://192.168.1.10/api/monitor/ws",
                MonitorEndpoint.websocket("192.168.1.10"));
        assertEquals("https://pay.example.com/api/monitor/push?t=123&type=1&price=1.00"
                        + "&eventId=id%2B1&sign=abc",
                MonitorEndpoint.push("https://pay.example.com", "1", "1.00", "123", "abc", "id+1"));
    }

    @Test
    public void configurationWithHttpsParsesAtLastSlash() {
        assertArrayEquals(new String[]{"https://pay.example.com", "secret"},
                MonitorEndpoint.parseConfiguration("https://pay.example.com/secret"));
    }

    @Test
    public void configurationWithoutHostOrKeyIsRejected() {
        assertNull(MonitorEndpoint.parseConfiguration("https://pay.example.com"));
        assertNull(MonitorEndpoint.parseConfiguration("https://pay.example.com/"));
        assertNull(MonitorEndpoint.parseConfiguration(""));
    }
}
