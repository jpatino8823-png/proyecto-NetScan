package com.tekno.netscan;

import android.content.Context;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

/** Datos de la conexión Wi-Fi actual. */
final class Wifi {
    private Wifi() { }

    @SuppressWarnings("deprecation")
    static WifiInfo info(Context c) {
        WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        return wm.getConnectionInfo();
    }

    /** Nombre de la red, o "" si Android no lo entrega (falta permiso o ubicación apagada). */
    static String ssid(Context c) {
        WifiInfo w = info(c);
        if (w == null) return "";
        String s = w.getSSID();
        if (s == null || s.contains("unknown")) return "";
        return s.replace("\"", "");
    }

    static int channel(int freq) {
        if (freq >= 2412 && freq <= 2472) return (freq - 2412) / 5 + 1;
        if (freq == 2484) return 14;
        if (freq >= 5000 && freq < 5950) return (freq - 5000) / 5;
        if (freq >= 5955) return (freq - 5950) / 5;
        return 0;
    }

    static String band(int freq) {
        if (freq < 3000) return "2.4 GHz";
        if (freq < 5950) return "5 GHz";
        return "6 GHz";
    }

    static int quality(int rssi) {
        return Math.max(0, Math.min(100, 2 * (rssi + 100)));
    }

    static String security(String caps) {
        if (caps == null) return "?";
        if (caps.contains("SAE")) return "WPA3";
        if (caps.contains("WPA2") || caps.contains("RSN")) return "WPA2";
        if (caps.contains("WPA")) return "WPA";
        if (caps.contains("WEP")) return "WEP";
        return "Abierta";
    }
}
