package com.tekno.netscan;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.net.DhcpInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.FileReader;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class MainActivity extends Activity {

    static class Dev {
        String ip, host = "", mac = "—";
        long ms;
        int last() { return Integer.parseInt(ip.substring(ip.lastIndexOf('.') + 1)); }
    }

    // Puertos para detectar si un equipo está vivo
    static final int[] QUICK = {80, 443, 22, 445, 53, 8080, 62078};
    // Puertos del escaneo detallado
    static final int[] PORTS = {21, 22, 23, 53, 80, 139, 443, 445, 554, 3389, 5900, 8080, 9100, 62078};
    static final String[] NAMES = {"FTP", "SSH", "Telnet", "DNS", "HTTP", "NetBIOS", "HTTPS", "SMB",
            "RTSP (cámara)", "RDP", "VNC", "HTTP-alt", "Impresora", "iPhone/iPad"};

    final Handler ui = new Handler(Looper.getMainLooper());
    final List<Dev> devices = new ArrayList<>();
    ArrayAdapter<Dev> adapter;
    TextView info, status;
    Button btn;
    ProgressBar progress;
    String myIp = "", gateway = "", prefix = "";
    boolean scanning = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int p = (int) (12 * getResources().getDisplayMetrics().density);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(p, p, p, p);

        info = new TextView(this);
        info.setTextSize(15);
        btn = new Button(this);
        btn.setText("Escanear red");
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        status = new TextView(this);
        status.setPadding(0, p / 2, 0, p / 2);
        ListView list = new ListView(this);

        root.addView(info);
        root.addView(btn);
        root.addView(progress);
        root.addView(status);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        adapter = new ArrayAdapter<Dev>(this, android.R.layout.simple_list_item_2, android.R.id.text1, devices) {
            @Override
            public View getView(int pos, View cv, ViewGroup parent) {
                View v = super.getView(pos, cv, parent);
                Dev d = getItem(pos);
                String tag = d.ip.equals(myIp) ? "  (este teléfono)" : d.ip.equals(gateway) ? "  (router)" : "";
                ((TextView) v.findViewById(android.R.id.text1)).setText(d.ip + tag);
                ((TextView) v.findViewById(android.R.id.text2)).setText(
                        (d.host.isEmpty() ? "Sin nombre" : d.host) + "  •  MAC: " + d.mac + "  •  " + d.ms + " ms");
                return v;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) -> portScan(devices.get(pos)));
        btn.setOnClickListener(v -> startScan());

        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 1);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshInfo();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        refreshInfo();
    }

    static String ip(int i) {
        return (i & 0xff) + "." + ((i >> 8) & 0xff) + "." + ((i >> 16) & 0xff) + "." + ((i >> 24) & 0xff);
    }

    @SuppressWarnings("deprecation")
    void refreshInfo() {
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        DhcpInfo d = wm.getDhcpInfo();
        if (d == null || d.ipAddress == 0) {
            prefix = "";
            info.setText("Sin Wi-Fi. Conéctate a una red para escanear.");
            return;
        }
        myIp = ip(d.ipAddress);
        gateway = ip(d.gateway);
        prefix = myIp.substring(0, myIp.lastIndexOf('.') + 1);
        String ssid = "";
        try { ssid = wm.getConnectionInfo().getSSID(); } catch (Exception ignored) { }
        if (ssid == null || ssid.contains("unknown")) {
            ssid = "(activa ubicación y da el permiso para verlo)";
        } else {
            ssid = ssid.replace("\"", "");
        }
        info.setText("Red: " + ssid + "\nMi IP: " + myIp + "\nRouter: " + gateway
                + "\nRango: " + prefix + "1 - " + prefix + "254");
    }

    void startScan() {
        if (scanning) return;
        refreshInfo();
        if (prefix.isEmpty()) return;
        scanning = true;
        devices.clear();
        adapter.notifyDataSetChanged();
        btn.setText("Escaneando…");
        btn.setEnabled(false);
        progress.setMax(254);
        progress.setProgress(0);
        status.setText("Buscando equipos…");

        final String pre = prefix;
        final AtomicInteger done = new AtomicInteger();
        ExecutorService ex = Executors.newFixedThreadPool(40);
        for (int i = 1; i <= 254; i++) {
            final String target = pre + i;
            ex.execute(() -> {
                final Dev dv = probe(target);
                final int n = done.incrementAndGet();
                ui.post(() -> {
                    if (dv != null) {
                        devices.add(dv);
                        Collections.sort(devices, (x, y) -> x.last() - y.last());
                        adapter.notifyDataSetChanged();
                    }
                    progress.setProgress(n);
                    status.setText("Escaneando… " + devices.size() + " equipos");
                    if (n == 254) finishScan();
                });
            });
        }
        ex.shutdown();
    }

    void finishScan() {
        Map<String, String> arp = readArp();
        for (Dev d : devices) {
            String m = arp.get(d.ip);
            if (m != null) d.mac = m;
        }
        adapter.notifyDataSetChanged();
        status.setText(devices.size() + " equipos encontrados. Toca uno para ver sus puertos.");
        btn.setText("Escanear red");
        btn.setEnabled(true);
        scanning = false;
    }

    Dev probe(String ip) {
        long t = System.currentTimeMillis();
        boolean up = false;
        try { up = InetAddress.getByName(ip).isReachable(500); } catch (Exception ignored) { }
        if (!up) {
            for (int port : QUICK) {
                if (tcp(ip, port, 200) != 0) { up = true; break; }
            }
        }
        if (!up) return null;
        Dev d = new Dev();
        d.ip = ip;
        d.ms = System.currentTimeMillis() - t;
        try {
            String h = InetAddress.getByName(ip).getCanonicalHostName();
            if (!h.equals(ip)) d.host = h;
        } catch (Exception ignored) { }
        return d;
    }

    /** 1 = abierto, 2 = conexión rechazada (el equipo responde), 0 = sin respuesta */
    static int tcp(String ip, int port, int timeout) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), timeout);
            return 1;
        } catch (ConnectException e) {
            return String.valueOf(e.getMessage()).contains("refused") ? 2 : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    // Android 11+ suele bloquear la lectura de /proc/net/arp; si falla, la MAC queda en "—"
    static Map<String, String> readArp() {
        Map<String, String> m = new HashMap<>();
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/net/arp"))) {
            br.readLine();
            String line;
            while ((line = br.readLine()) != null) {
                String[] c = line.trim().split("\\s+");
                if (c.length >= 4 && !c[3].equals("00:00:00:00:00:00")) m.put(c[0], c[3].toUpperCase());
            }
        } catch (Exception ignored) { }
        return m;
    }

    void portScan(final Dev d) {
        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(d.ip).setMessage("Escaneando puertos…")
                .setPositiveButton("Cerrar", null).show();
        new Thread(() -> {
            StringBuilder sb = new StringBuilder();
            sb.append("Nombre: ").append(d.host.isEmpty() ? "—" : d.host)
                    .append("\nMAC: ").append(d.mac).append("\n");
            long t = System.currentTimeMillis();
            boolean ok = false;
            try { ok = InetAddress.getByName(d.ip).isReachable(1000); } catch (Exception ignored) { }
            sb.append("Ping: ").append(ok ? (System.currentTimeMillis() - t) + " ms" : "sin respuesta")
                    .append("\n\nPuertos abiertos:\n");

            final boolean[] open = new boolean[PORTS.length];
            ExecutorService ex = Executors.newFixedThreadPool(PORTS.length);
            for (int i = 0; i < PORTS.length; i++) {
                final int k = i;
                ex.execute(() -> open[k] = tcp(d.ip, PORTS[k], 600) == 1);
            }
            ex.shutdown();
            try { ex.awaitTermination(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }

            boolean any = false;
            for (int i = 0; i < PORTS.length; i++) {
                if (open[i]) {
                    any = true;
                    sb.append("• ").append(PORTS[i]).append("  ").append(NAMES[i]).append("\n");
                }
            }
            if (!any) sb.append("Ninguno de los puertos comunes está abierto.");
            final String out = sb.toString();
            ui.post(() -> dlg.setMessage(out));
        }).start();
    }
}
