package dev.lcs.torautobridge;

import java.net.InetSocketAddress;
import java.net.Socket;

/** TCP connect latency to a bridge endpoint; hard 4 s limit. */
public class BridgeTester {
    public static final int TIMEOUT_MS = 4000;

    /** @return latency in ms, or -1 for timeout/unavailable */
    public static long test(BridgeItem b) {
        String ep = b.endpoint();
        if (ep == null || ep.isEmpty()) return -1;
        int c = ep.lastIndexOf(':');
        if (c <= 0 || c >= ep.length() - 1) return -1;
        String host = ep.substring(0, c);
        int port;
        try {
            port = Integer.parseInt(ep.substring(c + 1));
        } catch (Exception e) {
            return -1;
        }
        if (host.startsWith("[") && host.endsWith("]") && host.length() > 2) {
            host = host.substring(1, host.length() - 1);
        }
        long start = System.nanoTime();
        Socket s = new Socket();
        try {
            InetSocketAddress addr = new InetSocketAddress(host, port);
            s.connect(addr, TIMEOUT_MS);
            long ms = (System.nanoTime() - start) / 1000000L;
            if (ms < 0 || ms > TIMEOUT_MS) return -1;
            return ms;
        } catch (Exception e) {
            return -1;
        } finally {
            try { s.close(); } catch (Exception ignored) { }
        }
    }
}
