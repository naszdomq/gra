package pl.maciek.sluchacz;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import java.io.IOException;
import java.util.List;

/** Co pół godziny zagląda, czy ktoś z ulubionych zaczął live'a. Po kilka osób naraz i bez konta. */
public final class FavJob extends JobService {
    private static final int ID = 7;
    private volatile boolean stop;

    static void plan(Context c) {
        try {
            JobScheduler s = c.getSystemService(JobScheduler.class);
            if (!Store.on(c, "powiadom") || Store.favs(c).isEmpty()) { s.cancel(ID); return; }
            if (s.getPendingJob(ID) != null) return;
            s.schedule(new JobInfo.Builder(ID, new ComponentName(c, FavJob.class)).setPeriodic(30 * 60_000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setRequiresBatteryNotLow(true).build());
        } catch (RuntimeException e) { State.log("powiadomienia: " + e); }
    }

    @Override public boolean onStartJob(JobParameters p) {
        stop = false;
        new Thread(() -> {
            try { look(); } catch (RuntimeException e) { State.log("powiadomienia: " + e); }
            jobFinished(p, false);
        }).start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters p) { stop = true; return false; }

    private void look() {
        Store.init(this);
        SharedPreferences pr = Store.prefs(this);
        List<String> f = Store.favs(this);
        if (f.isEmpty()) return;
        int at = pr.getInt("kolej", 0);
        for (int k = 0; k < Math.min(5, f.size()) && !stop; k++) {
            String u = f.get((at + k) % f.size()), key = "zywy_" + u;
            try {
                Info i = Resolver.info(u, false, false);
                if (i.live && !pr.getBoolean(key, true)) tell(i);
                pr.edit().putBoolean(key, i.live).apply();
            } catch (LiveException e) { pr.edit().putBoolean(key, false).apply();
            } catch (IOException e) { State.log("powiadomienia: " + e); break; } // TikTok nie chce: odpuszczamy do następnego razu
            try { Thread.sleep(1500); } catch (InterruptedException e) { return; }
        }
        pr.edit().putInt("kolej", (at + 5) % f.size()).apply();
    }

    private void tell(Info i) {
        NotificationManager m = getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel("live", "Ulubieni na żywo", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(this, MainActivity.class).setAction(MainActivity.LISTEN).putExtra("target", i.user).setData(Uri.parse("sluchacz:" + i.user));
        m.notify(i.user, 1, new Notification.Builder(this, "live").setSmallIcon(R.drawable.i_play)
                .setContentTitle(i.name() + " nadaje").setContentText(i.title.isEmpty() ? "Dotknij, żeby słuchać" : i.title).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build());
    }
}
