package com.vone.vmq;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import javax.net.ssl.SSLException;

import okhttp3.Response;

/**
 * Only emit bounded, non-credential diagnostic values; never log URLs or exception messages.
 */
final class MonitorDiagnostics {
    static final int ATTEMPT = 0;
    static final int OPEN = 1;
    static final int HEART_ACK = 2;
    static final int DISCONNECT = 3;
    static final int HTTP_FALLBACK = 4;
    static final int HEART_FALLBACK = 5;
    private final long[] lastAt = new long[6];
    private final boolean[] emitted = new boolean[6];
    private String lastScheme;

    boolean allow(int event, long now, long intervalMs) {
        if (emitted[event] && now - lastAt[event] < intervalMs) return false;
        emitted[event] = true;
        lastAt[event] = now;
        return true;
    }

    boolean allowScheme(String scheme, long now, long intervalMs) {
        if (!scheme.equals(lastScheme)) {
            lastScheme = scheme;
            emitted[ATTEMPT] = true;
            lastAt[ATTEMPT] = now;
            return true;
        }
        return allow(ATTEMPT, now, intervalMs);
    }

    static String scheme(String endpoint) {
        if (endpoint.startsWith("wss://")) return "wss";
        if (endpoint.startsWith("ws://")) return "ws";
        return "unknown";
    }

    static String failure(Throwable failure, Response response) {
        if (response != null) return "HTTP " + response.code();
        if (failure instanceof SSLException) return "TLS 错误";
        if (failure instanceof UnknownHostException) return "DNS 解析失败";
        if (failure instanceof SocketTimeoutException) return "连接超时";
        if (failure instanceof ConnectException) return "连接被拒绝/不可达";
        return "连接或握手失败";
    }
}
