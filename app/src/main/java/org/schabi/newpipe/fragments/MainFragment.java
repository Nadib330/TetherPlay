package org.schabi.newpipe.fragments;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentStatePagerAdapterMenuWorkaround;
import androidx.preference.PreferenceManager;
import androidx.viewpager.widget.ViewPager;

import com.google.android.material.tabs.TabLayout;

import org.schabi.newpipe.BaseFragment;
import org.schabi.newpipe.R;
import org.schabi.newpipe.databinding.FragmentMainBinding;
import org.schabi.newpipe.error.ErrorInfo;
import org.schabi.newpipe.error.ErrorUtil;
import org.schabi.newpipe.error.UserAction;
import org.schabi.newpipe.local.playlist.LocalPlaylistFragment;
import org.schabi.newpipe.settings.tabs.Tab;
import org.schabi.newpipe.settings.tabs.TabsManager;
import org.schabi.newpipe.util.NavigationHelper;
import org.schabi.newpipe.util.ServiceHelper;
import org.schabi.newpipe.util.ThemeHelper;

import java.util.ArrayList;
import java.util.List;

public class MainFragment extends BaseFragment
        implements TabLayout.OnTabSelectedListener, BackPressable {
    private FragmentMainBinding binding;
    private SelectedTabsPagerAdapter pagerAdapter;

    private final List<Tab> tabsList = new ArrayList<>();
    private TabsManager tabsManager;

    private boolean hasTabsChanged = false;
    private boolean syncingNavSelection = false;

    private SharedPreferences prefs;
    private boolean youtubeRestrictedModeEnabled;
    private String youtubeRestrictedModeEnabledKey;
    private boolean mainTabsPositionBottom;
    private String mainTabsPositionKey;

    private final ViewPager.SimpleOnPageChangeListener pageChangeListener =
            new ViewPager.SimpleOnPageChangeListener() {
                @Override
                public void onPageScrolled(final int position,
                                           final float positionOffset,
                                           final int positionOffsetPixels) {
                    if (binding != null
                            && binding.bottomNavigation.getVisibility() == View.VISIBLE) {
                        binding.bottomNavigation.onPageScrolled(position, positionOffset);
                    }
                }

                @Override
                public void onPageScrollStateChanged(final int state) {
                    if (binding != null
                            && binding.bottomNavigation.getVisibility() == View.VISIBLE) {
                        binding.bottomNavigation.onPageScrollStateChanged(state);
                    }
                }

                @Override
                public void onPageSelected(final int position) {
                    updateTitleForTab(position);
                    if (binding != null
                            && binding.bottomNavigation.getVisibility() == View.VISIBLE
                            && position < binding.bottomNavigation.getItemCount()) {
                        syncingNavSelection = true;
                        binding.bottomNavigation.setSelectedIndex(position, true);
                        syncingNavSelection = false;
                    }
                }
            };

    /*//////////////////////////////////////////////////////////////////////////
    // Fragment's LifeCycle
    //////////////////////////////////////////////////////////////////////////*/

    @Override
    public void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
        tabsManager = TabsManager.getManager(activity);
        tabsManager.setSavedTabsListener(() -> {
            if (DEBUG) {
                Log.d(TAG, "TabsManager.SavedTabsChangeListener: "
                        + "onTabsChanged called, isResumed = " + isResumed());
            }
            if (isResumed()) {
                setupTabs();
            } else {
                hasTabsChanged = true;
            }
        });

        prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
        youtubeRestrictedModeEnabledKey = getString(R.string.youtube_restricted_mode_enabled);
        youtubeRestrictedModeEnabled = prefs.getBoolean(youtubeRestrictedModeEnabledKey, false);
        mainTabsPositionKey = getString(R.string.main_tabs_position_key);
        mainTabsPositionBottom = prefs.getBoolean(mainTabsPositionKey, true);
    }

    @Override
    public View onCreateView(@NonNull final LayoutInflater inflater,
                             @Nullable final ViewGroup container,
                             @Nullable final Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_main, container, false);
    }

    @Override
    protected void initViews(final View rootView, final Bundle savedInstanceState) {
        super.initViews(rootView, savedInstanceState);

        binding = FragmentMainBinding.bind(rootView);

        binding.mainTabLayout.setupWithViewPager(binding.pager);
        binding.mainTabLayout.addOnTabSelectedListener(this);
        binding.pager.addOnPageChangeListener(pageChangeListener);

        binding.bottomNavigation.setOnItemSelectedListener(pos -> {
            if (!syncingNavSelection && binding != null) {
                if (pos >= 0 && pos < tabsList.size()) {
                    binding.pager.setCurrentItem(pos, true);
                    updateTitleForTab(pos);
                }
            }
        });

        setupTabs();
        updateTabLayoutPosition();
    }

    @Override
    public void onResume() {
        super.onResume();

        final boolean newYoutubeRestrictedModeEnabled =
                prefs.getBoolean(youtubeRestrictedModeEnabledKey, false);
        if (youtubeRestrictedModeEnabled != newYoutubeRestrictedModeEnabled || hasTabsChanged) {
            youtubeRestrictedModeEnabled = newYoutubeRestrictedModeEnabled;
            setupTabs();
        }

        final boolean newMainTabsPosition = prefs.getBoolean(mainTabsPositionKey, true);
        if (mainTabsPositionBottom != newMainTabsPosition) {
            mainTabsPositionBottom = newMainTabsPosition;
            updateTabLayoutPosition();
        }
        syncToolbarVisibilityForCurrentTab();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        tabsManager.unsetSavedTabsListener();
        if (binding != null) {
            binding.pager.removeOnPageChangeListener(pageChangeListener);
            binding.pager.setAdapter(null);
            binding = null;
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Menu
    //////////////////////////////////////////////////////////////////////////*/

    @Override
    public void onCreateOptionsMenu(@NonNull final Menu menu,
                                    @NonNull final MenuInflater inflater) {
        super.onCreateOptionsMenu(menu, inflater);
        if (DEBUG) {
            Log.d(TAG, "onCreateOptionsMenu() called with: "
                    + "menu = [" + menu + "], inflater = [" + inflater + "]");
        }
        inflater.inflate(R.menu.menu_main_fragment, menu);

        final ActionBar supportActionBar = activity.getSupportActionBar();
        if (supportActionBar != null) {
            supportActionBar.setDisplayHomeAsUpEnabled(false);
        }
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (item.getItemId() == R.id.action_search) {
            try {
                NavigationHelper.openSearchFragment(getFM(),
                        ServiceHelper.getSelectedServiceId(activity), "");
            } catch (final Exception e) {
                ErrorUtil.showUiErrorSnackbar(this, "Opening search fragment", e);
            }
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Tabs
    //////////////////////////////////////////////////////////////////////////*/

    private void setupTabs() {
        tabsList.clear();
        tabsList.addAll(tabsManager.getTabs());

        if (pagerAdapter == null || !pagerAdapter.sameTabs(tabsList)) {
            pagerAdapter = new SelectedTabsPagerAdapter(requireContext(),
                    getChildFragmentManager(), tabsList);
        }

        binding.pager.setAdapter(null);
        binding.pager.setAdapter(pagerAdapter);

        updateTabsIconAndDescription();
        updateBottomNavigationItems();
        updateTabLayoutPosition();

        final int currentItem = binding.pager.getCurrentItem();
        if (!tabsList.isEmpty() && currentItem >= 0 && currentItem < tabsList.size()) {
            updateTitleForTab(currentItem);
        }

        hasTabsChanged = false;
    }

    private void updateBottomNavigationItems() {
        final int count = Math.min(tabsList.size(), 5);
        final List<com.rpooi3.tetherpipe.ui.MorphingBottomNavBar.NavItem> navItems =
                new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            final Tab tab = tabsList.get(i);
            navItems.add(new com.rpooi3.tetherpipe.ui.MorphingBottomNavBar.NavItem(
                    i,
                    tab.getTabName(requireContext()),
                    tab.getTabIconRes(requireContext())
            ));
        }
        final int current = Math.max(0, Math.min(binding.pager.getCurrentItem(),
                Math.max(0, count - 1)));
        syncingNavSelection = true;
        binding.bottomNavigation.setItems(navItems, current);
        syncingNavSelection = false;
    }

    private void updateTabsIconAndDescription() {
        for (int i = 0; i < tabsList.size(); i++) {
            final TabLayout.Tab tabToSet = binding.mainTabLayout.getTabAt(i);
            if (tabToSet != null) {
                final Tab tab = tabsList.get(i);
                tabToSet.setIcon(tab.getTabIconRes(requireContext()));
                tabToSet.setText(tab.getTabName(requireContext()));
                tabToSet.setContentDescription(tab.getTabName(requireContext()));
            }
        }
    }

    @Override
    public boolean onBackPressed() {
        if (binding != null && pagerAdapter != null) {
            final Fragment current = pagerAdapter.getCurrentPrimaryFragment();
            if (current instanceof BackPressable && ((BackPressable) current).onBackPressed()) {
                return true;
            }
        }
        return false;
    }

    public int getBottomBarHeight() {
        if (binding == null || binding.bottomNavigation.getVisibility() != View.VISIBLE) {
            return 0;
        }
        final int measured = binding.bottomNavigation.getHeight();
        if (measured > 0) {
            return measured;
        }
        return Math.round(52 * getResources().getDisplayMetrics().density);
    }

    public void setMiniPlayerInset(final int miniPlayerHeight) {
        if (binding == null) {
            return;
        }
        final ViewGroup.LayoutParams rawLp = binding.pager.getLayoutParams();
        if (rawLp instanceof android.widget.RelativeLayout.LayoutParams) {
            final android.widget.RelativeLayout.LayoutParams lp =
                    (android.widget.RelativeLayout.LayoutParams) rawLp;
            if (lp.bottomMargin != miniPlayerHeight) {
                lp.bottomMargin = miniPlayerHeight;
                binding.pager.setLayoutParams(lp);
            }
        }
    }

    public void syncToolbarVisibilityForCurrentTab() {
        if (binding == null) {
            return;
        }
        final int pos = binding.pager.getCurrentItem();
        if (pos >= 0 && pos < tabsList.size()) {
            final Tab tab = tabsList.get(pos);
            final boolean hideTopToolbar =
                    tab instanceof Tab.HomeTab
                            || tab instanceof Tab.ShortsTab
                            || tab instanceof Tab.ProfileTab;
            if (activity instanceof org.schabi.newpipe.MainActivity) {
                ((org.schabi.newpipe.MainActivity) activity)
                        .setMainToolbarVisible(!hideTopToolbar);
            }
        }
    }

    private void updateTitleForTab(final int tabPosition) {
        if (tabPosition >= 0 && tabPosition < tabsList.size()) {
            setTitle(tabsList.get(tabPosition).getTabName(requireContext()));
            syncToolbarVisibilityForCurrentTab();
        }
    }

    public void commitPlaylistTabs() {
        if (pagerAdapter != null) {
            pagerAdapter.getLocalPlaylistFragments()
                    .forEach(LocalPlaylistFragment::saveImmediate);
        }
    }

    private void updateTabLayoutPosition() {
        final boolean useBottomNav = mainTabsPositionBottom && tabsList.size() <= 5;
        binding.bottomNavigation.setVisibility(useBottomNav ? View.VISIBLE : View.GONE);
        binding.mainTabLayout.setVisibility(useBottomNav ? View.GONE : View.VISIBLE);
        binding.bottomNavigation.post(() -> {
            if (isAdded() && getActivity() != null) {
                final Fragment playerFrag = getActivity().getSupportFragmentManager()
                        .findFragmentById(R.id.fragment_player_holder);
                if (playerFrag instanceof org.schabi.newpipe.fragments.detail.VideoDetailFragment) {
                    ((org.schabi.newpipe.fragments.detail.VideoDetailFragment) playerFrag)
                            .refreshMiniPlayerPosition();
                }
            }
        });

        if (!useBottomNav) {
            @ColorInt final int activeColor = ThemeHelper.resolveColorFromAttr(
                    requireContext(), com.google.android.material.R.attr.colorPrimary);
            @ColorInt final int inactiveColor = ThemeHelper.resolveColorFromAttr(
                    requireContext(), com.google.android.material.R.attr.colorOnSurfaceVariant);
            final ColorStateList tabColors = new ColorStateList(
                    new int[][]{
                            new int[]{android.R.attr.state_selected},
                            new int[]{}
                    },
                    new int[]{activeColor, inactiveColor}
            );
            binding.mainTabLayout.setTabRippleColor(ColorStateList.valueOf(activeColor).withAlpha(32));
            binding.mainTabLayout.setTabIconTint(tabColors);
            binding.mainTabLayout.setTabTextColors(tabColors);
            binding.mainTabLayout.setSelectedTabIndicatorColor(activeColor);
        }
    }

    @Override
    public void onTabSelected(final TabLayout.Tab selectedTab) {
        if (DEBUG) {
            Log.d(TAG, "onTabSelected() called with: selectedTab = [" + selectedTab + "]");
        }
        updateTitleForTab(selectedTab.getPosition());
    }

    @Override
    public void onTabUnselected(final TabLayout.Tab tab) { }

    @Override
    public void onTabReselected(final TabLayout.Tab tab) {
        if (DEBUG) {
            Log.d(TAG, "onTabReselected() called with: tab = [" + tab + "]");
        }
        updateTitleForTab(tab.getPosition());
    }

    public static final class SelectedTabsPagerAdapter
            extends FragmentStatePagerAdapterMenuWorkaround {
        private final Context context;
        private final List<Tab> internalTabsList;
        private final List<LocalPlaylistFragment> localPlaylistFragments = new ArrayList<>();
        private Fragment currentPrimaryFragment;

        private SelectedTabsPagerAdapter(final Context context,
                                         final FragmentManager fragmentManager,
                                         final List<Tab> tabsList) {
            super(fragmentManager, BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT);
            this.context = context;
            this.internalTabsList = new ArrayList<>(tabsList);
        }

        @Override
        public void setPrimaryItem(@NonNull final ViewGroup container,
                                   final int position,
                                   @NonNull final Object object) {
            super.setPrimaryItem(container, position, object);
            if (object instanceof Fragment) {
                currentPrimaryFragment = (Fragment) object;
            }
        }

        @Nullable
        public Fragment getCurrentPrimaryFragment() {
            return currentPrimaryFragment;
        }

        @NonNull
        @Override
        public Fragment getItem(final int position) {
            final Tab tab = internalTabsList.get(position);

            final Fragment fragment;
            try {
                fragment = tab.getFragment(context);
            } catch (final Throwable t) {
                return new BlankFragment(new ErrorInfo(t, UserAction.GETTING_MAIN_SCREEN_TAB,
                        "Tab " + tab.getClass().getSimpleName() + ":" + tab.getTabName(context)));
            }

            if (fragment instanceof BaseFragment) {
                ((BaseFragment) fragment).useAsFrontPage(true);
            }

            if (fragment instanceof LocalPlaylistFragment) {
                localPlaylistFragments.add((LocalPlaylistFragment) fragment);
            }

            return fragment;
        }

        public List<LocalPlaylistFragment> getLocalPlaylistFragments() {
            return localPlaylistFragments;
        }

        @Override
        public int getItemPosition(@NonNull final Object object) {
            return POSITION_NONE;
        }

        @Override
        public int getCount() {
            return internalTabsList.size();
        }

        public boolean sameTabs(final List<Tab> tabsToCompare) {
            return internalTabsList.equals(tabsToCompare);
        }
    }
}
