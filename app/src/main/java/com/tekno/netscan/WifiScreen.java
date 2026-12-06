package com.tekno.netscan;

import android.content.Context;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Pestaña "Wi-Fi": datos de la conexión actual y analizador de redes cercanas / canales. */
final class WifiScreen extends Screen {
    private final MainActivity act;
    private final ScrollView root;
    private final TextView cur, nets, chans;

    WifiScreen(MainActivity a) {
        act = a;
        int p = Ui.dp(a, 12);
        LinearLayout box = Ui.vertical(a);
        box.setPadding(p, p, p, p);

        LinearLayout c1 = Ui.card(a);
        c1.addView(Ui.text(a, "Conexión actual", 16, Ui.PRIMARY, true));
        cur = Ui.text(a, "", 14, Ui.TEXT, false);
        c1.addView(cur);
        box.addView(c1);

        box.addView(Ui.button(a, "🔄 Buscar redes cercanas", v -> scan()));

        LinearLayout c2 = Ui.card(a);
        c2.addView(Ui.text(a, "Canales (2.4 GHz)", 16, Ui.PRIMARY, true));
        chans = Ui.mono(a);
        c2.addView(chans);
        box.addView(c2);

        LinearLayout c3 = Ui.card(a);
        c3.addView(Ui.text(a, "Redes cercanas", 16, Ui.PRIMARY, true));
        nets = Ui.text(a, "Toca “Buscar redes cercanas”.", 13, Ui.TEXT, false);
        c3.addView(nets);
        box.addView(c3);

        root = new ScrollView(a);
        root.addView(box);
    }

    @Override
    View view() { return root; }

    @Override
    void onShow() { refresh(); showResults(); }

    private void refresh() {
        Net.Lan l = Net.lan(act);
        if (!l.ok) { cur.setText("Sin Wi-Fi. Conéctate a una red."); return; }
        StringBuilder sb = new StringBuilder();
        try {
            WifiInfo w = Wifi.info(act);
            String ssid = Wifi.ssid(act);
            sb.append("Red: ").append(ssid.isEmpty() ? "(da el permiso de ubicación y actívala)" : ssid);
            int rssi = w.getRssi();
            sb.append("\nSeñal: ").append(rssi).append(" dBm  (").append(Wifi.quality(rssi)).append("%)");
            sb.append("\nVelocidad del enlace: ").append(w.getLinkSpeed()).append(" Mbps");
            int f = w.getFrequency();
            sb.append("\nBanda: ").append(Wifi.band(f)).append("   Canal: ").append(Wifi.channel(f))
                    .append("  (").append(f).append(" MHz)");
            String b = w.getBSSID();
            if (b != null && !b.startsWith("02:00:00")) sb.append("\nBSSID: ").append(b);
        } catch (Exception e) {
            sb.append("No se pudo leer la información Wi-Fi.");
        }
        sb.append("\n\nMi IP: ").append(l.ip);
        sb.append("\nMáscara: ").append(l.mask);
        sb.append("\nRouter: ").append(l.gateway);
        sb.append("\nDNS: ").append(l.dns1.isEmpty() ? "—" : l.dns1).append(l.dns2.isEmpty() ? "" : ", " + l.dns2);
        cur.setText(sb.toString());
    }

    @SuppressWarnings("deprecation")
    private void scan() {
        try {
            WifiManager wm = (WifiManager) act.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            boolean ok = wm.startScan();
            Ui.toast(act, ok ? "Buscando redes…" : "Android limita las búsquedas seguidas; mostrando lo último.");
        } catch (Exception e) {
            Ui.toast(act, "No se pudo buscar: " + e.getMessage());
        }
        Ui.H.postDelayed(this::showResults, 3500);
    }

    @SuppressWarnings("deprecation")
    private void showResults() {
        List<ScanResult> res;
        try {
            WifiManager wm = (WifiManager) act.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            res = new ArrayList<>(wm.getScanResults());
        } catch (Exception e) {
            nets.setText("Sin permiso de ubicación. Actívalo en Ajustes de Android para ver las redes.");
            return;
        }
        if (res.isEmpty()) {
            nets.setText("No hay resultados. Activa la ubicación del teléfono y da el permiso.");
            chans.setText("");
            return;
        }
        Collections.sort(res, (a, b) -> b.level - a.level);

        StringBuilder sb = new StringBuilder();
        int[] count = new int[15];
        for (ScanResult r : res) {
            int ch = Wifi.channel(r.frequency);
            if (r.frequency < 3000 && ch >= 1 && ch <= 14) count[ch]++;
            String name = (r.SSID == null || r.SSID.isEmpty()) ? "(oculta)" : r.SSID;
            sb.append("• ").append(name).append("\n   ")
                    .append(Wifi.band(r.frequency)).append("  canal ").append(ch)
                    .append("  •  ").append(r.level).append(" dBm  •  ").append(Wifi.security(r.capabilities))
                    .append("\n");
        }
        nets.setText(sb.toString());

        StringBuilder cs = new StringBuilder();
        for (int ch = 1; ch <= 13; ch++) {
            cs.append(String.format(Locale.US, "Canal %2d  %s %d\n", ch, Ui.bar(count[ch]), count[ch]));
        }
        int best = 1, bestScore = Integer.MAX_VALUE;
        for (int cand : new int[]{1, 6, 11}) {
            int score = 0;
            for (int ch = 1; ch <= 13; ch++) if (Math.abs(ch - cand) <= 4) score += count[ch];
            if (score < bestScore) { bestScore = score; best = cand; }
        }
        cs.append("\nCanal recomendado para tu router: ").append(best);
        chans.setText(cs.toString());
    }
}
