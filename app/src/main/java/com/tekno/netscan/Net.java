package com.tekno.netscan;

import android.content.Context;
import android.net.DhcpInfo;
import android.net.wifi.WifiManager;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Toda la lógica de red: escaneo, ping, traceroute, puertos, Wake-on-LAN, velocidad. */
final class Net {
    private Net() { }

    static final ExecutorService POOL = Executors.newCachedThreadPool();

    interface Line { void on(String s); }
    interface Prog { void on(double mbps); }

    // ------------------------------------------------------------------ puertos
    static final Map<Integer, String> PORT_NAMES = new LinkedHashMap<>();

    static {
        PORT_NAMES.put(21, "FTP");
        PORT_NAMES.put(22, "SSH");
        PORT_NAMES.put(23, "Telnet");
        PORT_NAMES.put(25, "SMTP");
        PORT_NAMES.put(53, "DNS");
        PORT_NAMES.put(80, "HTTP");
        PORT_NAMES.put(110, "POP3");
        PORT_NAMES.put(139, "NetBIOS");
        PORT_NAMES.put(143, "IMAP");
        PORT_NAMES.put(443, "HTTPS");
        PORT_NAMES.put(445, "SMB (archivos)");
        PORT_NAMES.put(554, "RTSP (cámara)");
        PORT_NAMES.put(631, "IPP (impresora)");
        PORT_NAMES.put(1900, "UPnP");
        PORT_NAMES.put(3389, "RDP (escritorio remoto)");
        PORT_NAMES.put(5900, "VNC");
        PORT_NAMES.put(8000, "HTTP-alt / Hikvision");
        PORT_NAMES.put(8008, "Chromecast");
        PORT_NAMES.put(8009, "Chromecast");
        PORT_NAMES.put(8080, "HTTP-alt");
        PORT_NAMES.put(8443, "HTTPS-alt");
        PORT_NAMES.put(9100, "Impresora (JetDirect)");
        PORT_NAMES.put(37777, "Dahua (cámara/DVR)");
        PORT_NAMES.put(62078, "iPhone / iPad");
    }

    static String portName(int p) {
        String n = PORT_NAMES.get(p);
        return n == null ? "" : n;
    }

    static List<Integer> commonPorts() { return new ArrayList<>(PORT_NAMES.keySet()); }

    /** Puertos para saber si un equipo está vivo. */
    static final int[] QUICK = {80, 443, 22, 445, 53, 8080, 62078};
    /** Puertos para adivinar qué tipo de equipo es. */
    static final List<Integer> TYPE_PORTS = Arrays.asList(
            21, 22, 23, 53, 80, 139, 443, 445, 554, 631, 3389, 5900, 8008, 8009, 8080, 9100, 37777, 62078);

    /** "80,443,1000-1100" → lista de puertos. Devuelve null si hay un error. */
    static List<Integer> parsePorts(String s) {
        List<Integer> r = new ArrayList<>();
        try {
            for (String part : s.split(",")) {
                part = part.trim();
                if (part.isEmpty()) continue;
                if (part.contains("-")) {
                    String[] ab = part.split("-");
                    int a = Integer.parseInt(ab[0].trim()), b = Integer.parseInt(ab[1].trim());
                    if (a < 1 || b > 65535 || a > b) return null;
                    for (int i = a; i <= b; i++) r.add(i);
                } else {
                    int p = Integer.parseInt(part);
                    if (p < 1 || p > 65535) return null;
                    r.add(p);
                }
            }
        } catch (Exception e) {
            return null;
        }
        return r.isEmpty() ? null : r;
    }

    /** 1 = abierto, 2 = rechazado (el equipo responde), 0 = sin respuesta */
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

    static List<Integer> portScan(final String ip, List<Integer> ports, final int timeout,
                                  int threads, final AtomicBoolean cancel) {
        final List<Integer> open = Collections.synchronizedList(new ArrayList<Integer>());
        ExecutorService ex = Executors.newFixedThreadPool(Math.max(1, Math.min(threads, ports.size())));
        for (final int p : ports) {
            ex.execute(() -> {
                if (cancel != null && cancel.get()) return;
                if (tcp(ip, p, timeout) == 1) open.add(p);
            });
        }
        ex.shutdown();
        try { ex.awaitTermination(15, TimeUnit.MINUTES); } catch (InterruptedException ignored) { }
        List<Integer> r = new ArrayList<>(open);
        Collections.sort(r);
        return r;
    }

    // ------------------------------------------------------------------ Wi-Fi / LAN
    static class Lan {
        String ip = "", gateway = "", prefix = "", mask = "", dns1 = "", dns2 = "";
        boolean ok;
    }

    static String ip(int i) {
        return (i & 0xff) + "." + ((i >> 8) & 0xff) + "." + ((i >> 16) & 0xff) + "." + ((i >> 24) & 0xff);
    }

    @SuppressWarnings("deprecation")
    static Lan lan(Context c) {
        Lan l = new Lan();
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            DhcpInfo d = wm.getDhcpInfo();
            if (d == null || d.ipAddress == 0) return l;
            l.ip = ip(d.ipAddress);
            l.gateway = ip(d.gateway);
            l.mask = ip(d.netmask);
            l.dns1 = d.dns1 == 0 ? "" : ip(d.dns1);
            l.dns2 = d.dns2 == 0 ? "" : ip(d.dns2);
            l.prefix = l.ip.substring(0, l.ip.lastIndexOf('.') + 1);
            l.ok = true;
        } catch (Exception ignored) { }
        return l;
    }

    // ------------------------------------------------------------------ descubrimiento
    /** Devuelve el equipo si responde, o null. */
    static Dev probe(String ip) {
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
        d.open.addAll(portScan(ip, TYPE_PORTS, 350, TYPE_PORTS.size(), null));
        try {
            String h = InetAddress.getByName(ip).getCanonicalHostName();
            if (!h.equals(ip)) d.host = h;
        } catch (Exception ignored) { }
        d.netbios = netbios(ip);
        return d;
    }

    // Android 10+ bloquea /proc/net/arp para apps normales; si falla, la MAC queda vacía.
    static Map<String, String> readArp() {
        Map<String, String> m = new HashMap<>();
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/net/arp"))) {
            br.readLine();
            String line;
            while ((line = br.readLine()) != null) {
                String[] c = line.trim().split("\\s+");
                if (c.length >= 4 && !c[3].equals("00:00:00:00:00:00")) m.put(c[0], c[3].toUpperCase(Locale.US));
            }
        } catch (Exception ignored) { }
        return m;
    }

    /** Nombre NetBIOS (equipos Windows, Samba, algunas impresoras y NAS). */
    static String netbios(String ip) {
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(600);
            byte[] q = new byte[50];
            q[0] = 0x12; q[1] = 0x34;          // id
            q[5] = 1;                          // 1 pregunta
            q[12] = 0x20;                      // nombre codificado de 32 letras
            q[13] = 'C'; q[14] = 'K';
            for (int i = 15; i < 45; i++) q[i] = 'A';
            q[45] = 0;
            q[46] = 0; q[47] = 0x21;           // tipo NBSTAT
            q[48] = 0; q[49] = 1;              // clase IN
            s.send(new DatagramPacket(q, q.length, InetAddress.getByName(ip), 137));
            byte[] buf = new byte[600];
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            s.receive(p);
            int len = p.getLength();
            int off = 12 + 34 + 4;             // cabecera + pregunta
            if (off >= len) return "";
            off += ((buf[off] & 0xC0) == 0xC0) ? 2 : 34;
            off += 10;                         // tipo, clase, ttl, longitud
            if (off >= len) return "";
            int count = buf[off] & 0xff;
            off++;
            String first = "";
            for (int i = 0; i < count && off + 18 <= len; i++, off += 18) {
                String name = new String(buf, off, 15, "US-ASCII").trim();
                int suffix = buf[off + 15] & 0xff;
                int flags = ((buf[off + 16] & 0xff) << 8) | (buf[off + 17] & 0xff);
                if (first.isEmpty()) first = name;
                if (suffix == 0 && (flags & 0x8000) == 0) return name;
            }
            return first;
        } catch (Exception e) {
            return "";
        }
    }

    /** UPnP/SSDP: TV, routers, consolas y otros anuncian aquí su descripción. */
    static Map<String, String> ssdp() {
        Map<String, String> m = new HashMap<>();
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(500);
            String q = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n"
                    + "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: ssdp:all\r\n\r\n";
            byte[] b = q.getBytes("US-ASCII");
            s.send(new DatagramPacket(b, b.length, InetAddress.getByName("239.255.255.250"), 1900));
            long end = System.currentTimeMillis() + 3000;
            byte[] buf = new byte[2048];
            while (System.currentTimeMillis() < end) {
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    s.receive(p);
                    String ip = p.getAddress().getHostAddress();
                    String txt = new String(p.getData(), 0, p.getLength(), "US-ASCII");
                    String server = "";
                    for (String line : txt.split("\r\n")) {
                        if (line.toLowerCase(Locale.US).startsWith("server:")) server = line.substring(7).trim();
                    }
                    if (!server.isEmpty() && !m.containsKey(ip)) m.put(ip, server);
                } catch (SocketTimeoutException ignored) { }
            }
        } catch (Exception ignored) { }
        return m;
    }

    // ------------------------------------------------------------------ ping / traceroute
    /** Ejecuta un comando y manda cada línea a out. Devuelve cuántas líneas salieron. */
    static int runProc(String[] cmd, AtomicBoolean cancel, Line out) {
        Process p = null;
        int n = 0;
        try {
            p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String s;
            while ((s = br.readLine()) != null) {
                n++;
                out.on(s);
                if (cancel != null && cancel.get()) break;
            }
        } catch (Exception e) {
            // sin salida: el que llama usa el método alterno
        } finally {
            if (p != null) p.destroy();
        }
        return n;
    }

    static void ping(String host, int count, AtomicBoolean cancel, Line out) {
        int n = runProc(new String[]{"ping", "-c", String.valueOf(count), "-W", "2", host}, cancel, out);
        if (n > 0) return;
        // Alterno si el teléfono no deja usar el comando ping
        out.on("PING " + host + " (método alterno)");
        int ok = 0;
        long sum = 0;
        for (int i = 1; i <= count; i++) {
            if (cancel != null && cancel.get()) break;
            long t = System.nanoTime();
            boolean up = false;
            try { up = InetAddress.getByName(host).isReachable(2000); } catch (Exception ignored) { }
            long ms = (System.nanoTime() - t) / 1000000;
            if (up) { ok++; sum += ms; out.on("respuesta icmp_seq=" + i + " tiempo=" + ms + " ms"); }
            else out.on("icmp_seq=" + i + " sin respuesta");
        }
        out.on(count + " enviados, " + ok + " recibidos" + (ok > 0 ? ", promedio " + (sum / ok) + " ms" : ""));
    }

    static void traceroute(String host, AtomicBoolean cancel, Line out) {
        String target;
        try { target = InetAddress.getByName(host).getHostAddress(); }
        catch (Exception e) { out.on("No se pudo resolver " + host); return; }
        out.on("Traceroute a " + host + " (" + target + ")");
        Pattern from = Pattern.compile("[Ff]rom ([0-9.]+)");
        for (int ttl = 1; ttl <= 30; ttl++) {
            if (cancel != null && cancel.get()) break;
            final StringBuilder all = new StringBuilder();
            long t = System.nanoTime();
            runProc(new String[]{"ping", "-c", "1", "-W", "2", "-t", String.valueOf(ttl), target}, cancel,
                    s -> all.append(s).append('\n'));
            long ms = (System.nanoTime() - t) / 1000000;
            String o = all.toString();
            Matcher m = from.matcher(o);
            String hop = m.find() ? m.group(1) : null;
            out.on(String.format(Locale.US, "%2d  %-16s %s", ttl, hop == null ? "*" : hop,
                    hop == null ? "sin respuesta" : ms + " ms"));
            if (o.contains("bytes from")) { out.on("Destino alcanzado."); return; }
            if (ttl == 1 && o.trim().isEmpty()) {
                out.on("Este teléfono no permite traceroute (el comando ping no está disponible).");
                return;
            }
        }
    }

    // ------------------------------------------------------------------ Wake-on-LAN
    static byte[] parseMac(String s) {
        String h = Oui.clean(s);
        if (h.length() != 12) return null;
        byte[] b = new byte[6];
        for (int i = 0; i < 6; i++) b[i] = (byte) Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
        return b;
    }

    /** Devuelve null si se envió, o el mensaje de error. */
    static String wol(String mac, String prefix) {
        byte[] m = parseMac(mac);
        if (m == null) return "MAC inválida. Ejemplo: AA:BB:CC:DD:EE:FF";
        byte[] pk = new byte[102];
        for (int i = 0; i < 6; i++) pk[i] = (byte) 0xFF;
        for (int i = 0; i < 16; i++) System.arraycopy(m, 0, pk, 6 + i * 6, 6);
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            List<String> targets = new ArrayList<>();
            if (prefix != null && !prefix.isEmpty()) targets.add(prefix + "255");
            targets.add("255.255.255.255");
            for (String t : targets) {
                for (int port : new int[]{9, 7}) {
                    s.send(new DatagramPacket(pk, pk.length, InetAddress.getByName(t), port));
                }
            }
            return null;
        } catch (Exception e) {
            return "No se pudo enviar: " + e.getMessage();
        }
    }

    // ------------------------------------------------------------------ HTTP
    static HttpURLConnection open(String url, String method) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "NetScan");
        c.setRequestMethod(method);
        return c;
    }

    static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toString("UTF-8");
    }

    static String get(String url, String accept) throws IOException {
        HttpURLConnection c = open(url, "GET");
        if (accept != null) c.setRequestProperty("Accept", accept);
        try {
            int code = c.getResponseCode();
            if (code >= 400) throw new IOException("HTTP " + code);
            return readAll(c.getInputStream());
        } finally {
            c.disconnect();
        }
    }

    /** IP pública, proveedor y ubicación aproximada. */
    static JSONObject publicInfo() throws Exception {
        return new JSONObject(get("https://speed.cloudflare.com/meta", null));
    }

    static String vendorOnline(String mac) {
        try {
            return get("https://api.macvendors.com/" + Oui.clean(mac), null).trim();
        } catch (Exception e) {
            return "";
        }
    }

    // ------------------------------------------------------------------ velocidad
    /** {latencia mínima ms, jitter ms} */
    static double[] latency() throws IOException {
        List<Double> v = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            long t = System.nanoTime();
            HttpURLConnection c = open("https://speed.cloudflare.com/__down?bytes=0", "GET");
            c.getResponseCode();
            readAll(c.getInputStream());
            double ms = (System.nanoTime() - t) / 1e6;
            if (i > 0) v.add(ms);   // la primera incluye el saludo TLS
        }
        double min = Double.MAX_VALUE, jit = 0;
        for (int i = 0; i < v.size(); i++) {
            min = Math.min(min, v.get(i));
            if (i > 0) jit += Math.abs(v.get(i) - v.get(i - 1));
        }
        return new double[]{min, v.size() > 1 ? jit / (v.size() - 1) : 0};
    }

    static double download(long ms, AtomicBoolean cancel, Prog prog) throws IOException {
        HttpURLConnection c = open("https://speed.cloudflare.com/__down?bytes=200000000", "GET");
        long t0 = System.nanoTime(), last = t0, total = 0;
        try (InputStream in = c.getInputStream()) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                long now = System.nanoTime();
                if (now - last > 300000000L) {
                    prog.on(total * 8 / 1e6 / ((now - t0) / 1e9));
                    last = now;
                }
                if ((now - t0) / 1e6 > ms || cancel.get()) break;
            }
        } finally {
            c.disconnect();
        }
        return total * 8 / 1e6 / Math.max(0.001, (System.nanoTime() - t0) / 1e9);
    }

    static double upload(long ms, AtomicBoolean cancel, Prog prog) throws IOException {
        final int chunk = 2000000;
        byte[] data = new byte[32768];
        new java.util.Random().nextBytes(data);
        long t0 = System.nanoTime(), last = t0, total = 0;
        while ((System.nanoTime() - t0) / 1e6 < ms && !cancel.get()) {
            HttpURLConnection c = open("https://speed.cloudflare.com/__up", "POST");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(chunk);
            try {
                try (OutputStream os = c.getOutputStream()) {
                    int sent = 0;
                    while (sent < chunk) {
                        int n = Math.min(data.length, chunk - sent);
                        os.write(data, 0, n);
                        sent += n;
                        total += n;
                        long now = System.nanoTime();
                        if (now - last > 300000000L) {
                            prog.on(total * 8 / 1e6 / ((now - t0) / 1e9));
                            last = now;
                        }
                        if (cancel.get()) break;
                    }
                }
                c.getResponseCode();
            } finally {
                c.disconnect();
            }
        }
        return total * 8 / 1e6 / Math.max(0.001, (System.nanoTime() - t0) / 1e9);
    }
}
