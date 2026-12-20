package dev.lcs.torautobridge;

import java.net.URL;

public class BridgeItem {
    public static final int STATE_UNKNOWN = 0;
    public static final int STATE_OK = 1;
    public static final int STATE_TIMEOUT = 2;

    public String type;
    public String line;
    public int state = STATE_UNKNOWN;
    public long latencyMs = -1;
    public String country = "";

    public BridgeItem() {
    }

    public BridgeItem(String type, String line) {
        this.type = type;
        this.line = line;
    }

    public String endpoint() {
        return endpointOf(type, line);
    }

    /** Returns "host:port" for latency testing, or "" if it cannot be derived. */
    public static String endpointOf(String type, String line) {
        if (line == null) return "";
        if ("webtunnel".equals(type)) {
            int i = line.indexOf("url=");
            if (i >= 0) {
                String u = line.substring(i + 4);
                int sp = u.indexOf(' ');
                if (sp >= 0) u = u.substring(0, sp);
                try {
                    URL url = new URL(u);
                    String host = url.getHost();
                    if (host.startsWith("[") && host.endsWith("]")) {
                        host = host.substring(1, host.length() - 1);
                    }
                    int port = url.getPort();
                    if (port <= 0) port = 443;
                    if (host != null && !host.isEmpty()) return host + ":" + port;
                } catch (Exception ignored) {
                }
            }
            return "";
        }
        String[] p = line.trim().split("\\s+");
        if (p.length >= 2 && type != null && p[0].equals(type)) {
            return p[1];
        }
        if (p.length >= 1 && p[0].contains(":") && !p[0].contains("=")) {
            return p[0];
        }
        return "";
    }

    public String statusText() {
        if (state == STATE_OK) return latencyMs + " ms";
        if (state == STATE_TIMEOUT) return "超时不可用";
        return "未测速";
    }
}
