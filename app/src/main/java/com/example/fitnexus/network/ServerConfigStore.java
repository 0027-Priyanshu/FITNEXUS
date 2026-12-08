package com.example.fitnexus.network;

import android.content.Context;
import android.content.SharedPreferences;
import com.example.fitnexus.BuildConfig;

/**
 * Stores configurable FITNEXUS backend base URL, defaulting to BuildConfig.API_BASE_URL
 * (http://10.0.2.2:8080/ for Android emulator access to host backend).
 */
public class ServerConfigStore {

    private static final String PREFS_NAME = "fitnexus_server_prefs";
    private static final String KEY_BASE_URL = "api_base_url";

    private final SharedPreferences prefs;

    public ServerConfigStore(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public String getBaseUrl() {
        String stored = prefs.getString(KEY_BASE_URL, null);
        if (stored == null || stored.trim().isEmpty()) {
            return normalizeUrl(BuildConfig.API_BASE_URL);
        }
        return normalizeUrl(stored);
    }

    public void setBaseUrl(String url) {
        String normalized = normalizeUrl(url);
        prefs.edit().putString(KEY_BASE_URL, normalized).apply();
    }

    public void resetToDefault() {
        prefs.edit().remove(KEY_BASE_URL).apply();
    }

    public String getDefaultBaseUrl() {
        return normalizeUrl(BuildConfig.API_BASE_URL);
    }

    public static String normalizeUrl(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return BuildConfig.API_BASE_URL;
        }
        String trimmed = raw.trim();
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            trimmed = "http://" + trimmed;
        }
        if (!trimmed.endsWith("/")) {
            trimmed = trimmed + "/";
        }
        return trimmed;
    }
}
