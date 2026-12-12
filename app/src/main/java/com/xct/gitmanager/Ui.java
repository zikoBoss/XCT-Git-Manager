package com.xct.gitmanager;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;


final class Ui {
    
    static final int BG1 = 0xFF050506, BG2 = 0xFF0D0507, BG3 = 0xFF1E050B;
    
    static final int RED = 0xFFFF2D4A, RED2 = 0xFFB3001B;           
    static final int CRIMSON = 0xFFE11D48, CRIMSON2 = 0xFF9F1239;   
    static final int EMBER = 0xFFFF6A3D, EMBER2 = 0xFFC2260C;       
    static final int MAROON = 0xFF7F1D1D, MAROON2 = 0xFF3F0A0A;     
    
    static final int TEXT = 0xFFF6F2F3, MUTED = 0xFFB3A5AB, DIM = 0xFF76666D, STROKE = 0xFF2E1218;
    static final int FIELD = 0xFF0A0507, CARD1 = 0xFF190B0F, CARD2 = 0xFF0C0608, GREEN = 0xFF34D399;

    static final int PRIMARY = 0, CREATE = 1, EMBER_BTN = 2, DANGER = 3, GHOST = 4;

    private final Context c;
    private final float density;

    Ui(Context c) { this.c = c; this.density = c.getResources().getDisplayMetrics().density; }

    int dp(float v) { return (int) (v * density + .5f); }

    GradientDrawable grad(int[] colors, GradientDrawable.Orientation o, float radiusDp, int stroke, float strokeDp) {
        GradientDrawable g = new GradientDrawable(o, colors);
        g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) g.setStroke(Math.max(1, dp(strokeDp)), stroke);
        return g;
    }

    GradientDrawable solid(int color, float radiusDp, int stroke, float strokeDp) {
        return grad(new int[]{color, color}, GradientDrawable.Orientation.LEFT_RIGHT, radiusDp, stroke, strokeDp);
    }

    Drawable rippled(Drawable content, float radiusDp) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(radiusDp));
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, mask);
    }

    LinearLayout.LayoutParams lp(int w, int h, float topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = dp(topDp);
        return p;
    }

    TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    TextView heading(String s) {
        TextView t = text(s, 11, RED, true);
        t.setLetterSpacing(.14f);
        t.setPadding(0, 0, 0, dp(10));
        return t;
    }

    LinearLayout card() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(16), dp(16), dp(16), dp(16));
        l.setBackground(grad(new int[]{CARD1, CARD2}, GradientDrawable.Orientation.TOP_BOTTOM, 18, STROKE, 1));
        return l;
    }

    Button button(String label, int kind) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setTextColor(kind == GHOST ? RED : Color.WHITE);
        b.setStateListAnimator(null);
        b.setElevation(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable g;
        GradientDrawable.Orientation lr = GradientDrawable.Orientation.LEFT_RIGHT;
        switch (kind) {
            case CREATE: g = grad(new int[]{CRIMSON, CRIMSON2}, lr, 14, 0, 0); break;
            case EMBER_BTN: g = grad(new int[]{EMBER, EMBER2}, lr, 14, 0, 0); break;
            case DANGER: g = grad(new int[]{MAROON, MAROON2}, lr, 14, RED2, 1); break;
            case GHOST: g = grad(new int[]{0x14FF2D4A, 0x14FF2D4A}, lr, 14, RED, 1.2f); break;
            default: g = grad(new int[]{RED, RED2}, lr, 14, 0, 0);
        }
        b.setBackground(rippled(g, 14));
        return b;
    }

    EditText field(String hint, boolean password) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(DIM);
        e.setTextColor(TEXT);
        e.setTextSize(14);
        e.setSingleLine(true);
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, solid(FIELD, 12, RED, 1.5f));
        s.addState(new int[]{}, solid(FIELD, 12, STROKE, 1));
        e.setBackground(s);
        if (password) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }

    TextView badge(String s, boolean priv) {
        TextView t = text(s, 9.5f, priv ? Color.WHITE : EMBER, true);
        t.setLetterSpacing(.1f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(9), dp(3), dp(9), dp(3));
        t.setBackground(priv ? grad(new int[]{RED, RED2}, GradientDrawable.Orientation.LEFT_RIGHT, 20, 0, 0)
                : solid(0x1AFF6A3D, 20, EMBER, 1));
        return t;
    }

    Switch toggle(String label, boolean on) {
        Switch s = new Switch(c);
        s.setText(label);
        s.setTextColor(TEXT);
        s.setTextSize(13);
        s.setChecked(on);
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(states, new int[]{RED, DIM}));
        s.setTrackTintList(new ColorStateList(states, new int[]{0x66FF2D4A, 0xFF2A1A20}));
        return s;
    }

    View divider() {
        View v = new View(c);
        v.setBackgroundColor(STROKE);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(1)));
        return v;
    }

    void enable(View v, boolean on) { v.setEnabled(on); v.setAlpha(on ? 1f : .45f); }
}
