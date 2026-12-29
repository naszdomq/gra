package pl.maciek.sluchacz;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Kolory, kształty i drobne klocki. Bursztynowy = „kliknij”, miętowy = „na żywo”, czerwony = błąd. */
final class Ui {
    static final int BG = 0xFF0E1220, CARD = 0xFF171D2F, SOFT = 0xFF252D45, TEXT = 0xFFF4EFE6, DIM = 0xFFA9B0C4,
            AMBER = 0xFFFFB65C, INK = 0xFF241603, LIVE = 0xFF62DDB0, RED = 0xFFFF9C90;
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
    static GradientDrawable round(Context c, int color, int r) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(c, r)); return d;
    }
    static RippleDrawable touch(Context c, int color, int r) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(c, color, r), round(c, 0xFFFFFFFF, r));
    }
    static TextView text(Context c, String s, int size, int color) {
        TextView t = new TextView(c); t.setText(s); t.setTextSize(size); t.setTextColor(color); return t;
    }
    static TextView head(Context c, String s, int size) {
        TextView t = text(c, s, size, TEXT); t.setTypeface(size >= 20 ? Typeface.DEFAULT_BOLD : MEDIUM);
        if (Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true);
        return t;
    }
    static TextView lines(TextView t, int n) { t.setMaxLines(n); t.setEllipsize(TextUtils.TruncateAt.END); return t; }
    /** Główny przycisk ekranu: jeden, bursztynowy. */
    static Button main(Context c, String s) { return button(c, s, AMBER, INK); }
    static Button soft(Context c, String s) { return button(c, s, SOFT, TEXT); }
    private static Button button(Context c, String s, int bg, int fg) {
        Button b = new Button(c); b.setText(s); b.setAllCaps(false); b.setTextSize(17); b.setTypeface(MEDIUM); b.setTextColor(fg);
        b.setBackground(touch(c, bg, 16)); b.setStateListAnimator(null); b.setMinHeight(dp(c, 56)); b.setMinimumHeight(dp(c, 56));
        b.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6)); return press(b);
    }
    /** Przycisk lekko ugina się pod palcem. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    static <T extends View> T press(T v) {
        v.setOnTouchListener((x, e) -> {
            int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) x.animate().scaleX(.96f).scaleY(.96f).setDuration(70).start();
            else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) x.animate().scaleX(1).scaleY(1).setDuration(120).start();
            return false;
        });
        return v;
    }
    static ImageButton icon(Context c, int res, String say, int tint, int bg) {
        ImageButton b = new ImageButton(c); b.setImageResource(res); b.setImageTintList(ColorStateList.valueOf(tint));
        b.setBackground(touch(c, bg, 100)); b.setContentDescription(say); b.setScaleType(ImageView.ScaleType.CENTER); return b;
    }
    static void icon(ImageButton b, int res, String say) {
        if (say.contentEquals(String.valueOf(b.getContentDescription()))) return;
        b.setImageResource(res); b.setContentDescription(say);
    }
    static LinearLayout column(Context c) { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }
    static LinearLayout line(Context c) { LinearLayout l = new LinearLayout(c); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    static LinearLayout card(Context c) {
        LinearLayout l = column(c); l.setBackground(round(c, CARD, 16)); int p = dp(c, 16); l.setPadding(p, p, p, p); return l;
    }
    static LinearLayout.LayoutParams gap(Context c, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(c, top); return p;
    }
    static LinearLayout.LayoutParams box(Context c, int w, int h, int left) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(c, w), dp(c, h)); p.leftMargin = dp(c, left); return p;
    }
    static LinearLayout.LayoutParams wide(Context c, int left) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1); p.leftMargin = dp(c, left); return p;
    }
    static LinearLayout.LayoutParams gapLeft(Context c, int left) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2); p.leftMargin = dp(c, left); return p;
    }
    static <T extends View> T clip(T v, int r) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View x, Outline o) { o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), dp(x.getContext(), r)); }
        });
        v.setClipToOutline(true); return v;
    }
    static ImageView picture(Context c, int r) {
        ImageView i = clip(new ImageView(c), r);
        i.setScaleType(ImageView.ScaleType.CENTER_CROP); i.setBackgroundColor(SOFT);
        i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); return i;
    }
    static TextView badge(Context c) {
        TextView t = text(c, "NA ŻYWO", 11, LIVE); t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setBackground(round(c, 0x2962DDB0, 6)); t.setPadding(dp(c, 7), dp(c, 2), dp(c, 7), dp(c, 2)); return t;
    }
    /** Zmienia tekst tylko wtedy, gdy trzeba, żeby ekran nie przerysowywał się bez powodu. */
    static void set(TextView t, String s) { if (!s.contentEquals(t.getText())) t.setText(s); }
    static void see(View v, boolean on) { int x = on ? View.VISIBLE : View.GONE; if (v.getVisibility() != x) v.setVisibility(x); }
    private Ui() {}
}
