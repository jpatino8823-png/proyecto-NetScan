package com.tekno.netscan;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

/** Ajustes y equipos conocidos (guardados en el teléfono). */
final class Store {
    private final SharedPreferences sp;
    private JSONObject known;

    Store(Context c) {
        sp = c.getSharedPreferences("netscan", Context.MODE_PRIVATE);
        try { known = new JSONObject(sp.getString("known", "{}")); } catch (Exception e) { known = new JSONObject(); }
    }

    // ---- ajustes ----
    boolean autoUpdate() { return sp.getBoolean("autoUpdate", true); }
    void setAutoUpdate(boolean v) { sp.edit().putBoolean("autoUpdate", v).apply(); }
    boolean autoScan() { return sp.getBoolean("autoScan", true); }
    void setAutoScan(boolean v) { sp.edit().putBoolean("autoScan", v).apply(); }
    long lastCheck() { return sp.getLong("lastCheck", 0); }
    void setLastCheck(long t) { sp.edit().putLong("lastCheck", t).apply(); }

    // ---- equipos conocidos ----
    int knownCount() { return known.length(); }

    boolean trusted(String key) {
        JSONObject o = known.optJSONObject(key);
        return o != null && o.optBoolean("trusted", false);
    }

    String name(String key) {
        JSONObject o = known.optJSONObject(key);
        return o == null ? "" : o.optString("name", "");
    }

    private JSONObject obj(String key) {
        JSONObject o = known.optJSONObject(key);
        if (o == null) {
            o = new JSONObject();
            try { known.put(key, o); } catch (JSONException ignored) { }
        }
        return o;
    }

    void setName(String key, String name) {
        try { obj(key).put("name", name); } catch (JSONException ignored) { }
        save();
    }

    void setTrusted(String key, boolean trusted) {
        try { obj(key).put("trusted", trusted); } catch (JSONException ignored) { }
        save();
    }

    void touch(String key) {
        try {
            JSONObject o = obj(key);
            long now = System.currentTimeMillis();
            if (!o.has("first")) o.put("first", now);
            o.put("last", now);
        } catch (JSONException ignored) { }
    }

    void save() { sp.edit().putString("known", known.toString()).apply(); }

    void clearKnown() {
        known = new JSONObject();
        save();
    }
}
