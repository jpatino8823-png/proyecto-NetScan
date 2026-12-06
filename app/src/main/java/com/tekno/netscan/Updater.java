package com.tekno.netscan;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;

/**
 * Busca la última Release en GitHub (tag "build-N"), descarga el APK y se lo
 * entrega al instalador de Android.
 */
final class Updater {
    private Updater() { }

    static class Info {
        int code;
        String name = "";
        String url = "";
        long size;
    }

    interface Check { void done(Info info, String error); }      // info == null → ya está al día
    interface Progress { void on(int percent); }
    interface Done { void on(String error); }                    // error == null → entregado al instalador

    static boolean configured() { return !BuildConfig.UPDATE_REPO.isEmpty(); }

    static void check(final Check cb) {
        Net.POOL.execute(() -> {
            if (!configured()) {
                cb.done(null, "Esta versión no sabe de qué repositorio actualizarse "
                        + "(compílala con GitHub Actions).");
                return;
            }
            try {
                String body = Net.get("https://api.github.com/repos/" + BuildConfig.UPDATE_REPO
                        + "/releases/latest", "application/vnd.github+json");
                JSONObject o = new JSONObject(body);
                String tag = o.getString("tag_name");
                int code = Integer.parseInt(tag.replaceAll("[^0-9]", ""));
                if (code <= BuildConfig.VERSION_CODE) {
                    cb.done(null, null);
                    return;
                }
                JSONArray assets = o.getJSONArray("assets");
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.getString("name").endsWith(".apk")) {
                        Info info = new Info();
                        info.code = code;
                        info.name = o.optString("name", tag);
                        info.url = a.getString("browser_download_url");
                        info.size = a.optLong("size", 0);
                        cb.done(info, null);
                        return;
                    }
                }
                cb.done(null, "La versión nueva no trae APK.");
            } catch (Exception e) {
                String m = String.valueOf(e.getMessage());
                if (m.contains("404")) m = "No hay versiones publicadas (o el repositorio es privado).";
                cb.done(null, m);
            }
        });
    }

    /** Descarga el APK directo a una sesión de instalación y la confirma. */
    static void install(final Context ctx, final Info info, final Progress prog, final Done done) {
        Net.POOL.execute(() -> {
            PackageInstaller.Session session = null;
            try {
                PackageInstaller pi = ctx.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams sp =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                sp.setAppPackageName(ctx.getPackageName());
                if (Build.VERSION.SDK_INT >= 31) {
                    // Android 12+: puede instalar sin pedir confirmación cuando las condiciones lo permiten
                    sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                }
                int id = pi.createSession(sp);
                session = pi.openSession(id);

                HttpURLConnection c = Net.open(info.url, "GET");
                c.setReadTimeout(30000);
                long len = info.size > 0 ? info.size : c.getContentLengthLong();
                try (InputStream in = c.getInputStream();
                     OutputStream out = session.openWrite("NetScan.apk", 0, len > 0 ? len : -1)) {
                    byte[] buf = new byte[65536];
                    long total = 0;
                    int n, lastPct = -1;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        total += n;
                        if (len > 0) {
                            int pct = (int) (total * 100 / len);
                            if (pct != lastPct) { lastPct = pct; prog.on(pct); }
                        }
                    }
                    session.fsync(out);
                } finally {
                    c.disconnect();
                }

                Intent it = new Intent(ctx, UpdateReceiver.class).setAction(UpdateReceiver.ACTION);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                PendingIntent pe = PendingIntent.getBroadcast(ctx, id, it, flags);
                session.commit(pe.getIntentSender());
                done.on(null);
            } catch (Exception e) {
                if (session != null) {
                    try { session.abandon(); } catch (Exception ignored) { }
                }
                done.on(String.valueOf(e.getMessage()));
            } finally {
                if (session != null) {
                    try { session.close(); } catch (Exception ignored) { }
                }
            }
        });
    }
}
