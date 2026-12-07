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
    private final TextView net, srv, lat, down, up, err;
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
        srv = Ui.text(a, "Servidor: —", 13, Ui.GRAY, false);
        lat = Ui.text(a, "Latencia: —", 15, Ui.TEXT, false);
        down = Ui.text(a, "⬇ Descarga: —", 22, Ui.GREEN, true);
        up = Ui.text(a, "⬆ Subida: —", 22, Ui.PRIMARY, true);
        err = Ui.text(a, "", 12, Ui.RED, false);
        err.setTextIsSelectable(true);
        c2.addView(srv);
        c2.addView(lat);
        c2.addView(down);
        c2.addView(up);
        btn = Ui.button(a, "▶ Iniciar prueba", v -> toggle());
        c2.addView(btn);
        c2.addView(err);
        c2.addView(Ui.text(a, "Consume datos: en una conexión rápida pueden ser 100 MB o más. "
                + "Mejor úsala con Wi-Fi.", 12, Ui.GRAY, false));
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

    private static String fmt(String label, double mbps) {
        return String.format(Locale.US, "%s: %.1f Mbps", label, mbps);
    }

    private void toggle() {
        if (running) { cancel.set(true); return; }
        running = true;
        cancel.set(false);
        btn.setText("⏹ Detener");
        srv.setText("Servidor: buscando…");
        lat.setText("Latencia: midiendo…");
        down.setText("⬇ Descarga: —");
        up.setText("⬆ Subida: —");
        err.setText("");

        Net.POOL.execute(() -> {
            StringBuilder problems = new StringBuilder();
            try {
                // 1) buscar un servidor que responda
                final Speed.Pick pk = Speed.pick(msg -> Ui.post(() -> srv.setText(msg)), cancel);
                if (cancel.get()) return;
                if (pk.server == null) {
                    final String m = "No se pudo conectar con ningún servidor de prueba:" + pk.errors
                            + "\n\nRevisa que el teléfono tenga Internet, que la fecha y la hora estén "
                            + "correctas y que la red (firewall, proxy o filtro) no bloquee estos sitios.";
                    Ui.post(() -> {
                        srv.setText("Servidor: ninguno respondió");
                        lat.setText("Latencia: —");
                        err.setText(m);
                    });
                    return;
                }
                Ui.post(() -> {
                    srv.setText("Servidor: " + pk.server.name);
                    lat.setText(String.format(Locale.US, "Latencia: %.0f ms   Jitter: %.0f ms",
                            pk.latency, pk.jitter));
                    down.setText("⬇ Descarga: midiendo…");
                });

                // 2) descarga
                final Speed.Result d = Speed.downloadAuto(pk.server, 8000, cancel,
                        m -> Ui.post(() -> down.setText(fmt("⬇ Descarga", m))));
                if (cancel.get()) return;
                if (d.server == null) {
                    problems.append("Descarga falló:").append(d.errors).append('\n');
                    Ui.post(() -> down.setText("⬇ Descarga: error"));
                } else {
                    if (!d.errors.isEmpty()) problems.append("Servidores que fallaron en la descarga:").append(d.errors).append('\n');
                    Ui.post(() -> {
                        srv.setText("Servidor: " + d.server.name);
                        down.setText(fmt("⬇ Descarga", d.mbps));
                    });
                }

                // 3) subida
                Ui.post(() -> up.setText("⬆ Subida: midiendo…"));
                final Speed.Result u = Speed.uploadAuto(d.server != null ? d.server : pk.server, 6000, cancel,
                        m -> Ui.post(() -> up.setText(fmt("⬆ Subida", m))));
                if (cancel.get()) return;
                if (u.server == null) {
                    problems.append("Subida falló:").append(u.errors).append('\n');
                    Ui.post(() -> up.setText("⬆ Subida: error"));
                } else {
                    if (!u.errors.isEmpty()) problems.append("Servidores que fallaron en la subida:").append(u.errors).append('\n');
                    Ui.post(() -> up.setText(fmt("⬆ Subida", u.mbps)));
                }
            } catch (Exception e) {
                if (!cancel.get()) problems.append("Error inesperado: ").append(e).append('\n');
            } finally {
                final boolean stopped = cancel.get();
                final String pr = problems.toString().trim();
                running = false;
                Ui.post(() -> {
                    btn.setText("▶ Iniciar prueba");
                    if (stopped) err.setText("Prueba detenida.");
                    else if (!pr.isEmpty()) err.setText(pr);
                });
            }
        });
    }
}
