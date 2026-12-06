package com.tekno.netscan;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Pestaña "Equipos": descubre los equipos de la red, los recuerda y avisa de los nuevos. */
final class DevicesScreen extends Screen {
    private final MainActivity act;
    private final Store store;
    private final List<Dev> devices = new ArrayList<>();
    private final LinearLayout root;
    private final TextView info, status;
    private final Button btn;
    private final ProgressBar progress;
    private final ArrayAdapter<Dev> adapter;
    private Net.Lan lan = new Net.Lan();
    private boolean scanning, autoDone;

    DevicesScreen(MainActivity a, Store s) {
        act = a;
        store = s;
        int p = Ui.dp(a, 12);
        root = Ui.vertical(a);
        root.setPadding(p, p, p, 0);

        info = Ui.text(a, "", 14, Ui.TEXT, false);
        btn = Ui.button(a, "🔍 Escanear red", v -> startScan());
        Button share = Ui.button(a, "📤 Compartir lista", v -> shareList());
        progress = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        status = Ui.text(a, "", 13, Ui.GRAY, false);
        status.setPadding(0, p / 2, 0, p / 2);
        ListView list = new ListView(a);

        root.addView(info);
        root.addView(Ui.row(a, btn, share));
        root.addView(progress);
        root.addView(status);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));

        adapter = new ArrayAdapter<Dev>(a, android.R.layout.simple_list_item_2, android.R.id.text1, devices) {
            @Override
            public View getView(int pos, View cv, ViewGroup parent) {
                View v = super.getView(pos, cv, parent);
                Dev d = getItem(pos);
                TextView t1 = v.findViewById(android.R.id.text1);
                TextView t2 = v.findViewById(android.R.id.text2);
                t1.setText(title(d) + (d.isNew ? "   🆕 NUEVO" : ""));
                t1.setTextColor(d.isNew ? Ui.RED : Ui.TEXT);
                t2.setText(d.type() + "\n" + d.ip
                        + (d.vendor.isEmpty() ? "" : "  •  " + d.vendor) + "  •  " + d.ms + " ms");
                return v;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) -> detail(devices.get(pos)));
    }

    @Override
    View view() { return root; }

    @Override
    void onShow() {
        refreshInfo();
        if (!autoDone && store.autoScan() && lan.ok) {
            autoDone = true;
            startScan();
        }
    }

    void onPermissionChanged() { refreshInfo(); }

    private void refreshInfo() {
        lan = Net.lan(act);
        if (!lan.ok) {
            info.setText("Sin Wi-Fi. Conéctate a una red para escanear.");
            return;
        }
        String ssid = "";
        try { ssid = Wifi.ssid(act); } catch (Exception ignored) { }
        info.setText("Red: " + (ssid.isEmpty() ? "(da el permiso de ubicación para verla)" : ssid)
                + "\nMi IP: " + lan.ip + "   Router: " + lan.gateway
                + "\nRango: " + lan.prefix + "1 - " + lan.prefix + "254");
    }

    private String title(Dev d) {
        String n = store.name(d.key());
        if (n.isEmpty()) {
            n = !d.host.isEmpty() ? d.host : !d.netbios.isEmpty() ? d.netbios
                    : !d.vendor.isEmpty() ? d.vendor : "Equipo " + d.ip.substring(d.ip.lastIndexOf('.') + 1);
        }
        return n;
    }

    // ------------------------------------------------------------------ escaneo
    private void startScan() {
        if (scanning) return;
        refreshInfo();
        if (!lan.ok) { Ui.toast(act, "Conéctate a una red Wi-Fi primero."); return; }
        scanning = true;
        devices.clear();
        adapter.notifyDataSetChanged();
        btn.setText("Escaneando…");
        btn.setEnabled(false);
        progress.setMax(254);
        progress.setProgress(0);
        status.setText("Buscando equipos…");

        final String pre = lan.prefix;
        final boolean baseline = store.knownCount() == 0;   // primer escaneo: todos quedan como conocidos
        final AtomicInteger done = new AtomicInteger();
        final Future<Map<String, String>> ssdp = Net.POOL.submit(
                (Callable<Map<String, String>>) Net::ssdp);
        ExecutorService ex = Executors.newFixedThreadPool(40);
        for (int i = 1; i <= 254; i++) {
            final String target = pre + i;
            ex.execute(() -> {
                final Dev dv = Net.probe(target);
                final int n = done.incrementAndGet();
                Ui.post(() -> {
                    if (dv != null) {
                        devices.add(dv);
                        Collections.sort(devices, (x, y) -> x.last() - y.last());
                        adapter.notifyDataSetChanged();
                    }
                    progress.setProgress(n);
                    status.setText("Escaneando… " + devices.size() + " equipos");
                    if (n == 254) finishScan(ssdp, baseline);
                });
            });
        }
        ex.shutdown();
    }

    private void finishScan(final Future<Map<String, String>> ssdp, final boolean baseline) {
        status.setText("Identificando equipos…");
        final List<Dev> snapshot = new ArrayList<>(devices);   // se copia aquí, en el hilo de la pantalla
        final String myIp = lan.ip, gw = lan.gateway;
        Net.POOL.execute(() -> {
            Map<String, String> arp = Net.readArp();
            Map<String, String> upnp = Collections.emptyMap();
            try { upnp = ssdp.get(6, TimeUnit.SECONDS); } catch (Exception ignored) { }
            int fresh = 0;
            for (Dev d : snapshot) {
                String m = arp.get(d.ip);
                if (m != null) d.mac = m;
                d.vendor = Oui.vendor(d.mac);
                String u = upnp.get(d.ip);
                if (u != null) d.upnp = u;
                d.isMe = d.ip.equals(myIp);
                d.isGateway = d.ip.equals(gw);
                String key = d.key();
                if (baseline && !store.trusted(key)) store.setTrusted(key, true);
                d.isNew = !store.trusted(key) && !d.isMe;
                if (d.isNew) fresh++;
                store.touch(key);
            }
            store.save();
            final int newCount = fresh;
            Ui.post(() -> {
                adapter.notifyDataSetChanged();
                status.setText(devices.size() + " equipos encontrados"
                        + (newCount > 0 ? "  ⚠ " + newCount + " nuevo(s) sin confiar" : "")
                        + ". Toca uno para ver más.");
                btn.setText("🔍 Escanear red");
                btn.setEnabled(true);
                scanning = false;
                if (newCount > 0) {
                    Ui.toast(act, "⚠ Hay " + newCount + " equipo(s) nuevo(s) en tu red");
                }
            });
        });
    }

    private void shareList() {
        if (devices.isEmpty()) { Ui.toast(act, "Primero escanea la red."); return; }
        StringBuilder sb = new StringBuilder("NetScan — " + lan.prefix + "0/24\n");
        for (Dev d : devices) {
            sb.append(d.ip).append("\t").append(title(d)).append("\t")
                    .append(d.mac.isEmpty() ? "-" : d.mac).append("\t")
                    .append(d.vendor.isEmpty() ? "-" : d.vendor).append("\t").append(d.type()).append("\n");
        }
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, sb.toString());
        act.startActivity(Intent.createChooser(i, "Compartir lista de equipos"));
    }

    // ------------------------------------------------------------------ detalle
    private void detail(final Dev d) {
        final LinearLayout box = Ui.vertical(act);
        int p = Ui.dp(act, 16);
        box.setPadding(p, p / 2, p, 0);

        final TextView infoTv = Ui.text(act, "", 14, Ui.TEXT, false);
        final TextView out = Ui.mono(act);
        out.setPadding(0, p / 2, 0, 0);
        final AtomicBoolean cancel = new AtomicBoolean();
        final Runnable[] refresh = new Runnable[1];

        refresh[0] = () -> {
            StringBuilder sb = new StringBuilder();
            sb.append("Tipo: ").append(d.type());
            sb.append("\nIP: ").append(d.ip);
            sb.append("\nNombre: ").append(d.host.isEmpty() ? "—" : d.host);
            if (!d.netbios.isEmpty()) sb.append("\nNetBIOS: ").append(d.netbios);
            sb.append("\nMAC: ").append(d.mac.isEmpty() ? "no disponible (Android la oculta)" : d.mac
                    + (Oui.randomized(d.mac) ? "  (privada/aleatoria)" : ""));
            sb.append("\nFabricante: ").append(d.vendor.isEmpty() ? "—" : d.vendor);
            if (!d.upnp.isEmpty()) sb.append("\nUPnP: ").append(d.upnp);
            sb.append("\nRespuesta: ").append(d.ms).append(" ms");
            sb.append("\nEstado: ").append(d.isNew ? "🆕 NUEVO (sin confiar)" : "conocido");
            sb.append("\nPuertos abiertos: ");
            if (d.open.isEmpty()) sb.append("ninguno de los comunes");
            for (int pt : d.open) sb.append("\n   • ").append(pt).append("  ").append(Net.portName(pt));
            infoTv.setText(sb.toString());
        };
        refresh[0].run();
        box.addView(infoTv);

        box.addView(Ui.row(act,
                Ui.button(act, "Ping", v -> {
                    out.setText("");
                    Net.POOL.execute(() -> Net.ping(d.ip, 4, cancel, s -> Ui.post(() -> out.append(s + "\n"))));
                }),
                Ui.button(act, "Todos los puertos comunes", v -> {
                    out.setText("Escaneando puertos…");
                    Net.POOL.execute(() -> {
                        final List<Integer> r = Net.portScan(d.ip, Net.commonPorts(), 500, 24, cancel);
                        Ui.post(() -> {
                            d.open.clear();
                            d.open.addAll(r);
                            refresh[0].run();
                            out.setText(r.isEmpty() ? "Ningún puerto común abierto." : "Listo: " + r.size() + " abiertos.");
                        });
                    });
                })));

        box.addView(Ui.row(act,
                Ui.button(act, "✏ Renombrar", v -> rename(d)),
                Ui.button(act, d.isNew ? "✔ Confiar" : "✖ Quitar confianza", v -> {
                    boolean nowTrusted = d.isNew;
                    store.setTrusted(d.key(), nowTrusted);
                    d.isNew = !nowTrusted;
                    ((Button) v).setText(d.isNew ? "✔ Confiar" : "✖ Quitar confianza");
                    refresh[0].run();
                    adapter.notifyDataSetChanged();
                })));

        if (d.has(80) || d.has(443) || d.has(8080)) {
            box.addView(Ui.button(act, "🌐 Abrir en el navegador", v -> {
                String url = d.has(443) && !d.has(80) ? "https://" + d.ip
                        : d.has(80) ? "http://" + d.ip : "http://" + d.ip + ":8080";
                try { act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
                catch (Exception e) { Ui.toast(act, "No se pudo abrir " + url); }
            }));
        }
        if (!d.mac.isEmpty()) {
            box.addView(Ui.row(act,
                    Ui.button(act, "⏻ Wake-on-LAN", v -> {
                        String err = Net.wol(d.mac, lan.prefix);
                        out.setText(err == null ? "Paquete de encendido enviado a " + d.mac
                                + ".\n(Solo funciona si el equipo tiene Wake-on-LAN activado.)" : err);
                    }),
                    Ui.button(act, "Fabricante en línea", v -> {
                        out.setText("Consultando…");
                        Net.POOL.execute(() -> {
                            final String vend = Net.vendorOnline(d.mac);
                            Ui.post(() -> {
                                if (vend.isEmpty()) out.setText("No se encontró el fabricante.");
                                else { d.vendor = vend; refresh[0].run(); out.setText("Fabricante: " + vend); adapter.notifyDataSetChanged(); }
                            });
                        });
                    })));
        }
        box.addView(out);

        new AlertDialog.Builder(act)
                .setTitle(title(d))
                .setView(Ui.scroll(box))
                .setPositiveButton("Cerrar", null)
                .setOnDismissListener(x -> cancel.set(true))
                .show();
    }

    private void rename(final Dev d) {
        final EditText e = Ui.input(act, "Nombre (ej: Cámara entrada)", store.name(d.key()));
        new AlertDialog.Builder(act)
                .setTitle("Nombre del equipo")
                .setView(e)
                .setPositiveButton("Guardar", (dlg, w) -> {
                    store.setName(d.key(), e.getText().toString().trim());
                    adapter.notifyDataSetChanged();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }
}
