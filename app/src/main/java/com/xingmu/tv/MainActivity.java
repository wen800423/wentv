package com.xingmu.tv;

import android.os.Bundle;
import android.view.View;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;

import com.xingmu.tv.ui.BaseActivity;
import com.xingmu.tv.ui.BaseFragment;

/**
 * Single-activity TV shell: a floating top tab bar over the content + five D-pad friendly pages.
 * Fragments are added lazily and hidden/shown so scroll position and loaded content survive tab switches.
 */
public class MainActivity extends BaseActivity {

    private static final String KEY_PAGE = "current_page";
    private static final String TAG_PREFIX = "page_";

    private static final int[] NAV_IDS = {
            R.id.nav_home, R.id.nav_search, R.id.nav_library, R.id.nav_sources, R.id.nav_settings
    };
    private static final int[] NAV_LABELS = {
            R.string.nav_home, R.string.nav_search, R.string.nav_library, R.string.nav_sources, R.string.nav_settings
    };
    private final BaseFragment[] pages = new BaseFragment[5];
    private final View[] navViews = new View[5];
    private int currentPage = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        setupNav();

        FragmentManager fm = getSupportFragmentManager();
        for (int i = 0; i < 5; i++) {
            Fragment f = fm.findFragmentByTag(TAG_PREFIX + i);
            if (f instanceof BaseFragment) pages[i] = (BaseFragment) f;
        }
        int start = savedInstanceState == null ? 0 : savedInstanceState.getInt(KEY_PAGE, 0);
        if (start < 0 || start >= 5) start = 0;
        showPage(start, true);
    }

    private void setupNav() {
        for (int i = 0; i < 5; i++) {
            final int index = i;
            View item = findViewById(NAV_IDS[i]);
            navViews[i] = item;
            if (item == null) continue;
            TextViewCompatHelper.setText(item, R.id.nav_label, getString(NAV_LABELS[i]));
            com.xingmu.tv.ui.Ui.focusScale(item, 1.04f);
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (index == currentPage) {
                        if (pages[index] != null) pages[index].onPageShown();
                    } else {
                        showPage(index, true);
                    }
                }
            });
        }
    }

    private BaseFragment createPage(int index) {
        switch (index) {
            case 0:
                return new HomeFragment();
            case 1:
                return new SearchFragment();
            case 2:
                return new LibraryFragment();
            case 3:
                return new SourcesFragment();
            case 4:
                return new SettingsFragment();
            default:
                return new HomeFragment();
        }
    }

    public void showPage(int index, boolean focusContent) {
        if (index < 0 || index >= pages.length) return;
        FragmentManager fm = getSupportFragmentManager();
        FragmentTransaction tx = fm.beginTransaction();
        BaseFragment target = pages[index];
        boolean animate = currentPage >= 0 && currentPage != index;
        if (target == null) {
            target = createPage(index);
            pages[index] = target;
            tx.add(R.id.fragment_container, target, TAG_PREFIX + index);
        } else if (target.isHidden()) {
            tx.show(target);
        }
        for (int i = 0; i < pages.length; i++) {
            if (i != index && pages[i] != null && !pages[i].isHidden()) {
                tx.hide(pages[i]);
            }
        }
        tx.commitNowAllowingStateLoss();
        currentPage = index;
        updateNavSelection();
        if (animate && target.getView() != null) {
            com.xingmu.tv.ui.Ui.pageEnter(target.getView());
        }
        if (focusContent) target.onPageShown();
    }

    private void updateNavSelection() {
        for (int i = 0; i < navViews.length; i++) {
            View item = navViews[i];
            if (item == null) continue;
            boolean selected = (i == currentPage);
            item.setSelected(selected);
            View label = item.findViewById(R.id.nav_label);
            if (label != null) label.setSelected(selected);
            View underline = item.findViewById(R.id.nav_underline);
            if (underline != null) underline.setSelected(selected);
        }
    }

    /** Called after SourcesFragment switches to a new site. */
    public void onSourceChanged() {
        if (pages[0] instanceof HomeFragment) ((HomeFragment) pages[0]).onSourceChanged();
        if (pages[1] instanceof SearchFragment) ((SearchFragment) pages[1]).onSourceChanged();
        if (pages[2] instanceof LibraryFragment) ((LibraryFragment) pages[2]).onSourceChanged();
    }

    /** Called by Settings after local-only data (recent / favorites) was cleared. */
    public void refreshHomeLocal() {
        if (pages[0] instanceof HomeFragment) ((HomeFragment) pages[0]).refreshLocalSections();
    }

    public void openSourcesPage() {
        showPage(3, true);
    }

    public void goHomePage() {
        showPage(0, true);
    }

    @Override
    public void onBackPressed() {
        if (currentPage != 0) {
            showPage(0, true);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(KEY_PAGE, Math.max(0, currentPage));
    }

    /** Tiny helper to avoid repeating findViewById + cast for the nav label. */
    private static final class TextViewCompatHelper {
        static void setText(View root, int id, CharSequence text) {
            View v = root.findViewById(id);
            if (v instanceof android.widget.TextView) ((android.widget.TextView) v).setText(text);
        }
    }
}
