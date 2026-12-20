package dev.lcs.torautobridge;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

public class AlarmScheduler {
    public static final String ACTION_FETCH = "dev.lcs.torautobridge.FETCH";
    public static final String ACTION_UPDATED = "dev.lcs.torautobridge.UPDATED";
    private static final int REQUEST_CODE = 1001;

    public static void schedule(Context context, int minutes) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        Intent intent = new Intent(context, FetchReceiver.class);
        intent.setAction(ACTION_FETCH);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags);

        am.cancel(pi);
        if (minutes > 0) {
            long interval = minutes * 60_000L;
            long first = SystemClock.elapsedRealtime() + interval;
            am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP, first, interval, pi);
        }
    }

    public static void reschedule(Context context) {
        schedule(context, BridgeStore.loadIntervalMinutes(context));
    }
}
