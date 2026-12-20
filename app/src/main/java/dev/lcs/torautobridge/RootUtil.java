package dev.lcs.torautobridge;

import android.content.Context;
import android.text.TextUtils;
import android.util.Base64;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Small root helper used by the app (su -c ...). */
public class RootUtil {
    public static final String INVIZIBLE = "pan.alexander.tordnscrypt.stable";

    public static class SuResult {
        public final int rc;
        public final String out;

        public SuResult(int rc, String out) {
            this.rc = rc;
            this.out = out;
        }
    }

    public static SuResult runSu(String cmd) throws Exception {
        ProcessBuilder pb = new ProcessBuilder("su", "-c", cmd);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String s;
            while ((s = r.readLine()) != null) sb.append(s).append('\n');
        }
        int rc = p.waitFor();
        return new SuResult(rc, sb.toString().trim());
    }

    public static File ensureScript(Context ctx, String name) throws Exception {
        File script = new File(ctx.getFilesDir(), name);
        if (!script.exists()) {
            try (InputStream in = ctx.getAssets().open(name);
                 FileOutputStream out = new FileOutputStream(script)) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
        }
        return script;
    }

    /** Read ownBridgesObfs from InviZible's prefs; returns obfs4/webtunnel or "". */
    public static String readInviZibleType() throws Exception {
        String pref = "/data/user/0/" + INVIZIBLE
                + "/shared_prefs/TorPlusDNSCryptPref.xml";
        String cmd = "cat " + pref + " 2>/dev/null || cat /proc/1/root" + pref;
        SuResult r = runSu(cmd);
        if (r.rc != 0) return "";
        Matcher m = Pattern.compile("name=\"ownBridgesObfs\">(\\d+)<").matcher(r.out);
        if (!m.find()) return "";
        switch (m.group(1)) {
            case "0":
                return "obfs4";
            case "6":
                return "webtunnel";
            default:
                return "";
        }
    }


    /** Reads Bridge lines currently in InviZible's tor.conf. */
    public static List<String> readActiveBridges() throws Exception {
        String conf = "/data/user/0/" + INVIZIBLE + "/app_data/tor/tor.conf";
        SuResult r = runSu("cat " + conf + " 2>/dev/null || cat /proc/1/root" + conf);
        List<String> out = new ArrayList<>();
        if (r.rc != 0) return out;
        for (String line : r.out.split("\\n")) {
            if (line.startsWith("Bridge ")) {
                out.add(line.substring(7).trim());
            }
        }
        return out;
    }

    public static SuResult reloadTor(Context ctx) throws Exception {
        File script = ensureScript(ctx, "reload_tor.sh");
        return runSu("sh " + script.getAbsolutePath());
    }

    /** Last 200 lines of InviZible's Tor.log. */
    public static SuResult readTorLog() throws Exception {
        String log = "/data/user/0/" + INVIZIBLE + "/logs/Tor.log";
        return runSu("tail -n 200 " + log + " 2>/dev/null || tail -n 200 /proc/1/root" + log);
    }

    /** Apply one or more same-type bridges (writes tor.conf, adds to custom list, HUP). */
    public static SuResult applyBridges(Context ctx, String type, List<String> lines) throws Exception {
        File b64file = new File(ctx.getFilesDir(), "apply_bridges.b64");
        String joined = TextUtils.join("\n", lines);
        String b64 = Base64.encodeToString(joined.getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP);
        try (FileOutputStream fo = new FileOutputStream(b64file)) {
            fo.write(b64.getBytes(StandardCharsets.UTF_8));
        }
        File script = ensureScript(ctx, "apply_bridges.sh");
        return runSu("sh " + script.getAbsolutePath() + " " + type + " " + b64file.getAbsolutePath());
    }
}
