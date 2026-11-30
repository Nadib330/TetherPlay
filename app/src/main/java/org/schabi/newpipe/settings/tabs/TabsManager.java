package org.schabi.newpipe.settings.tabs;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Toast;

import androidx.preference.PreferenceManager;

import org.schabi.newpipe.R;

import java.util.List;

public final class TabsManager {
    private final SharedPreferences sharedPreferences;
    private final String savedTabsKey;
    private final Context context;
    private SavedTabsChangeListener savedTabsChangeListener;
    private SharedPreferences.OnSharedPreferenceChangeListener preferenceChangeListener;

    private TabsManager(final Context context) {
        this.context = context;
        this.sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context);
        this.savedTabsKey = context.getString(R.string.saved_tabs_key);
    }

    public static TabsManager getManager(final Context context) {
        return new TabsManager(context);
    }

    private static final String SHORTS_MIGRATED_KEY = "tetherpipe_shorts_tab_migrated_v230";

    public List<Tab> getTabs() {
        final String savedJson = sharedPreferences.getString(savedTabsKey, null);
        try {
            final List<Tab> tabs = TabsJsonHelper.getTabsFromJson(savedJson);
            if (!sharedPreferences.getBoolean(SHORTS_MIGRATED_KEY, false)) {
                sharedPreferences.edit().putBoolean(SHORTS_MIGRATED_KEY, true).apply();
                if (savedJson != null && !savedJson.isEmpty()) {
                    final boolean hasShorts = tabs.stream()
                            .anyMatch(t -> t instanceof Tab.ShortsTab);
                    if (!hasShorts) {
                        final java.util.ArrayList<Tab> migrated = new java.util.ArrayList<>(tabs);
                        int insertIdx = -1;
                        for (int i = 0; i < migrated.size(); i++) {
                            if (migrated.get(i) instanceof Tab.HomeTab) {
                                insertIdx = i + 1;
                                break;
                            }
                        }
                        if (insertIdx < 0) {
                            for (int i = 0; i < migrated.size(); i++) {
                                if (migrated.get(i) instanceof Tab.SubscriptionsTab) {
                                    insertIdx = i;
                                    break;
                                }
                            }
                        }
                        if (insertIdx < 0) {
                            insertIdx = Math.min(1, migrated.size());
                        }
                        migrated.add(insertIdx, Tab.Type.SHORTS.getTab());
                        saveTabs(migrated);
                        return migrated;
                    }
                }
            }
            return tabs;
        } catch (final TabsJsonHelper.InvalidJsonException e) {
            Toast.makeText(context, R.string.saved_tabs_invalid_json, Toast.LENGTH_SHORT).show();
            return getDefaultTabs();
        }
    }

    public void saveTabs(final List<Tab> tabList) {
        final String jsonToSave = TabsJsonHelper.getJsonToSave(tabList);
        sharedPreferences.edit().putString(savedTabsKey, jsonToSave).apply();
    }

    public void resetTabs() {
        sharedPreferences.edit().remove(savedTabsKey).apply();
    }

    public List<Tab> getDefaultTabs() {
        return TabsJsonHelper.getDefaultTabs();
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Listener
    //////////////////////////////////////////////////////////////////////////*/

    public void setSavedTabsListener(final SavedTabsChangeListener listener) {
        if (preferenceChangeListener != null) {
            sharedPreferences.unregisterOnSharedPreferenceChangeListener(preferenceChangeListener);
        }
        savedTabsChangeListener = listener;
        preferenceChangeListener = getPreferenceChangeListener();
        sharedPreferences.registerOnSharedPreferenceChangeListener(preferenceChangeListener);
    }

    public void unsetSavedTabsListener() {
        if (preferenceChangeListener != null) {
            sharedPreferences.unregisterOnSharedPreferenceChangeListener(preferenceChangeListener);
        }
        preferenceChangeListener = null;
        savedTabsChangeListener = null;
    }

    private SharedPreferences.OnSharedPreferenceChangeListener getPreferenceChangeListener() {
        return (sp, key) -> {
            if (savedTabsKey.equals(key) && savedTabsChangeListener != null) {
                savedTabsChangeListener.onTabsChanged();
            }
        };
    }

    public interface SavedTabsChangeListener {
        void onTabsChanged();
    }
}
