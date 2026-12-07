package com.tekno.netscan;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.SSLException;

/**
 * Motor de la prueba de velocidad.
 * - Varios servidores: si uno no responde o está bloqueado, prueba el siguiente.
 * - Varias conexiones en paralelo (una sola no llena una línea rápida).
 * - Ignora el arranque lento inicial de TCP para medir la velocidad real.
 * - Cada error dice el servidor y el motivo.
 */
final class Speed {
    private Speed() { }

    static final class Server {
        final String name, ping, down, up;   // up puede ser null
        final boolean head;                  // el ping usa HEAD (sin descargar nada)
        Server(String name, String ping, String down, String up, boolean head) {
            this.name = name;
            this.ping = ping;
            this.down = down;
            this.up = up;
            this.head = head;
        }
    }

    static final Server[] SERVERS = {
            new Server("Cloudflare",
                    "https://speed.cloudflare.com/__down?bytes=0",
                    "https://speed.cloudflare.com/__down?bytes=25000000",
                    "https://speed.cloudflare.com/__up", false),
            new Server("Tele2",
                    "https://speedtest.tele2.net/100MB.zip",
                    "https://speedtest.tele2.net/100MB.zip",
                    "https://speedtest.tele2.net/upload.php", true),
            new Server("CacheFly",
                    "https://cachefly.cachefly.net/100mb.test",
                    "https://cachefly.cachefly.net/100mb.test",
                    null, true),
            new Server("OVH",
                    "https://proof.ovh.net/files/100Mb.dat",
                    "https://proof.ovh.net/files/100Mb.dat",
                    null, true),
    };

    /** Resultado de buscar un servidor que responda. */
    static final class Pick {
        Server server;
        double latency, jitter;
        String errors = "";
    }

    /** Resultado de una medición de velocidad. */
    static final class Result {
        double mbps;
        Server server;
        String errors = "";
    }

    // ------------------------------------------------------------------ utilidades
    static HttpURLConnection open(String url, String method) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(10000);
        c.setUseCaches(false);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36");
        c.setRequestProperty("Accept-Encoding", "identity");   // sin compresión: medimos bytes reales
        c.setRequestProperty("Cache-Control", "no-cache");
        if (url.contains("cloudflare")) {
            c.setRequestProperty("Origin", "https://speed.cloudflare.com");
            c.setRequestProperty("Referer", "https://speed.cloudflare.com/");
        }
        c.setRequestMethod(method);
        return c;
    }

    /** Explica el error en español, con el servidor delante. */
    static String why(Server s, Exception e) {
        String m;
        if (e instanceof UnknownHostException) {
            m = "no se pudo resolver el nombre (sin Internet, DNS o sitio bloqueado)";
        } else if (e instanceof SocketTimeoutException) {
            m = "tiempo agotado (la red tarda demasiado o bloquea el sitio)";
        } else if (e instanceof ConnectException) {
            m = "no se pudo conectar (sitio bloqueado o sin Internet)";
        } else if (e instanceof SSLException) {
            m = "error de seguridad TLS (revisa la fecha y hora del teléfono o si hay un proxy)";
        } else {
            m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            if (m.startsWith(s.name + ":")) return m;   // ya trae el servidor delante
        }
        return s.name + ": " + m;
    }

    private static void drain(InputStream in) throws IOException {
        byte[] b = new byte[8192];
        while (in.read(b) > 0) { /* descarta */ }
    }

    // ------------------------------------------------------------------ latencia
    private static double[] latency(Server s) throws IOException {
        List<Double> v = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            long t = System.nanoTime();
            HttpURLConnection c = open(s.ping, s.head ? "HEAD" : "GET");
            int code = c.getResponseCode();
            if (code >= 400) {
                c.disconnect();
                throw new IOException(s.name + ": el servidor respondió HTTP " + code);
            }
            if (!s.head) {
                try (InputStream in = c.getInputStream()) { drain(in); }
            }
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

    /** Busca el primer servidor que responda. server == null si ninguno respondió. */
    static Pick pick(Net.Line status, AtomicBoolean cancel) {
        Pick p = new Pick();
        StringBuilder errs = new StringBuilder();
        for (Server s : SERVERS) {
            if (cancel.get()) return p;
            status.on("Conectando con " + s.name + "…");
            try {
                double[] l = latency(s);
                p.server = s;
                p.latency = l[0];
                p.jitter = l[1];
                return p;
            } catch (Exception e) {
                errs.append("\n• ").append(why(s, e));
            }
        }
        p.errors = errs.toString();
        return p;
    }

    // ------------------------------------------------------------------ medidor
    /** Mide Mbps ignorando el primer segundo y medio (arranque lento de TCP). */
    private static final class Meter {
        final long t0 = System.nanoTime();
        final AtomicLong total = new AtomicLong();
        private long warmT, warmB;

        double rate() {
            long now = System.nanoTime();
            double sec = (now - t0) / 1e9;
            long b = total.get();
            if (warmT == 0 && sec >= 1.5) { warmT = now; warmB = b; }
            if (warmT != 0 && now - warmT > 500000000L) {
                return (b - warmB) * 8 / 1e6 / ((now - warmT) / 1e9);
            }
            return sec > 0.2 ? b * 8 / 1e6 / sec : 0;
        }
    }

    // ------------------------------------------------------------------ descarga
    private static double download(final Server s, long ms, final AtomicBoolean cancel,
                                   final Net.Prog prog) throws IOException {
        final int threads = 4;
        final Meter meter = new Meter();
        final AtomicBoolean stop = new AtomicBoolean();
        final AtomicReference<IOException> err = new AtomicReference<>();
        final CountDownLatch latch = new CountDownLatch(threads);

        for (int i = 0; i < threads; i++) {
            Net.POOL.execute(() -> {
                byte[] buf = new byte[65536];
                int fails = 0;
                try {
                    while (!stop.get() && !cancel.get()) {
                        HttpURLConnection c = null;
                        try {
                            c = open(s.down, "GET");
                            int code = c.getResponseCode();
                            if (code >= 400) throw new IOException(s.name + ": el servidor respondió HTTP " + code);
                            try (InputStream in = c.getInputStream()) {
                                int n;
                                while ((n = in.read(buf)) > 0) {
                                    meter.total.addAndGet(n);
                                    if (stop.get() || cancel.get()) break;
                                }
                            }
                            fails = 0;
                        } catch (IOException e) {
                            if (stop.get() || cancel.get()) break;
                            err.compareAndSet(null, e);
                            if (++fails >= 3) break;        // 3 fallos seguidos: este hilo se rinde
                            try { Thread.sleep(300); } catch (InterruptedException ie) { break; }
                        } finally {
                            if (c != null) c.disconnect();
                        }
                    }
                } finally {
                    latch.countDown();
                }
            });
        }
        return supervise(meter, stop, cancel, latch, ms, prog, err, s);
    }

    // ------------------------------------------------------------------ subida
    private static double upload(final Server s, long ms, final AtomicBoolean cancel,
                                 final Net.Prog prog) throws IOException {
        final int threads = 3;
        final int body = 2 * 1024 * 1024;
        final Meter meter = new Meter();
        final AtomicBoolean stop = new AtomicBoolean();
        final AtomicReference<IOException> err = new AtomicReference<>();
        final CountDownLatch latch = new CountDownLatch(threads);

        for (int i = 0; i < threads; i++) {
            Net.POOL.execute(() -> {
                byte[] data = new byte[32768];
                new Random().nextBytes(data);
                int fails = 0;
                try {
                    while (!stop.get() && !cancel.get()) {
                        HttpURLConnection c = null;
                        try {
                            c = open(s.up, "POST");
                            c.setDoOutput(true);
                            c.setRequestProperty("Content-Type", "application/octet-stream");
                            c.setFixedLengthStreamingMode(body);
                            try (OutputStream os = c.getOutputStream()) {
                                int sent = 0;
                                while (sent < body) {
                                    int n = Math.min(data.length, body - sent);
                                    os.write(data, 0, n);
                                    sent += n;
                                    meter.total.addAndGet(n);
                                    if (stop.get() || cancel.get()) break;
                                }
                            }
                            if (!stop.get() && !cancel.get()) {
                                int code = c.getResponseCode();
                                if (code >= 400) throw new IOException(s.name + ": el servidor respondió HTTP " + code);
                            }
                            fails = 0;
                        } catch (IOException e) {
                            if (stop.get() || cancel.get()) break;
                            err.compareAndSet(null, e);
                            if (++fails >= 3) break;
                            try { Thread.sleep(300); } catch (InterruptedException ie) { break; }
                        } finally {
                            if (c != null) c.disconnect();
                        }
                    }
                } finally {
                    latch.countDown();
                }
            });
        }
        return supervise(meter, stop, cancel, latch, ms, prog, err, s);
    }

    /** Espera el tiempo de la prueba, informa el progreso y devuelve la velocidad final. */
    private static double supervise(Meter meter, AtomicBoolean stop, AtomicBoolean cancel,
                                    CountDownLatch latch, long ms, Net.Prog prog,
                                    AtomicReference<IOException> err, Server s) throws IOException {
        long limit = ms * 1000000L;
        while (latch.getCount() > 0 && !cancel.get()) {
            try {
                latch.await(300, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                break;
            }
            long el = System.nanoTime() - meter.t0;
            double r = meter.rate();
            if (r > 0) prog.on(r);
            if (el >= limit) break;
            // no llega nada y ya hubo errores: no tiene sentido seguir esperando
            if (err.get() != null && meter.total.get() == 0 && el > 4000000000L) break;
        }
        stop.set(true);
        long tot = meter.total.get();
        if (tot == 0) {
            IOException e = err.get();
            if (e != null) throw e;
            if (!cancel.get()) throw new IOException(s.name + ": no se recibió ningún dato");
            return 0;
        }
        double fin = meter.rate();
        if (fin <= 0) {   // se cortó antes de poder medir con calma: usa el promedio total
            fin = tot * 8 / 1e6 / Math.max(0.2, (System.nanoTime() - meter.t0) / 1e9);
        }
        return fin;
    }

    // ------------------------------------------------------------------ con respaldo
    /** Descarga con el servidor elegido; si falla sin datos, prueba los demás. */
    static Result downloadAuto(Server first, long ms, AtomicBoolean cancel, Net.Prog prog) {
        Result r = new Result();
        StringBuilder errs = new StringBuilder();
        List<Server> order = new ArrayList<>();
        order.add(first);
        for (Server s : SERVERS) if (s != first) order.add(s);
        for (Server s : order) {
            if (cancel.get()) break;
            try {
                r.mbps = download(s, ms, cancel, prog);
                r.server = s;
                r.errors = errs.toString();
                return r;
            } catch (Exception e) {
                errs.append("\n• ").append(why(s, e));
            }
        }
        r.errors = errs.toString();
        return r;
    }

    /** Subida: usa el servidor elegido si admite subida; si no o si falla, prueba los demás. */
    static Result uploadAuto(Server first, long ms, AtomicBoolean cancel, Net.Prog prog) {
        Result r = new Result();
        StringBuilder errs = new StringBuilder();
        List<Server> order = new ArrayList<>();
        if (first != null && first.up != null) order.add(first);
        for (Server s : SERVERS) if (s.up != null && s != first) order.add(s);
        for (Server s : order) {
            if (cancel.get()) break;
            try {
                r.mbps = upload(s, ms, cancel, prog);
                r.server = s;
                r.errors = errs.toString();
                return r;
            } catch (Exception e) {
                errs.append("\n• ").append(why(s, e));
            }
        }
        r.errors = errs.toString();
        return r;
    }
}
