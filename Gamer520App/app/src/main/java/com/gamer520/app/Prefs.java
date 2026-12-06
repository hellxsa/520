package com.gamer520.app;

import android.content.Context;
import android.content.SharedPreferences;

/** Tiny settings store. */
public final class Prefs {

    private static final String FILE = "g520_settings";

    private final SharedPreferences sp;

    public Prefs(Context context) {
        sp = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public boolean adblock() {
        return sp.getBoolean("adblock", true);
    }

    public void setAdblock(boolean value) {
        sp.edit().putBoolean("adblock", value).apply();
    }

    public boolean autoScan() {
        return sp.getBoolean("auto_scan", true);
    }

    public void setAutoScan(boolean value) {
        sp.edit().putBoolean("auto_scan", value).apply();
    }

    public boolean autoCopy() {
        return sp.getBoolean("auto_copy", true);
    }

    public void setAutoCopy(boolean value) {
        sp.edit().putBoolean("auto_copy", value).apply();
    }

    public int textZoom() {
        return sp.getInt("text_zoom", 100);
    }

    public void setTextZoom(int value) {
        sp.edit().putInt("text_zoom", value).apply();
    }

    public String lastUrl() {
        return sp.getString("last_url", "https://www.gamer520.com/");
    }

    public void setLastUrl(String url) {
        if (url != null) sp.edit().putString("last_url", url).apply();
    }
}
