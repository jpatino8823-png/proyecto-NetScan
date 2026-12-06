package com.tekno.netscan;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Ayudas para construir la interfaz por código. */
final class Ui {
    private Ui() { }

    static final Handler H = new Handler(Looper.getMainLooper());
    static final int PRIMARY = 0xFF1565C0, GRAY = 0xFF616161, RED = 0xFFC62828,
            GREEN = 0xFF2E7D32, CARD = 0xFFF1F4F8, TEXT = 0xFF212121;

    static void post(Runnable r) { H.post(r); }

    static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static void toast(Context c, String s) { Toast.makeText(c, s, Toast.LENGTH_LONG).show(); }

    static TextView text(Context c, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static TextView mono(Context c) {
        TextView t = new TextView(c);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(12);
        t.setTextColor(TEXT);
        t.setTextIsSelectable(true);
        return t;
    }

    static Button button(Context c, String s, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    static LinearLayout vertical(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout card(Context c) {
        LinearLayout l = vertical(c);
        int p = dp(c, 12);
        l.setPadding(p, p, p, p);
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(c, 12));
        l.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, dp(c, 10));
        l.setLayoutParams(lp);
        return l;
    }

    /** Fila horizontal con las vistas repartidas en partes iguales. */
    static LinearLayout row(Context c, View... views) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        for (View v : views) r.addView(v, new LinearLayout.LayoutParams(0, -2, 1f));
        return r;
    }

    static EditText input(Context c, String hint, String initial) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setText(initial);
        e.setSingleLine(true);
        return e;
    }

    static ScrollView scroll(View child) {
        ScrollView s = new ScrollView(c(child));
        s.addView(child);
        return s;
    }

    private static Context c(View v) { return v.getContext(); }

    static String bar(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n && i < 20; i++) sb.append('█');
        return sb.toString();
    }
}
