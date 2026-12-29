package pl.maciek.sluchacz;

import android.content.Context;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Jedna osoba na liście. Odświeża się w miejscu, więc lista nie skacze pod palcem. */
final class Row {
    interface Tap { void on(String user); }
    final LinearLayout view;
    private final ImageView face;
    private final TextView name, badge, meta, title;
    private final ImageButton play;

    Row(Context c, String user, Tap look, Tap listen) {
        view = Ui.line(c);
        view.setBackground(Ui.touch(c, Ui.CARD, 16));
        int p = Ui.dp(c, 12); view.setPadding(p, p, p, p); view.setMinimumHeight(Ui.dp(c, 76));
        face = Ui.picture(c, 26);
        view.addView(face, Ui.box(c, 52, 52, 0));
        LinearLayout t = Ui.column(c), m = Ui.line(c);
        name = Ui.lines(Ui.text(c, "@" + user, 17, Ui.TEXT), 1); name.setTypeface(Ui.MEDIUM);
        badge = Ui.badge(c); badge.setVisibility(View.GONE);
        meta = Ui.lines(Ui.text(c, "Sprawdzam…", 13, Ui.DIM), 2);
        title = Ui.lines(Ui.text(c, "", 14, Ui.DIM), 1); title.setVisibility(View.GONE);
        m.addView(badge);
        LinearLayout.LayoutParams mp = Ui.wide(c, 0); m.addView(meta, mp);
        t.addView(name); t.addView(m, Ui.gap(c, 3)); t.addView(title, Ui.gap(c, 3));
        view.addView(t, Ui.wide(c, 12));
        play = Ui.icon(c, R.drawable.i_play, "Słuchaj: " + user, Ui.INK, Ui.AMBER); play.setVisibility(View.GONE);
        view.addView(play, Ui.box(c, 48, 48, 12));
        view.setOnClickListener(v -> look.on(user));
        play.setOnClickListener(v -> listen.on(user));
    }
    void update(Info i) {
        if (i == null) return;
        boolean live = i.live;
        Ui.set(name, i.name());
        Ui.see(badge, live);
        String m = live && !i.locked ? i.people() : i.meta();
        Ui.set(meta, m); meta.setPadding(live ? Ui.dp(view.getContext(), 8) : 0, 0, 0, 0);
        Ui.set(title, i.title); Ui.see(title, live && !i.title.isEmpty());
        Ui.see(play, live && !i.locked || i.error);
        face.setAlpha(live || i.error ? 1 : .55f);
        if (live) {
            android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
            ring.setShape(android.graphics.drawable.GradientDrawable.OVAL); ring.setStroke(Ui.dp(view.getContext(), 2), Ui.LIVE);
            face.setForeground(ring);
        } else face.setForeground(null);
        Pics.show(face, i.avatar, 160);
        view.setContentDescription("Podgląd: " + i.name() + ", " + (live ? "na żywo, " : "") + m);
    }
}
