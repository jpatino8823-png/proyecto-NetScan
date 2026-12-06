package com.tekno.netscan;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Pestaña "Velocidad": datos de Internet (IP pública, proveedor) y prueba de velocidad. */
final class SpeedScreen extends Screen {
    private final MainActivity act;
    private final ScrollView root;
    private final TextView net, lat, down, up;
    private final Button btn;
    private final AtomicBoolean cancel = new AtomicBoolean();
    private volatile boolean running;
    private boolean loaded;

    SpeedScreen(MainActivity a) {
        act = a;
        int p = Ui.dp(a, 12);
        LinearLayout box = Ui.vertical(a);
        box.setPadding(p, p, p, p);

        LinearLayout c1 = Ui.card(a);
        c1.addView(Ui.text(a, "Tu conexión a Internet", 16, Ui.PRIMARY, true));
        net = Ui.text(a, "Consultando…", 14, Ui.TEXT, false);
        c1.addView(net);
        c1.addView(Ui.button(a, "🔄 Actualizar", v -> loadInfo()));
        box.addView(c1);

        LinearLayout c2 = Ui.card(a);
        c2.addView(Ui.text(a, "Prueba de velocidad", 16, Ui.PRIMARY, true));
        lat = Ui.text(a, "Latencia: —", 15, Ui.TEXT, false);
        down = Ui.text(a, "⬇ Descarga: —", 22, Ui.GREEN, true);
        up = Ui.text(a, "⬆ Subida: —", 22, Ui.PRIMARY, true);
        c2.addView(lat);
        c2.addView(down);
        c2.addView(up);
        btn = Ui.button(a, "▶ Iniciar prueba", v -> toggle());
        c2.addView(btn);
        c2.addView(Ui.text(a, "Usa datos móviles si no estás en Wi-Fi (≈ 20–60 MB).", 12, Ui.GRAY, false));
        box.addView(c2);

        root = new ScrollView(a);
        root.addView(box);
    }

    @Override
    View view() { return root; }

    @Override
    void onShow() {
        if (!loaded) { loaded = true; loadInfo(); }
    }

    private void loadInfo() {
        net.setText("Consultando…");
        Net.POOL.execute(() -> {
            String txt;
            try {
                JSONObject o = Net.publicInfo();
                txt = "IP pública: " + o.optString("clientIp", "—")
                        + "\nProveedor: " + o.optString("asOrganization", "—")
                        + "\nUbicación aprox.: " + o.optString("city", "—") + ", " + o.optString("country", "—");
            } catch (Exception e) {
                txt = "Sin Internet o no se pudo consultar.";
            }
            final String t = txt;
            Ui.post(() -> net.setText(t));
        });
    }

    private void toggle() {
        if (running) { cancel.set(true); return; }
        running = true;
        cancel.set(false);
        btn.setText("⏹ Detener");
        lat.setText("Latencia: midiendo…");
        down.setText("⬇ Descarga: —");
        up.setText("⬆ Subida: —");
        Net.POOL.execute(() -> {
            try {
                double[] l = Net.latency();
                Ui.post(() -> lat.setText(String.format(Locale.US, "Latencia: %.0f ms   Jitter: %.0f ms", l[0], l[1])));
                if (cancel.get()) return;

                Ui.post(() -> down.setText("⬇ Descarga: midiendo…"));
                double d = Net.download(8000, cancel, m ->
                        Ui.post(() -> down.setText(String.format(Locale.US, "⬇ Descarga: %.1f Mbps", m))));
                Ui.post(() -> down.setText(String.format(Locale.US, "⬇ Descarga: %.1f Mbps", d)));
                if (cancel.get()) return;

                Ui.post(() -> up.setText("⬆ Subida: midiendo…"));
                double u = Net.upload(6000, cancel, m ->
                        Ui.post(() -> up.setText(String.format(Locale.US, "⬆ Subida: %.1f Mbps", m))));
                Ui.post(() -> up.setText(String.format(Locale.US, "⬆ Subida: %.1f Mbps", u)));
            } catch (Exception e) {
                if (!cancel.get()) Ui.post(() -> lat.setText("Error: " + e.getMessage()));
            } finally {
                running = false;
                Ui.post(() -> btn.setText("▶ Iniciar prueba"));
            }
        });
    }
}
