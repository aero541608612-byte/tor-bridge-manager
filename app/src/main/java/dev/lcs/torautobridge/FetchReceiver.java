package dev.lcs.torautobridge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Triggered by the repeating alarm: fetch bridges and optionally auto-apply the fastest one. */
public class FetchReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !AlarmScheduler.ACTION_FETCH.equals(intent.getAction())) return;
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                List<BridgeItem> fresh = MoatFetcher.fetch();
                List<BridgeItem> current = BridgeStore.load(app);
                int added = BridgeStore.merge(current, fresh);
                BridgeStore.save(app, current);
                BridgeStore.saveLastFetch(app, System.currentTimeMillis());
                Intent upd = new Intent(AlarmScheduler.ACTION_UPDATED);
                upd.setPackage(app.getPackageName());
                app.sendBroadcast(upd);
                Log.i("TorBridgeManager", "auto fetch: " + fresh.size() + " fetched, " + added + " added");
                if (added > 0) {
                    Notifications.notify(app, "Tor 桥更新", "自动拉取到 " + added + " 条新桥");
                }
            } catch (Exception e) {
                Log.w("TorBridgeManager", "auto fetch failed", e);
            }

            if (BridgeStore.loadAutoApply(app)) {
                try {
                    autoApplyIfNeeded(app);
                } catch (Exception e) {
                    Log.w("TorBridgeManager", "auto apply failed", e);
                }
            }
            pending.finish();
        }, "moat-auto-fetch").start();
    }

    /**
     * If Tor's SOCKS proxy does not pass traffic, apply the fastest (or the next-fastest
     * after the last attempt) bridge of InviZible's current type. Requires root.
     */
    private static void autoApplyIfNeeded(Context app) throws Exception {
        RootUtil.SuResult health = RootUtil.runSu(
                "/system/bin/curl -sS --max-time 10 --socks5-hostname 127.0.0.1:9050 -o /dev/null https://example.com");
        if (health.rc == 0) return;

        String type = RootUtil.readInviZibleType();
        if (!"obfs4".equals(type) && !"webtunnel".equals(type)) {
            Log.i("TorBridgeManager", "auto apply: unsupported or unknown InviZible type: " + type);
            return;
        }

        List<BridgeItem> all = BridgeStore.load(app);
        List<BridgeItem> cands = new ArrayList<>();
        for (BridgeItem b : all) {
            if (type.equals(b.type) && b.state != BridgeItem.STATE_TIMEOUT) cands.add(b);
        }
        if (cands.isEmpty()) {
            Log.i("TorBridgeManager", "auto apply: no candidates for " + type);
            return;
        }

        Collections.sort(cands, new Comparator<BridgeItem>() {
            @Override
            public int compare(BridgeItem a, BridgeItem b) {
                int ra = a.state == BridgeItem.STATE_OK ? 0 : 1;
                int rb = b.state == BridgeItem.STATE_OK ? 0 : 1;
                if (ra != rb) return ra - rb;
                if (ra == 0) {
                    int d = Long.compare(a.latencyMs, b.latencyMs);
                    if (d != 0) return d;
                }
                return a.line.compareTo(b.line);
            }
        });

        String last = BridgeStore.loadLastAuto(app);
        BridgeItem pick = null;
        if (last != null && !last.isEmpty()) {
            for (BridgeItem b : cands) {
                if (!b.line.equals(last)) {
                    pick = b;
                    break;
                }
            }
        }
        if (pick == null) pick = cands.get(0);

        List<String> one = new ArrayList<>();
        one.add(pick.line);
        RootUtil.SuResult r = RootUtil.applyBridges(app, type, one);
        Log.i("TorBridgeManager", "auto apply " + type + " -> rc=" + r.rc + " " + r.out);
        if (r.rc == 0) {
            BridgeStore.saveLastAuto(app, pick.line);
            Notifications.notify(app, "Tor 自动切桥", "已应用 " + type + " 桥：" + pick.endpoint());
        }
    }
}
