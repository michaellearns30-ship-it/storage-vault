package com.buffy.storagevault;

import org.json.JSONArray;
import org.json.JSONObject;

/** Small helpers so JSON building in the app stays short. */
final class J {
    private J() {}

    static JSONObject obj(Object... kv) {
        try {
            JSONObject o = new JSONObject();
            for (int i = 0; i + 1 < kv.length; i += 2) {
                Object v = kv[i + 1];
                o.put(String.valueOf(kv[i]), v == null ? JSONObject.NULL : v);
            }
            return o;
        } catch (Exception e) {
            throw new IllegalStateException("JSON build failed: " + e.getMessage());
        }
    }

    static JSONArray arr() {
        return new JSONArray();
    }

    static JSONArray add(JSONArray a, Object v) {
        try {
            a.put(v == null ? JSONObject.NULL : v);
        } catch (Exception e) {
            throw new IllegalStateException("JSON add failed: " + e.getMessage());
        }
        return a;
    }
}
