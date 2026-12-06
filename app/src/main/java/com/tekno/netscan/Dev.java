package com.tekno.netscan;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Un equipo encontrado en la red. */
class Dev {
    String ip = "", host = "", mac = "", vendor = "", netbios = "", upnp = "";
    long ms;
    final List<Integer> open = new ArrayList<>();
    boolean isNew, isGateway, isMe;

    int last() {
        try { return Integer.parseInt(ip.substring(ip.lastIndexOf('.') + 1)); } catch (Exception e) { return 0; }
    }

    /** Clave para recordar el equipo: la MAC si Android la deja ver, si no la IP. */
    String key() { return mac.isEmpty() ? ip : mac; }

    boolean has(int port) { return open.contains(port); }

    String type() {
        String v = vendor.toLowerCase(Locale.US);
        if (isGateway) return "📡 Router";
        if (isMe) return "📲 Este teléfono";
        if (v.contains("hikvision") || v.contains("dahua") || has(554) || has(37777)) return "📹 Cámara / NVR";
        if (has(9100) || has(631)) return "🖨 Impresora";
        if (has(62078)) return "📱 iPhone / iPad";
        if (has(8008) || has(8009)) return "📺 Chromecast / TV";
        if (v.contains("raspberry")) return "🍓 Raspberry Pi";
        if (v.contains("vmware") || v.contains("virtualbox")) return "🖥 Máquina virtual";
        if (v.contains("tp-link") || v.contains("ubiquiti") || v.contains("mikrotik")
                || v.contains("netgear") || v.contains("d-link") || v.contains("cisco")) return "🌐 Equipo de red";
        if (v.contains("apple")) return "🍎 Equipo Apple";
        if (has(3389) || has(445) || has(139)) return "💻 PC / NAS";
        if (has(22)) return "🖥 Servidor / Linux";
        if (has(80) || has(443) || has(8080)) return "🌐 Equipo con web";
        if (Oui.randomized(mac)) return "📱 Teléfono (MAC privada)";
        return "❓ Dispositivo";
    }
}
