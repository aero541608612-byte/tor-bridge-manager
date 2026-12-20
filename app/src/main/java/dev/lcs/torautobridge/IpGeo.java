package dev.lcs.torautobridge;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Resolve a bridge endpoint to a country name using ipinfo.io (https). */
public class IpGeo {
    public static String lookup(BridgeItem b) {
        try {
            String ep = b.endpoint();
            if (ep == null || ep.isEmpty()) return "";
            int c = ep.lastIndexOf(':');
            if (c <= 0) return "";
            String host = ep.substring(0, c);
            if (host.startsWith("[") && host.endsWith("]") && host.length() > 2) {
                host = host.substring(1, host.length() - 1);
            }
            InetAddress addr = InetAddress.getByName(host);
            String ip = addr.getHostAddress();
            int zone = ip.indexOf('%');
            if (zone > 0) ip = ip.substring(0, zone);

            HttpURLConnection conn = (HttpURLConnection) new URL("https://ipinfo.io/" + ip + "/json").openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "TorBridgeManager");
            int code = conn.getResponseCode();
            if (code != 200) {
                conn.disconnect();
                return "";
            }
            StringBuilder sb = new StringBuilder();
            try (InputStream in = conn.getInputStream();
                 BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String s;
                while ((s = r.readLine()) != null) sb.append(s);
            } finally {
                conn.disconnect();
            }
            JSONObject o = new JSONObject(sb.toString());
            String cc = o.optString("country", "").trim();
            if (cc.isEmpty()) return "";
            Locale loc = new Locale("", cc.toUpperCase(Locale.US));
            String name = loc.getDisplayCountry(Locale.getDefault());
            return name == null || name.isEmpty() ? cc.toUpperCase(Locale.US) : name;
        } catch (Exception e) {
            return "";
        }
    }
}
