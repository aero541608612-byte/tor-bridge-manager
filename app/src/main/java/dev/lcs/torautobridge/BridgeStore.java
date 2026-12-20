package dev.lcs.torautobridge;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

public class BridgeStore {
    private static final String PREFS = "bridge_manager";
    private static final String KEY_BRIDGES = "bridges";
    private static final String KEY_INTERVAL = "interval_minutes";
    private static final String KEY_SORT = "sort_mode";
    private static final String KEY_LAST_FETCH = "last_fetch";
    private static final String KEY_AUTO_APPLY = "auto_apply";
    private static final String KEY_LAST_AUTO = "last_auto_bridge";
    private static final String KEY_NOTIF_ASKED = "notif_asked";
    private static final int MAX_ITEMS = 300;

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static List<BridgeItem> load(Context c) {
        List<BridgeItem> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp(c).getString(KEY_BRIDGES, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                BridgeItem b = new BridgeItem(o.optString("type", ""), o.optString("line", ""));
                b.state = o.optInt("state", BridgeItem.STATE_UNKNOWN);
                b.latencyMs = o.optLong("latency", -1);
                b.country = o.optString("country", "");
                if (!b.line.isEmpty()) out.add(b);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void save(Context c, List<BridgeItem> list) {
        JSONArray arr = new JSONArray();
        try {
            for (BridgeItem b : list) {
                JSONObject o = new JSONObject();
                o.put("type", b.type == null ? "" : b.type);
                o.put("line", b.line == null ? "" : b.line);
                o.put("state", b.state);
                o.put("latency", b.latencyMs);
                o.put("country", b.country == null ? "" : b.country);
                arr.put(o);
            }
        } catch (Exception ignored) {
        }
        sp(c).edit().putString(KEY_BRIDGES, arr.toString()).apply();
    }

    /** Adds bridges not already present (by line). Returns how many were added. */
    public static int merge(List<BridgeItem> current, List<BridgeItem> fresh) {
        HashSet<String> seen = new HashSet<>();
        for (BridgeItem b : current) seen.add(b.line);
        int added = 0;
        for (BridgeItem f : fresh) {
            if (seen.add(f.line)) {
                current.add(f);
                added++;
            }
        }
        while (current.size() > MAX_ITEMS) {
            current.remove(current.size() - 1);
        }
        return added;
    }

    public static int loadIntervalMinutes(Context c) {
        return sp(c).getInt(KEY_INTERVAL, 0);
    }

    public static void saveIntervalMinutes(Context c, int minutes) {
        sp(c).edit().putInt(KEY_INTERVAL, minutes).apply();
    }

    public static int loadSortMode(Context c) {
        return sp(c).getInt(KEY_SORT, 0);
    }

    public static long loadLastFetch(Context c) {
        return sp(c).getLong(KEY_LAST_FETCH, 0);
    }

    public static void saveLastFetch(Context c, long timeMs) {
        sp(c).edit().putLong(KEY_LAST_FETCH, timeMs).apply();
    }

    public static boolean loadAutoApply(Context c) {
        return sp(c).getBoolean(KEY_AUTO_APPLY, false);
    }

    public static void saveAutoApply(Context c, boolean on) {
        sp(c).edit().putBoolean(KEY_AUTO_APPLY, on).apply();
    }

    public static boolean isNotifAsked(Context c) {
        return sp(c).getBoolean(KEY_NOTIF_ASKED, false);
    }

    public static void setNotifAsked(Context c, boolean v) {
        sp(c).edit().putBoolean(KEY_NOTIF_ASKED, v).apply();
    }

    public static String loadLastAuto(Context c) {
        return sp(c).getString(KEY_LAST_AUTO, "");
    }

    public static void saveLastAuto(Context c, String line) {
        sp(c).edit().putString(KEY_LAST_AUTO, line == null ? "" : line).apply();
    }

    public static void saveSortMode(Context c, int mode) {
        sp(c).edit().putInt(KEY_SORT, mode).apply();
    }
}
