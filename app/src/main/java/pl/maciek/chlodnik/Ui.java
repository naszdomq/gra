package pl.maciek.chlodnik;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Calendar;
import java.util.Locale;

import pl.maciek.chlodnik.core.Diagnoser;

/** Klocki widoku: kolory, teksty, przyciski, karty i wykres. */
final class Ui {
    static final int BG = 0xFF1B1420, CARD = 0xFF2A2030, RAISED = 0xFF3A2D42, TEXT = 0xFFF7EEF2, DIM = 0xFFC8B8C3,
            PINK = 0xFFF26B8A, COLD = 0xFF8FD3C1, WARM = 0xFFF5B35C, HOT = 0xFFFF6B4A;

    interface OnSet { void set(boolean on); }

    private final Context c;

    Ui(Context c) { this.c = c; }

    static int heat(double t) { return t >= Diagnoser.HOT ? HOT : t >= Diagnoser.WARM ? WARM : COLD; }

    static String deg(double t) { return String.format(new Locale("pl"), "%.1f°", t); }

    int dp(int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout.LayoutParams gap(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(top);
        return p;
    }

    LinearLayout card(int border) {
        LinearLayout l = column();
        l.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable g = shape(CARD, 18);
        if (border != 0) g.setStroke(dp(2), border);
        l.setBackground(g);
        return l;
    }

    TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.12f);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    Button button(String s, boolean main, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(18);
        b.setMinHeight(dp(56));
        b.setGravity(Gravity.CENTER);
        b.setStateListAnimator(null);
        style(b, main);
        b.setOnClickListener(l);
        return b;
    }

    void style(Button b, boolean main) {
        b.setTextColor(main ? 0xFF2A0B15 : TEXT);
        b.setBackground(ripple(shape(main ? PINK : RAISED, 14)));
    }

    /** Tytuł i mniejszy opis w jednym tekście. */
    private static CharSequence label(String s, String why) {
        SpannableStringBuilder t = new SpannableStringBuilder(s);
        if (why.isEmpty()) return t;
        t.append("\n").append(why);
        t.setSpan(new RelativeSizeSpan(0.84f), s.length(), t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setSpan(new ForegroundColorSpan(DIM), s.length(), t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return t;
    }

    /** Wiersz listy, który po stuknięciu coś otwiera. */
    TextView row(String s, String why, View.OnClickListener l) {
        TextView t = text("", 18, TEXT, false);
        t.setText(label(s, why));
        t.setMinHeight(dp(56));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(0, dp(14), 0, dp(14));
        t.setCompoundDrawablePadding(dp(16));
        t.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, c.getDrawable(R.drawable.ic_next), null);
        t.setCompoundDrawableTintList(ColorStateList.valueOf(DIM));
        t.setBackground(ripple(null));
        t.setOnClickListener(l);
        return t;
    }

    /** Przełącznik z opisem w jednym polu: większy cel dla palca i jedna wypowiedź TalkBacka. */
    Switch toggle(String s, String why, boolean on, OnSet l) {
        Switch w = new Switch(c);
        w.setText(label(s, why));
        w.setTextSize(18);
        w.setTextColor(TEXT);
        w.setLineSpacing(0, 1.12f);
        w.setSwitchPadding(dp(16));
        w.setPadding(0, dp(14), 0, dp(14));
        w.setMinHeight(dp(56));
        w.setChecked(on);
        w.setOnCheckedChangeListener((v, now) -> l.set(now));
        return w;
    }

    static void enable(View v, boolean on) {
        v.setEnabled(on);
        v.setAlpha(on ? 1 : 0.5f);
    }

    /** Tytuł ekranu ze strzałką wstecz. Gest i przycisk systemu działają tak samo. */
    LinearLayout header(Activity a, String s) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton b = new ImageButton(c);
        b.setImageResource(R.drawable.ic_back);
        b.setContentDescription("Wróć");
        b.setBackground(ripple(null));
        b.setOnClickListener(v -> a.finish());
        b.setPaddingRelative(0, dp(12), dp(24), dp(12)); // strzałka równa się z tekstem niżej, a pole dotyku zostaje duże
        l.addView(b, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView t = text(s, 28, TEXT, true);
        t.setAccessibilityHeading(true);
        l.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        return l;
    }

    TextView heading(String s) {
        TextView t = text(s, 20, TEXT, true);
        t.setAccessibilityHeading(true);
        return t;
    }

    View line() {
        View v = new View(c);
        v.setBackgroundColor(RAISED);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        return v;
    }

    /** Przewijana strona, która omija paski systemu i wycięcie także przy rysowaniu od krawędzi do krawędzi. */
    ScrollView page(LinearLayout content) {
        ScrollView s = new ScrollView(c);
        s.setFillViewport(true);
        s.setFitsSystemWindows(true);
        s.setBackgroundColor(BG);
        s.setDefaultFocusHighlightEnabled(false); // strona bez przycisków sama dostaje fokus i szarzeje
        s.addView(content);
        return s;
    }

    /** Wiersz, który po stuknięciu rozwija szczegóły. */
    TextView expander(String s, boolean open, View.OnClickListener l) {
        TextView t = text(s, 17, TEXT, true);
        t.setMinHeight(dp(48));
        t.setGravity(Gravity.CENTER_VERTICAL);
        Drawable d = c.getDrawable(open ? R.drawable.ic_collapse : R.drawable.ic_expand);
        t.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, d, null);
        t.setCompoundDrawableTintList(ColorStateList.valueOf(DIM));
        t.setStateDescription(open ? "rozwinięte" : "zwinięte");
        t.setBackground(ripple(null));
        t.setOnClickListener(l);
        return t;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private Drawable ripple(Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, content == null ? shape(0xFFFFFFFF, 14) : null);
    }

    /** Temperatura z doby: 96 kwadransów, ostatni to teraz. Brak zapisu zostaje przerwą. */
    static final class Chart extends View {
        private static final long DAY = 24 * 3600_000L;
        private final double[] v;
        private final long now = System.currentTimeMillis();
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG),
                grid = new Paint(), limit = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        private double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        private int top;

        static boolean any(double[] v) {
            for (double x : v) if (!Double.isNaN(x)) return true;
            return false;
        }

        Chart(Context c, double[] temps) {
            super(c);
            v = temps;
            d = getResources().getDisplayMetrics().density;
            int warm = 0;
            for (int i = 0; i < v.length; i++) {
                if (Double.isNaN(v[i])) continue;
                lo = Math.min(lo, v[i]);
                if (v[i] > hi) { hi = v[i]; top = i; }
                if (v[i] >= Diagnoser.WARM) warm++;
            }
            setContentDescription("Wykres temperatury z ostatniej doby. Najniżej " + deg(lo) + ", najwyżej " + deg(hi)
                    + (warm > 0 ? ". Kwadranse z temperaturą 39° lub wyższą: " + warm + "." : ". Ani razu 39°."));
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(2.5f * d);
            line.setStrokeCap(Paint.Cap.ROUND);
            grid.setColor(RAISED);
            grid.setStrokeWidth(d);
            limit.setColor(WARM);
            limit.setStyle(Paint.Style.STROKE);
            limit.setStrokeWidth(d);
            limit.setPathEffect(new DashPathEffect(new float[]{5 * d, 5 * d}, 0));
            label.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12, getResources().getDisplayMetrics()));
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), Math.round(150 * d + 3 * label.getTextSize()));
        }

        @Override
        protected void onDraw(Canvas c) {
            float text = label.getTextSize(), left = label.measureText("39°") + 8 * d, right = getWidth() - 6 * d,
                    y0 = text + 10 * d, y1 = getHeight() - text - 10 * d;
            double min = Math.min(30, Math.floor(lo) - 1), max = Math.max(42, Math.ceil(hi) + 1);
            label.setColor(DIM);
            label.setTextAlign(Paint.Align.LEFT);
            c.drawText(Math.round(min) + "°", 0, y1 + text * 0.35f, label);
            c.drawLine(left, y1, right, y1, grid);
            Calendar k = Calendar.getInstance();
            k.setTimeInMillis(now);
            k.set(Calendar.MINUTE, 0);
            k.set(Calendar.SECOND, 0);
            for (int i = 0; i < 25; i++, k.add(Calendar.HOUR_OF_DAY, -1)) {
                int hour = k.get(Calendar.HOUR_OF_DAY);
                float x = right - (now - k.getTimeInMillis()) / (float) DAY * (right - left);
                if (hour % 6 != 0 || x < left) continue;
                String s = hour + ":00";
                float half = label.measureText(s) / 2;
                c.drawLine(x, y0, x, y1, grid);
                c.drawText(s, Math.max(left, Math.min(x - half, getWidth() - 2 * half)), getHeight() - 3 * d, label);
            }
            float warm = y(Diagnoser.WARM, min, max, y0, y1);
            c.drawLine(left, warm, right, warm, limit);
            label.setColor(WARM);
            c.drawText("39°", 0, warm + text * 0.35f, label);
            for (int i = 0; i < v.length; i++) {
                if (Double.isNaN(v[i])) continue;
                float x = x(i, left, right), y = y(v[i], min, max, y0, y1);
                boolean before = i > 0 && !Double.isNaN(v[i - 1]), after = i + 1 < v.length && !Double.isNaN(v[i + 1]);
                if (before) {
                    line.setColor(heat(Math.max(v[i], v[i - 1])));
                    c.drawLine(x(i - 1, left, right), y(v[i - 1], min, max, y0, y1), x, y, line);
                } else if (!after) {
                    dot.setColor(heat(v[i]));
                    c.drawCircle(x, y, 2 * d, dot);
                }
            }
            float x = x(top, left, right), y = y(hi, min, max, y0, y1);
            dot.setColor(heat(hi));
            c.drawCircle(x, y, 4 * d, dot);
            String s = deg(hi);
            float w = label.measureText(s);
            label.setColor(TEXT);
            c.drawText(s, Math.max(left, Math.min(x - w / 2, getWidth() - w)), y - 9 * d, label);
        }

        private float x(int i, float left, float right) { return left + (i + 0.5f) / v.length * (right - left); }

        private static float y(double t, double min, double max, float y0, float y1) { return (float) (y1 - (t - min) / (max - min) * (y1 - y0)); }
    }
}
