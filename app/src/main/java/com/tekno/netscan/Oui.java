package com.tekno.netscan;

import java.util.HashMap;
import java.util.Map;

/**
 * Tabla pequeña de fabricantes por los primeros 3 bytes de la MAC.
 * Para el resto, el botón "Fabricante en línea" consulta api.macvendors.com.
 */
final class Oui {
    private Oui() { }

    private static final Map<String, String> M = new HashMap<>();

    private static void add(String vendor, String... prefixes) {
        for (String p : prefixes) M.put(p, vendor);
    }

    static {
        add("Raspberry Pi", "B827EB", "DCA632", "E45F01", "D83ADD");
        add("VMware", "000C29", "005056", "000569");
        add("VirtualBox", "080027");
        add("Hikvision", "4419B6", "BCAD28", "C056E3", "2857BE", "4CBD8F", "54C415", "A41437", "1868CB");
        add("Dahua", "3CEF8C", "4C11BF", "9002A9", "E0508B", "9C8ECD", "38AF29", "BC325F");
        add("TP-Link", "50C7BF", "F4F26D", "14CC20", "A0F3C1", "98DAC4", "EC086B", "30B5C2");
        add("Ubiquiti", "24A43C", "44D9E7", "788A20", "F09FC2", "802AA8", "0418D6", "FCECDA");
        add("MikroTik", "4C5E0C", "D4CA6D", "E48D8C", "64D154", "2CC81B");
        add("Apple", "3C0754", "A45E60", "F01898", "28CFE9", "9801A7", "BC926B", "000393", "000A95", "0017F2");
        add("Huawei", "001E10", "00E0FC");
        add("Cisco", "00000C");
        add("Netgear", "00146C");
        add("D-Link", "001CF0", "1CBDB9");
    }

    static String clean(String mac) {
        return mac == null ? "" : mac.replaceAll("[^0-9A-Fa-f]", "").toUpperCase();
    }

    static String vendor(String mac) {
        String c = clean(mac);
        if (c.length() < 6) return "";
        String v = M.get(c.substring(0, 6));
        return v == null ? "" : v;
    }

    /** Los teléfonos modernos usan una MAC aleatoria (bit "administrada localmente" activo). */
    static boolean randomized(String mac) {
        String c = clean(mac);
        if (c.length() < 2) return false;
        int first = Integer.parseInt(c.substring(0, 2), 16);
        return (first & 0x02) != 0;
    }
}
