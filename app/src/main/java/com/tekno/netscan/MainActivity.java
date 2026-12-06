package com.tekno.netscan;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {

    private static final long CHECK_EVERY_MS = 60L * 60 * 1000;   // revisa actualización como máximo cada hora

    private Store store;
    private Screen[] screens;
    private TextView[] tabs;
    private FrameLayout content;
    private TextView banner;
    private DevicesScreen devices;
    private SettingsScreen settings;
    private int current = -1;
    private boolean updating;
    private Updater.Info pending;   // actualización que espera el permiso "instalar apps"

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);

        devices = new DevicesScreen(this, store);
        settings = new SettingsScreen(this, store);
        screens = new Screen[]{devices, new ToolsScreen(this), new WifiScreen(this), new SpeedScreen(this), settings};
        String[] names = {"📡\nEquipos", "🛠\nHerramientas", "📶\nWi-Fi", "🚀\nVelocidad", "⚙\nAjustes"};

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        banner = Ui.text(this, "", 13, 0xFFFFFFFF, true);
        banner.setBackgroundColor(Ui.PRIMARY);
        banner.setGravity(Gravity.CENTER);
        int p = Ui.dp(this, 8);
        banner.setPadding(p, p, p, p);
        banner.setVisibility(View.GONE);
        root.addView(banner, new LinearLayout.LayoutParams(-1, -2));

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(0xFFEEEEEE);
        tabs = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView t = Ui.text(this, names[i], 11, Ui.GRAY, false);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, p, 0, p);
            t.setOnClickListener(v -> select(idx));
            tabs[i] = t;
            bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);

        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 1);
        }
        select(0);
    }

    private void select(int i) {
        if (i == current) { screens[i].onShow(); return; }
        current = i;
        content.removeAllViews();
        content.addView(screens[i].view());
        for (int k = 0; k < tabs.length; k++) {
            tabs[k].setTextColor(k == i ? Ui.PRIMARY : Ui.GRAY);
            tabs[k].setTypeface(null, k == i ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
        screens[i].onShow();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (current >= 0) screens[current].onShow();

        // Volvió de la pantalla de permisos "instalar apps desconocidas"
        if (pending != null && canInstall()) {
            Updater.Info info = pending;
            pending = null;
            startUpdate(info);
            return;
        }
        if (store.autoUpdate() && !updating && System.currentTimeMillis() - store.lastCheck() > CHECK_EVERY_MS) {
            checkUpdate(false);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        devices.onPermissionChanged();
        if (current >= 0) screens[current].onShow();
    }

    // ------------------------------------------------------------------ actualizaciones
    private boolean canInstall() {
        return Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls();
    }

    /** manual = true cuando el usuario toca "Buscar actualización ahora". */
    void checkUpdate(final boolean manual) {
        if (updating) return;
        if (manual) Ui.toast(this, "Buscando actualización…");
        Updater.check((info, err) -> Ui.post(() -> {
            store.setLastCheck(System.currentTimeMillis());
            settings.refresh();
            if (err != null) {
                if (manual) Ui.toast(this, "No se pudo buscar: " + err);
                return;
            }
            if (info == null) {
                if (manual) Ui.toast(this, "Ya tienes la última versión (" + BuildConfig.VERSION_NAME + ").");
                return;
            }
            if (store.autoUpdate() && !manual) startUpdate(info);
            else askUpdate(info);
        }));
    }

    private void askUpdate(final Updater.Info info) {
        new AlertDialog.Builder(this)
                .setTitle("Hay una versión nueva")
                .setMessage(info.name + "\n\nSe descargará y luego Android te pedirá confirmar la instalación.")
                .setPositiveButton("Actualizar", (d, w) -> startUpdate(info))
                .setNegativeButton("Después", null)
                .show();
    }

    private void startUpdate(final Updater.Info info) {
        if (updating) return;
        if (!canInstall()) {
            pending = info;
            new AlertDialog.Builder(this)
                    .setTitle("Permiso necesario")
                    .setMessage("Para actualizarse sola, NetScan necesita el permiso “Instalar apps "
                            + "desconocidas”. Actívalo en la pantalla que se abre y vuelve a la app.")
                    .setPositiveButton("Abrir", (d, w) -> startActivity(new Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))))
                    .setNegativeButton("Cancelar", (d, w) -> pending = null)
                    .show();
            return;
        }
        updating = true;
        banner.setVisibility(View.VISIBLE);
        banner.setText("⬇ Descargando actualización " + info.name + "…");
        Updater.install(getApplicationContext(), info,
                pct -> Ui.post(() -> banner.setText("⬇ Descargando actualización " + info.name + "… " + pct + "%")),
                err -> Ui.post(() -> {
                    updating = false;
                    if (err == null) {
                        banner.setText("✔ Lista. Confirma la instalación cuando Android lo pida.");
                    } else {
                        banner.setVisibility(View.GONE);
                        Ui.toast(this, "No se pudo descargar la actualización: " + err);
                    }
                }));
    }
}
