package com.vone.vmq;

/** 构造监控端 HTTP/HTTPS 接口地址，并解析“地址/密钥”配置。 */
public final class MonitorEndpoint {

    private MonitorEndpoint() {
    }

    /** 显式协议优先；纯主机名沿用原来的 HTTP，避免破坏局域网配置。 */
    public static String normalizeHost(String configuredHost) {
        if (configuredHost == null) {
            return "";
        }
        String value = configuredHost.trim();
        String scheme;
        int prefixLength;
        if (value.regionMatches(true, 0, "http://", 0, 7)) {
            scheme = "http://";
            prefixLength = 7;
        } else if (value.regionMatches(true, 0, "https://", 0, 8)) {
            scheme = "https://";
            prefixLength = 8;
        } else if (value.contains("://")) {
            return "";
        } else {
            scheme = "http://";
            prefixLength = 0;
        }
        String host = value.substring(prefixLength);
        while (host.endsWith("/")) {
            host = host.substring(0, host.length() - 1);
        }
        return host.isEmpty() ? "" : scheme + host;
    }

    public static String heartbeat(String host, String timestamp, String sign) {
        return normalizeHost(host) + "/api/monitor/heart?t=" + timestamp + "&sign=" + sign;
    }

    public static String push(String host, String type, String price, String timestamp, String sign) {
        return normalizeHost(host) + "/api/monitor/push?t=" + timestamp
                + "&type=" + type + "&price=" + price + "&sign=" + sign;
    }

    /** 从最后一个斜杠分隔主机与密钥，因此支持 https://example.com/key。 */
    public static String[] parseConfiguration(String configuration) {
        if (configuration == null) {
            return null;
        }
        String value = configuration.trim();
        int schemeEnd = value.indexOf("://");
        int minimumSeparator = schemeEnd >= 0 ? schemeEnd + 3 : 0;
        int separator = value.lastIndexOf('/');
        if (separator < minimumSeparator || separator <= 0 || separator == value.length() - 1) {
            return null;
        }
        String host = value.substring(0, separator).trim();
        String key = value.substring(separator + 1).trim();
        if (host.isEmpty() || key.isEmpty() || normalizeHost(host).isEmpty()) {
            return null;
        }
        return new String[]{host, key};
    }
}
