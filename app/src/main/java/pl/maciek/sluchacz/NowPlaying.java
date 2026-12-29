package pl.maciek.sluchacz;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Duży ekran „Teraz gra”: sterowanie, minutnik i zużycie danych. */
final class NowPlaying {
    interface Host { void send(String action, int minutes); void next(); void favsChanged(); }
    final FrameLayout view;
    private final Context c;
    private final ImageView cover;
    private final TextView who, title, status, sleep, data;
    private final ImageButton star, pause, next;
    private final Button[] times = new Button[4];
    private static final int[] MIN = {0, 15, 30, 60};
    private boolean open;

    NowPlaying(Context c, Host host) {
        this.c = c;
        view = new FrameLayout(c);
        view.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF232B4A, Ui.BG, Ui.BG})); view.setVisibility(View.GONE); view.setClickable(true);
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityPaneTitle("Teraz gra");
        LinearLayout root = Ui.column(c); int p = Ui.dp(c, 20); root.setPadding(p, Ui.dp(c, 8), p, Ui.dp(c, 24));
        LinearLayout top = Ui.line(c);
        ImageButton down = Ui.icon(c, R.drawable.i_down, "Zwiń", Ui.TEXT, 0); down.setOnClickListener(v -> hide());
        star = Ui.icon(c, R.drawable.i_star, "", Ui.AMBER, 0);
        star.setOnClickListener(v -> { Store.toggle(c, State.user); update(); host.favsChanged(); });
        TextView t = Ui.text(c, "Teraz gra", 15, Ui.DIM); t.setGravity(Gravity.CENTER);
        top.addView(down, Ui.box(c, 48, 48, 0)); top.addView(t, Ui.wide(c, 0)); top.addView(star, Ui.box(c, 48, 48, 0));
        root.addView(top);
        cover = Ui.picture(c, 24);
        int h = Math.min(320, Math.max(150, (int) (c.getResources().getConfiguration().screenHeightDp * .34f)));
        root.addView(cover, Ui.gap(c, 12)); cover.getLayoutParams().height = Ui.dp(c, h);
        who = Ui.lines(Ui.head(c, "", 26), 1); who.setGravity(Gravity.CENTER); root.addView(who, Ui.gap(c, 20));
        title = Ui.lines(Ui.text(c, "", 16, Ui.DIM), 2); title.setGravity(Gravity.CENTER); root.addView(title, Ui.gap(c, 4));
        status = Ui.text(c, "", 15, Ui.LIVE); status.setGravity(Gravity.CENTER); status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(status, Ui.gap(c, 8));
        LinearLayout r = new LinearLayout(c); r.setGravity(Gravity.CENTER);
        ImageButton stop = Ui.icon(c, R.drawable.i_stop, "Stop", Ui.TEXT, Ui.SOFT);
        pause = Ui.icon(c, R.drawable.i_pause, "Pauza", Ui.INK, Ui.AMBER);
        next = Ui.icon(c, R.drawable.i_next, "Następny ulubiony", Ui.TEXT, Ui.SOFT);
        pause.setScaleX(1); pause.setPadding(0, 0, 0, 0);
        stop.setOnClickListener(v -> { hide(); host.send(PlayerService.STOP, 0); });
        pause.setOnClickListener(v -> host.send(PlayerService.TOGGLE, 0));
        next.setOnClickListener(v -> host.next());
        r.addView(stop, Ui.box(c, 60, 60, 0)); r.addView(pause, Ui.box(c, 84, 84, 26)); r.addView(next, Ui.box(c, 60, 60, 26));
        root.addView(r, Ui.gap(c, 20));

        LinearLayout box = Ui.card(c), head = Ui.line(c);
        ImageView moon = new ImageView(c); moon.setImageResource(R.drawable.i_moon); moon.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.AMBER));
        head.addView(moon, Ui.box(c, 24, 24, 0));
        sleep = Ui.text(c, "", 16, Ui.TEXT); sleep.setTypeface(Ui.MEDIUM); head.addView(sleep, Ui.wide(c, 10));
        box.addView(head);
        LinearLayout row = new LinearLayout(c);
        for (int i = 0; i < 4; i++) {
            int m = MIN[i];
            Button b = times[i] = Ui.soft(c, m == 0 ? "Bez" : m + " min"); b.setTextSize(15); b.setPadding(0, 0, 0, 0);
            b.setMinHeight(Ui.dp(c, 48)); b.setMinimumHeight(Ui.dp(c, 48)); b.setMinWidth(0); b.setMinimumWidth(0);
            b.setContentDescription(m == 0 ? "Bez minutnika" : "Wyłącz za " + m + " minut");
            b.setOnClickListener(v -> host.send(PlayerService.SLEEP, m));
            LinearLayout.LayoutParams q = Ui.wide(c, i == 0 ? 0 : 8); row.addView(b, q);
        }
        box.addView(row, Ui.gap(c, 12));
        root.addView(box, Ui.gap(c, 24));
        data = Ui.text(c, "", 14, Ui.DIM); data.setGravity(Gravity.CENTER); root.addView(data, Ui.gap(c, 14));
        ScrollView s = new ScrollView(c); s.addView(root); s.setVerticalScrollBarEnabled(false);
        view.addView(s, new FrameLayout.LayoutParams(-1, -1));
    }
    boolean shown() { return open; }
    void show() {
        if (open || !State.active) return;
        open = true; chosen = -1; update();
        view.animate().cancel(); view.setVisibility(View.VISIBLE); view.setAlpha(0); view.setTranslationY(Ui.dp(c, 120));
        view.animate().alpha(1).translationY(0).setDuration(190).setInterpolator(new DecelerateInterpolator(2)).withEndAction(null).start();
    }
    void hide() {
        if (!open) return;
        open = false;
        view.animate().alpha(0).translationY(Ui.dp(c, 120)).setDuration(150).withEndAction(() -> { if (!open) view.setVisibility(View.GONE); }).start();
    }
    private int chosen = -1;
    void update() {
        if (!open) return;
        if (!State.active) { hide(); return; }
        Info i = State.info; String u = State.user;
        Ui.set(who, i != null ? i.name() : u.isEmpty() ? "Live" : "@" + u);
        Ui.set(title, i == null ? "" : i.title); Ui.see(title, title.length() > 0);
        Pics.show(cover, i == null ? "" : i.art(), 720);
        Ui.set(status, MainActivity.status(c));
        status.setTextColor(State.playing ? Ui.LIVE : Ui.DIM);
        Ui.icon(pause, State.paused ? R.drawable.i_play : R.drawable.i_pause, State.paused ? "Wznów" : "Pauza");
        boolean fav = State.favs.contains(u);
        Ui.icon(star, fav ? R.drawable.i_star_on : R.drawable.i_star, fav ? "Usuń z ulubionych" : "Dodaj do ulubionych"); star.setEnabled(!u.isEmpty());
        boolean other = false; for (String f : State.favs) other |= !f.equals(u);
        next.setEnabled(other); next.setAlpha(other ? 1 : .35f);
        long left = State.sleepAt == 0 ? 0 : Math.max(0, State.sleepAt - SystemClock.elapsedRealtime());
        Ui.set(sleep, left == 0 ? "Minutnik snu" : "Ucichnie za " + (left + 59_999) / 60_000 + " min");
        int now = left == 0 ? 0 : State.sleepMin;
        if (now != chosen) {
            chosen = now;
            for (int k = 0; k < 4; k++) {
                boolean on = MIN[k] == now;
                times[k].setBackground(Ui.touch(c, on ? Ui.AMBER : Ui.SOFT, 16)); times[k].setTextColor(on ? Ui.INK : Ui.TEXT); times[k].setSelected(on);
            }
        }
        double mb = State.bytes.get() / 1e6, h = (SystemClock.elapsedRealtime() - State.startedAt) / 3.6e6;
        boolean mobile = c.getSystemService(android.net.ConnectivityManager.class).isActiveNetworkMetered();
        String s = (mobile ? "Dane komórkowe" : "Wi-Fi") + String.format(new java.util.Locale("pl"), " · %.1f MB", mb);
        if (h > .03) s += String.format(new java.util.Locale("pl"), ", ok. %.0f MB na godzinę", mb / h);
        if (State.sawVideo) s += "\nTen live zużywa więcej internetu.";
        Ui.set(data, s);
        data.setTextColor(mobile && State.sawVideo ? Ui.RED : Ui.DIM);
    }
}
