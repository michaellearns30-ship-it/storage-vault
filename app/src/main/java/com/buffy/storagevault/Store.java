package com.buffy.storagevault;

import android.content.Context;
import android.content.SharedPreferences;

/** Small settings store. Nothing secret lives here except the picker URI grant. */
public final class Store {
    public static final String DEFAULT_TOPIC = "bloodxcode-storage-9482";
    public static final String DEFAULT_REPLY_TOPIC = DEFAULT_TOPIC + "-reply";
    private static final String PREFS = "storage_vault";

    private Store() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String folderUri(Context c) {
        return prefs(c).getString("folder_uri", "");
    }

    public static void setFolderUri(Context c, String uri) {
        prefs(c).edit().putString("folder_uri", uri == null ? "" : uri).apply();
    }

    public static boolean hasFolder(Context c) {
        return !folderUri(c).isEmpty();
    }

    public static String topic(Context c) {
        String t = prefs(c).getString("topic", DEFAULT_TOPIC).trim();
        return t.isEmpty() ? DEFAULT_TOPIC : t;
    }

    public static void setTopic(Context c, String topic) {
        String t = topic == null ? "" : topic.trim();
        prefs(c).edit().putString("topic", t.isEmpty() ? DEFAULT_TOPIC : t).apply();
    }

    public static String replyTopic(Context c) {
        String t = prefs(c).getString("reply_topic", "").trim();
        return t.isEmpty() ? topic(c) + "-reply" : t;
    }

    public static void setReplyTopic(Context c, String topic) {
        String t = topic == null ? "" : topic.trim();
        prefs(c).edit().putString("reply_topic", t.isEmpty() ? topic(c) + "-reply" : t).apply();
    }

    public static boolean enabled(Context c) {
        return prefs(c).getBoolean("enabled", false);
    }

    public static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean("enabled", on).apply();
    }

    public static String status(Context c) {
        return prefs(c).getString("status", "Not started");
    }

    public static void setStatus(Context c, String status) {
        prefs(c).edit().putString("status", status == null ? "" : status).apply();
    }

    public static String lastJob(Context c) {
        return prefs(c).getString("last_job", "");
    }

    public static void setLastJob(Context c, String text) {
        prefs(c).edit().putString("last_job", text == null ? "" : text).apply();
    }
}
