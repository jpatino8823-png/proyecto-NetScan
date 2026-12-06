package com.tekno.netscan;

import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Pestaña "Herramientas": ping, traceroute, DNS, puertos, Wake-on-LAN, fabricante por MAC. */
final class ToolsScreen extends Screen {
    private final MainActivity act;
    private final ScrollView root;
    private final EditText host, mac, ports;
    private final TextView out;
    private final AtomicBoolean cancel = new AtomicBoolean();
    private volatile boolean running;

    ToolsScreen(MainActivity a) {
        act = a;
        int p = Ui.dp(a, 12);
        LinearLayout box = Ui.vertical(a);
        box.setPadding(p, p, p, p);

        LinearLayout in = Ui.card(a);
        in.addView(Ui.text(a, "Equipo o dominio", 12, Ui.GRAY, false));
        host = Ui.input(a, "192.168.1.1 o google.com", "");
        in.addView(host);
        in.addView(Ui.text(a, "Puertos (ej: 80,443 o 1-1024)", 12, Ui.GRAY, false));
        ports = Ui.input(a, "1-1024", "1-1024");
        in.addView(ports);
        in.addView(Ui.text(a, "MAC (para Wake-on-LAN y fabricante)", 12, Ui.GRAY, false));
        mac = Ui.input(a, "AA:BB:CC:DD:EE:FF", "");
        in.addView(mac);
        box.addView(in);

        box.addView(Ui.row(a,
                Ui.button(a, "Ping", v -> run(this::doPing)),
                Ui.button(a, "Traceroute", v -> run(this::doTrace))));
        box.addView(Ui.row(a,
                Ui.button(a, "DNS", v -> run(this::doDns)),
                Ui.button(a, "Puertos comunes", v -> run(() -> doPorts(true)))));
        box.addView(Ui.row(a,
                Ui.button(a, "Puertos (rango)", v -> run(() -> doPorts(false))),
                Ui.button(a, "Wake-on-LAN", v -> run(this::doWol))));
        box.addView(Ui.row(a,
                Ui.button(a, "Fabricante (MAC)", v -> run(this::doVendor)),
                Ui.button(a, "⏹ Detener", v -> { cancel.set(true); })));

        LinearLayout res = Ui.card(a);
        out = Ui.mono(a);
        out.setText("Elige una herramienta.");
        res.addView(out);
        box.addView(res);

        root = new ScrollView(a);
        root.addView(box);
    }

    @Override
    View view() { return root; }

    @Override
    void onShow() {
        if (host.getText().length() == 0) {
            Net.Lan l = Net.lan(act);
            if (l.ok) host.setText(l.gateway);
        }
    }

    // ------------------------------------------------------------------ ayudas
    private void say(final String s) { Ui.post(() -> out.append(s + "\n")); }

    private void run(final Runnable job) {
        if (running) { Ui.toast(act, "Hay una tarea en curso. Toca Detener."); return; }
        running = true;
        cancel.set(false);
        out.setText("");
        Net.POOL.execute(() -> {
            try { job.run(); }
            catch (Exception e) { if (!cancel.get()) say("Error: " + e.getMessage()); }
            finally { running = false; }
        });
    }

    private String target() {
        String h = host.getText().toString().trim();
        return h;
    }

    // ------------------------------------------------------------------ herramientas
    private void doPing() {
        String h = target();
        if (h.isEmpty()) { say("Escribe un equipo o dominio."); return; }
        Net.ping(h, 6, cancel, this::say);
    }

    private void doTrace() {
        String h = target();
        if (h.isEmpty()) { say("Escribe un equipo o dominio."); return; }
        Net.traceroute(h, cancel, this::say);
    }

    private void doDns() {
        String h = target();
        if (h.isEmpty()) { say("Escribe un dominio o IP."); return; }
        long t = System.nanoTime();
        InetAddress[] all;
        try { all = InetAddress.getAllByName(h); }
        catch (Exception e) { say("No se pudo resolver " + h); return; }
        long ms = (System.nanoTime() - t) / 1000000;
        say("Consulta DNS de " + h + " (" + ms + " ms)");
        for (InetAddress a : all) {
            say("  " + a.getHostAddress() + (a instanceof Inet6Address ? "   (IPv6)" : "   (IPv4)"));
        }
        say("Nombre inverso: " + all[0].getCanonicalHostName());
    }

    private void doPorts(boolean common) {
        String h = target();
        if (h.isEmpty()) { say("Escribe un equipo o dominio."); return; }
        List<Integer> list = common ? Net.commonPorts() : Net.parsePorts(ports.getText().toString());
        if (list == null) { say("Puertos inválidos. Ejemplo: 80,443 o 1-1024"); return; }
        say("Escaneando " + list.size() + " puertos en " + h + "…");
        long t = System.currentTimeMillis();
        List<Integer> open = Net.portScan(h, list, 400, 200, cancel);
        if (open.isEmpty()) say("Ningún puerto abierto.");
        for (int p : open) say("• " + p + "  " + Net.portName(p));
        say((cancel.get() ? "Detenido. " : "Listo. ") + open.size() + " abiertos, "
                + (System.currentTimeMillis() - t) / 1000 + " s.");
    }

    private void doWol() {
        Net.Lan l = Net.lan(act);
        String err = Net.wol(mac.getText().toString(), l.prefix);
        say(err == null ? "Paquete de encendido enviado.\n(Solo funciona si el equipo tiene Wake-on-LAN activado.)" : err);
    }

    private void doVendor() {
        String m = mac.getText().toString();
        if (Oui.clean(m).length() < 6) { say("Escribe una MAC. Ejemplo: AA:BB:CC:DD:EE:FF"); return; }
        say(Oui.randomized(m) ? "Esa MAC es privada/aleatoria (los teléfonos modernos la usan para no ser rastreados); no tiene fabricante real."
                : "Consultando…");
        if (Oui.randomized(m)) return;
        String v = Oui.vendor(m);
        if (v.isEmpty()) v = Net.vendorOnline(m);
        say(v.isEmpty() ? "Fabricante no encontrado." : "Fabricante: " + v);
    }
}
