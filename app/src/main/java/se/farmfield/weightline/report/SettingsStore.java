package se.farmfield.weightline.report;

import android.content.Context;
import android.content.SharedPreferences;

final class SettingsStore {
    private final SharedPreferences preferences;
    SettingsStore(Context context) { preferences = context.getSharedPreferences("weightline_report_settings", Context.MODE_PRIVATE); }
    String get(String key) { return preferences.getString(key, ""); }
    void put(String key, String value) { preferences.edit().putString(key, value).apply(); }
}
