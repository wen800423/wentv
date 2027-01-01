package com.xingmu.tv.ui;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

/**
 * Remembers the last focused child so returning to a tab restores remote-control focus.
 */
public abstract class BaseFragment extends Fragment {

    private View lastFocused;

    /** Requests the page's preferred initial focus (implemented by each tab). */
    public abstract void focusDefault();

    /** Called by MainActivity after the fragment becomes visible. */
    public void onPageShown() {
        final View root = getView();
        if (root == null) return;
        root.post(new Runnable() {
            @Override
            public void run() {
                if (!isAdded() || getView() == null || !getView().isShown()) return;
                if (lastFocused != null && lastFocused.getWindowToken() != null
                        && lastFocused.isShown() && lastFocused.isFocusable()
                        && lastFocused.getParent() != null) {
                    if (lastFocused.requestFocus()) return;
                }
                focusDefault();
            }
        });
    }

    protected boolean hasOwnFocus() {
        View root = getView();
        return root != null && root.findFocus() != null;
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (hidden) {
            View root = getView();
            View f = root == null ? null : root.findFocus();
            if (f != null && f != root) lastFocused = f;
        }
    }

    @Override
    public void onViewCreated(View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        lastFocused = null;
    }

    /** Subclasses can clear a stale focus target after rebuilding their content. */
    protected void clearLastFocused() {
        lastFocused = null;
    }
}
