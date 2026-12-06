package com.tekno.netscan;

import android.app.AlertDialog;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.Date;

/** Pestaña "Ajustes": actualización automática, escaneo al abrir y equipos conocidos. */
final class SettingsScreen extends Screen {
    private final MainActivity act;
    private final Store store;
    private final ScrollView root;
    private final TextView version;

    SettingsScreen(MainActivity a, Store s) {
        act = a;
        store = s;
        int p = Ui.dp(a, 12);
        LinearLayout box = Ui.vertical(a);
        box.setPadding(p, p, p, p);

        LinearLayout c1 = Ui.card(a);
        c1.addView(Ui.text(a, "Actualizaciones", 16, Ui.PRIMARY, true));
        version = Ui.text(a, "", 14, Ui.TEXT, false);
        c1.addView(version);
        Switch auto = new Switch(a);
        auto.setText("Actualizar automáticamente");
        auto.setChecked(store.autoUpdate());
        auto.setOnCheckedChangeListener((b, on) -> store.setAutoUpdate(on));
        c1.addView(auto);
        c1.addView(Ui.text(a, "Busca una versión nueva al abrir la app, la descarga sola y Android te pide "
                + "un toque para confirmar la instalación.", 12, Ui.GRAY, false));
        c1.addView(Ui.button(a, "🔄 Buscar actualización ahora", v -> act.checkUpdate(true)));
        box.addView(c1);

        LinearLayout c2 = Ui.card(a);
        c2.addView(Ui.text(a, "Escaneo", 16, Ui.PRIMARY, true));
        Switch scan = new Switch(a);
        scan.setText("Escanear la red al abrir la app");
        scan.setChecked(store.autoScan());
        scan.setOnCheckedChangeListener((b, on) -> store.setAutoScan(on));
        c2.addView(scan);
        c2.addView(Ui.button(a, "🗑 Olvidar equipos conocidos", v ->
                new AlertDialog.Builder(act)
                        .setTitle("¿Olvidar equipos?")
                        .setMessage("Se borran los nombres y la confianza. El próximo escaneo vuelve a "
                                + "marcar todo como conocido.")
                        .setPositiveButton("Olvidar", (d, w) -> {
                            store.clearKnown();
                            Ui.toast(act, "Listo.");
                        })
                        .setNegativeButton("Cancelar", null)
                        .show()));
        box.addView(c2);

        root = new ScrollView(a);
        root.addView(box);
    }

    @Override
    View view() { return root; }

    @Override
    void onShow() { refresh(); }

    void refresh() {
        long t = store.lastCheck();
        version.setText("Versión instalada: " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")"
                + "\nRepositorio: " + (BuildConfig.UPDATE_REPO.isEmpty() ? "—" : BuildConfig.UPDATE_REPO)
                + "\nÚltima búsqueda: " + (t == 0 ? "nunca"
                : DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(t))));
    }
}
