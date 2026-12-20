package dev.lcs.torautobridge;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Fetch bridges from Tor Moat (same API InviZible uses). */
public class MoatFetcher {
    private static final String ENDPOINT =
            "https://bridges.torproject.org/moat/circumvention/settings";
    private static final String BODY =
            "{\"country\":\"cn\",\"transports\":[\"obfs4\",\"webtunnel\"]}";

    public static List<BridgeItem> fetch() throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(ENDPOINT).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/vnd.api+json");
        conn.setRequestProperty("Accept", "application/json");
        byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
        conn.setFixedLengthStreamingMode(body.length);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body);
        }
        int code = conn.getResponseCode();
        InputStream in = code == 200 ? conn.getInputStream() : conn.getErrorStream();
        String text = readAll(in);
        conn.disconnect();
        if (code != 200) {
            throw new IOException("HTTP " + code + ": " + firstLine(text));
        }

        JSONObject root = new JSONObject(text);
        JSONArray settings = root.optJSONArray("settings");
        List<BridgeItem> out = new ArrayList<>();
        if (settings == null) return out;

        for (int i = 0; i < settings.length(); i++) {
            JSONObject st = settings.optJSONObject(i);
            if (st == null) continue;
            JSONObject bridges = st.optJSONObject("bridges");
            if (bridges == null) continue;
            String type = bridges.optString("type", "");
            JSONArray arr = bridges.optJSONArray("bridge_strings");
            if (arr == null) continue;
            for (int j = 0; j < arr.length(); j++) {
                String line = arr.optString(j, "").trim();
                if (line.isEmpty()) continue;
                String t = type;
                if (t.isEmpty() || "vanilla".equals(t)) {
                    t = line.startsWith("webtunnel ") ? "webtunnel"
                        : line.startsWith("obfs4 ") ? "obfs4"
                        : t;
                }
                out.add(new BridgeItem(t, line));
            }
        }
        return out;
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try { in.close(); } catch (Exception ignored) { }
        }
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        int i = s.indexOf('\n');
        return i >= 0 ? s.substring(0, i) : s;
    }
}
