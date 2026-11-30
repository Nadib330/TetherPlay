package org.schabi.newpipe.settings;

import android.os.Bundle;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;

import androidx.annotation.NonNull;

import org.schabi.newpipe.MainActivity;
import org.schabi.newpipe.R;
import org.schabi.newpipe.util.ReleaseVersionUtil;

public class MainSettingsFragment extends BasePreferenceFragment {
    public static final boolean DEBUG = MainActivity.DEBUG;

    private SettingsActivity settingsActivity;

    @Override
    public void onCreatePreferences(final Bundle savedInstanceState, final String rootKey) {
        addPreferencesFromResourceRegistry();

        setHasOptionsMenu(true); // Otherwise onCreateOptionsMenu is not called

        // Hide upstream NewPipe update preferences in TetherPipe
        final androidx.preference.Preference updatePref =
                findPreference(getString(R.string.update_pref_screen_key));
        if (updatePref != null && updatePref.getParent() != null) {
            updatePref.getParent().removePreference(updatePref);
        }
        defaultPreferences.edit().putBoolean(getString(R.string.update_app_key), false).apply();

        // Hide debug preferences in RELEASE build variant
        if (!DEBUG) {
            final androidx.preference.Preference debugPref =
                    findPreference(getString(R.string.debug_pref_screen_key));
            if (debugPref != null && debugPref.getParent() != null) {
                debugPref.getParent().removePreference(debugPref);
            }
        }

        final androidx.preference.Preference openLinksPref =
                findPreference(getString(R.string.open_links_pref_key));
        if (openLinksPref != null) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                openLinksPref.setOnPreferenceClickListener(p -> {
                    try {
                        final android.content.Intent intent = new android.content.Intent(
                                android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                                android.net.Uri.parse("package:" + requireContext().getPackageName())
                        );
                        startActivity(intent);
                    } catch (final Exception ignored) {
                        // Ignore on devices without default-links settings activity
                    }
                    return true;
                });
            } else if (openLinksPref.getParent() != null) {
                openLinksPref.getParent().removePreference(openLinksPref);
            }
        }

        final androidx.preference.Preference aboutPref =
                findPreference(getString(R.string.about_pref_key));
        if (aboutPref != null) {
            aboutPref.setSummary("TetherPlay v" + org.schabi.newpipe.BuildConfig.VERSION_NAME);
            aboutPref.setOnPreferenceClickListener(p -> {
                startActivity(com.rpooi3.tetherpipe.about.TetherPipeAboutActivity
                        .createIntent(requireContext()));
                return true;
            });
        }

        final androidx.preference.Preference faqPref =
                findPreference(getString(R.string.faq_pref_key));
        if (faqPref != null) {
            faqPref.setOnPreferenceClickListener(p -> {
                startActivity(com.rpooi3.tetherpipe.settings.TetherPipeFaqActivity
                        .createIntent(requireContext()));
                return true;
            });
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        final androidx.preference.Preference ytPref =
                findPreference(getString(R.string.youtube_account_pref_screen_key));
        if (ytPref != null && getContext() != null) {
            if (com.rpooi3.tetherpipe.auth.YouTubeAuthManager.isLoggedIn(requireContext())) {
                final String name = com.rpooi3.tetherpipe.auth.YouTubeAuthManager
                        .getAccountName(requireContext());
                ytPref.setSummary(name.isEmpty()
                        ? getString(R.string.youtube_account_category_summary)
                        : name);
            } else {
                ytPref.setSummary(R.string.youtube_account_category_summary);
            }
        }
    }

    @Override
    public void onCreateOptionsMenu(
            @NonNull final Menu menu,
            @NonNull final MenuInflater inflater
    ) {
        super.onCreateOptionsMenu(menu, inflater);
        // Settings search intentionally removed in TetherPipe v2.2.3
        settingsActivity = (SettingsActivity) getActivity();
        if (settingsActivity != null) {
            settingsActivity.setMenuSearchItem(null);
        }
    }

    @Override
    public void onDestroy() {
        // Unlink activity so that we don't get memory problems
        if (settingsActivity != null) {
            settingsActivity.setMenuSearchItem(null);
            settingsActivity = null;
        }
        super.onDestroy();
    }
}
