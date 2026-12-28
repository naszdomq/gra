package pl.maciek.sluchacz;

import android.content.Context;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    static final int BG = 0xFF101418, CARD = 0xFF1B2229, SOFT = 0xFF303A42, TEXT = 0xFFF1F5F4, DIM = 0xFFA3B0B5,
            GREEN = 0xFF4FD1A5, RED = 0xFFFF8A80;

    static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
    static GradientDrawable round(Context c, int color) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(c, 14)); return d;
    }
    static RippleDrawable touch(Context c, int color) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(c, color), null);
    }
    static TextView text(Context c, String s, int size, int color) {
        TextView t = new TextView(c); t.setText(s); t.setTextSize(size); t.setTextColor(color);
        t.setPadding(0, dp(c, 2), 0, dp(c, 2)); return t;
    }
    static TextView lines(TextView t, int n) { t.setMaxLines(n); t.setEllipsize(TextUtils.TruncateAt.END); return t; }
    static Button button(Context c, String s, int bg, int fg) {
        Button b = new Button(c); b.setText(s); b.setAllCaps(false); b.setTextSize(16); b.setTextColor(fg);
        b.setBackground(touch(c, bg)); b.setStateListAnimator(null); b.setMinHeight(dp(c, 52));
        b.setPadding(dp(c, 8), 0, dp(c, 8), 0); b.setMaxLines(2); return b;
    }
    static LinearLayout column(Context c) { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }
    static LinearLayout card(Context c) {
        LinearLayout l = column(c); l.setBackground(round(c, CARD)); int p = dp(c, 14); l.setPadding(p, p, p, p); return l;
    }
    /** Przyciski obok siebie, równej szerokości. */
    static LinearLayout row(Context c, View... v) {
        LinearLayout r = new LinearLayout(c);
        for (int i = 0; i < v.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (i > 0) p.leftMargin = dp(c, 8);
            v[i].setMinimumHeight(dp(c, 52)); r.addView(v[i], p);
        }
        return r;
    }
    static LinearLayout.LayoutParams gap(Context c, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(c, top); return p;
    }
    static <T extends View> T clip(T v, boolean circle) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View x, Outline o) {
                if (circle) o.setOval(0, 0, x.getWidth(), x.getHeight());
                else o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), dp(x.getContext(), 12));
            }
        });
        v.setClipToOutline(true); return v;
    }
    static ImageView picture(Context c, boolean circle) {
        ImageView i = clip(new ImageView(c), circle);
        i.setScaleType(ImageView.ScaleType.CENTER_CROP); i.setBackgroundColor(SOFT); return i;
    }
    /** Zmienia tekst tylko wtedy, gdy trzeba, żeby ekran nie przerysowywał się bez powodu. */
    static void set(TextView t, String s) { if (!s.contentEquals(t.getText())) t.setText(s); }
    static void see(View v, boolean on) { int x = on ? View.VISIBLE : View.GONE; if (v.getVisibility() != x) v.setVisibility(x); }
    private Ui() {}
}
