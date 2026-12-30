package app.kindesk;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small helpers so every screen uses the same Kindesk colours and shapes. */
final class Ui {

    static final int VIOLET = 0xFF7E3BED;
    static final int TEAL = 0xFFC6FF34; // lime accent: small badges and highlights, always with dark text, never on white
    static final int LIME = TEAL;
    static final int INK = 0xFF14112E;
    static final int PAPER = 0xFFFFFFFF;
    static final int MUTED = 0xFF4B4766;
    static final int SOFT = 0xFFECEAF6;

    private Ui() {
    }

    /**
     * Android 15+ draws apps behind the status and navigation bars ("edge to edge"). This keeps every screen's
     * content clear of those bars and of the on-screen keyboard, and colours the bar areas to match.
     */
    static void fitSystemBars(android.app.Activity a, int barColor) {
        fitSystemBars(a, barColor, barColor);
    }

    /** Like above, with one colour behind the status bar (top) and another behind the navigation bar (bottom). */
    static void fitSystemBars(android.app.Activity a, int barColor, int bottomColor) {
        android.view.View content = a.findViewById(android.R.id.content);
        if (content == null) return;
        android.view.View decor = a.getWindow().getDecorView();
        decor.setBackgroundColor(barColor);
        boolean dark = android.graphics.Color.luminance(barColor) < 0.5f;
        boolean darkBottom = android.graphics.Color.luminance(bottomColor) < 0.5f;
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController wic = a.getWindow().getInsetsController();
            if (wic != null) {
                int ls = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
                int ln = android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                wic.setSystemBarsAppearance((dark ? 0 : ls) | (darkBottom ? 0 : ln), ls | ln);
            }
        } else {
            // Android 8-10: dark status and navigation icons on light bars, so Back and Home stay visible.
            int f = decor.getSystemUiVisibility()
                    & ~(android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            if (!dark) f |= android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (!darkBottom) f |= android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            decor.setSystemUiVisibility(f);
        }
        final int top = barColor;
        final int bottom = bottomColor;
        content.setOnApplyWindowInsetsListener((v, insets) -> {
            int l;
            int t;
            int r;
            int b;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(android.view.WindowInsets.Type.ime());
                l = bars.left;
                t = bars.top;
                r = bars.right;
                b = Math.max(bars.bottom, ime.bottom);
            } else {
                l = insets.getSystemWindowInsetLeft();
                t = insets.getSystemWindowInsetTop();
                r = insets.getSystemWindowInsetRight();
                b = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(l, t, r, b);
            if (top != bottom) {
                final int topH = t;
                decor.setBackground(new android.graphics.drawable.Drawable() {
                    private final android.graphics.Paint p = new android.graphics.Paint();

                    @Override
                    public void draw(android.graphics.Canvas c) {
                        android.graphics.Rect bnd = getBounds();
                        p.setColor(bottom);
                        c.drawRect(bnd.left, bnd.top, bnd.right, bnd.bottom, p);
                        p.setColor(top);
                        c.drawRect(bnd.left, bnd.top, bnd.right, bnd.top + topH, p);
                    }

                    @Override
                    public void setAlpha(int alpha) {
                    }

                    @Override
                    public void setColorFilter(android.graphics.ColorFilter cf) {
                    }

                    @Override
                    public int getOpacity() {
                        return android.graphics.PixelFormat.OPAQUE;
                    }
                });
            }
            return insets;
        });
        content.requestApplyInsets();
    }

    static int dp(Context c, float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, c.getResources().getDisplayMetrics()));
    }

    static LinearLayout column(Context c) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, 24);
        col.setPadding(p, p, p, p);
        col.setBackgroundColor(PAPER);
        return col;
    }

    static TextView text(Context c, String value, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static TextView centered(Context c, String value, float sp, int color, boolean bold) {
        TextView t = text(c, value, sp, color, bold);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    static Button button(Context c, String label, boolean primary) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        b.setTextColor(primary ? PAPER : VIOLET);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setStateListAnimator(null);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(c, 16));
        bg.setColor(primary ? VIOLET : SOFT);
        b.setBackground(bg);
        int p = dp(c, 14);
        b.setPadding(p, p, p, p);
        return b;
    }

    static EditText input(Context c, String hint, int inputType) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setInputType(inputType);
        e.setSingleLine(true);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        e.setTextColor(INK);
        return e;
    }

    /** A card-like box for showing the address and code. */
    static GradientDrawable card(Context c) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(c, 20));
        bg.setColor(0xFFFFFFFF);
        bg.setStroke(dp(c, 1), 0xFFE4E1F2);
        return bg;
    }

    static final int LINE = 0xFFE4E1F2;
    static final int PALE = 0xFFE2D6FB;

    /**
     * Design E page header: purple, rounded at the bottom, with a back button, a title and a short line under it.
     */
    static LinearLayout header(android.app.Activity a, String title, String subtitle) {
        LinearLayout h = new LinearLayout(a);
        h.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(VIOLET);
        float r = dp(a, 32);
        bg.setCornerRadii(new float[]{0, 0, 0, 0, r, r, r, r});
        h.setBackground(bg);
        h.setPadding(dp(a, 16), dp(a, 12), dp(a, 20), dp(a, 22));
        TextView back = centered(a, "←", 20, 0xFFFFFFFF, true);
        GradientDrawable bb = new GradientDrawable();
        bb.setShape(GradientDrawable.OVAL);
        bb.setColor(0x26FFFFFF);
        back.setBackground(bb);
        back.setContentDescription("Back");
        back.setOnClickListener(v -> a.finish());
        h.addView(back, new LinearLayout.LayoutParams(dp(a, 40), dp(a, 40)));
        TextView t = text(a, title, 26, 0xFFFFFFFF, true);
        h.addView(t, wide(a, 12));
        if (subtitle != null && !subtitle.isEmpty()) {
            h.addView(text(a, subtitle, 14, PALE, false), wide(a, 2));
        }
        return h;
    }

    /** A white rounded card with a thin border. */
    static LinearLayout box(Context c) {
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFFFFFFF);
        g.setCornerRadius(dp(c, 20));
        g.setStroke(dp(c, 1), LINE);
        b.setBackground(g);
        int p = dp(c, 16);
        b.setPadding(p, p, p, p);
        return b;
    }

    /** Gives a text field the design E look (white, rounded, thin border) for use on a page. */
    static EditText boxed(EditText e) {
        Context c = e.getContext();
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFFAF9FE);
        g.setCornerRadius(dp(c, 14));
        g.setStroke(dp(c, 1), LINE);
        e.setBackground(g);
        e.setHintTextColor(0xFF9C98B5);
        e.setPadding(dp(c, 14), dp(c, 13), dp(c, 14), dp(c, 13));
        return e;
    }

    /** One part of a two- or three-part switch (Schedule | History | Account). */
    static TextView segment(Context c, String label, boolean on) {
        TextView t = centered(c, label, 15, on ? VIOLET : MUTED, on);
        t.setPadding(dp(c, 8), dp(c, 10), dp(c, 8), dp(c, 10));
        if (on) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(0xFFFFFFFF);
            g.setCornerRadius(dp(c, 11));
            t.setBackground(g);
            t.setElevation(dp(c, 1));
        }
        return t;
    }

    static LinearLayout segments(Context c) {
        LinearLayout s = new LinearLayout(c);
        GradientDrawable g = new GradientDrawable();
        g.setColor(SOFT);
        g.setCornerRadius(dp(c, 14));
        s.setBackground(g);
        int p = dp(c, 4);
        s.setPadding(p, p, p, p);
        return s;
    }

    static LinearLayout.LayoutParams wide(Context c, int topMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, topMarginDp);
        return lp;
    }
}
