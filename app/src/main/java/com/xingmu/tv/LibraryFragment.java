package com.xingmu.tv;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.xingmu.tv.data.Models;
import com.xingmu.tv.data.Repo;
import com.xingmu.tv.ui.BaseFragment;
import com.xingmu.tv.ui.PosterAdapter;
import com.xingmu.tv.ui.Ui;

import java.util.ArrayList;
import java.util.List;

/** Category chips + paginated poster grid for the current site. */
public class LibraryFragment extends BaseFragment implements View.OnClickListener {

    private LinearLayout chipsContainer;
    private RecyclerView grid;
    private TextView sourceLabel;
    private LinearLayout stateView;
    private ProgressBar progress;
    private ProgressBar more;
    private TextView stateTitle;
    private TextView stateText;
    private TextView retry;
    private TextView endText;

    private PosterAdapter adapter;
    private GridLayoutManager glm;
    private List<Models.Category> categories = new ArrayList<>();
    private String selectedTypeId = null;
    private int page = 1;
    private boolean hasMore = true;
    private boolean loadingFirst = false;
    private boolean loadingMore = false;
    private boolean dirty = true;
    private int reqSeq = 0;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_library, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        chipsContainer = view.findViewById(R.id.library_chips);
        grid = view.findViewById(R.id.library_grid);
        sourceLabel = view.findViewById(R.id.library_source);
        stateView = view.findViewById(R.id.library_state);
        progress = view.findViewById(R.id.library_progress);
        more = view.findViewById(R.id.library_more);
        stateTitle = view.findViewById(R.id.library_state_title);
        stateText = view.findViewById(R.id.library_state_text);
        retry = view.findViewById(R.id.library_retry);
        endText = view.findViewById(R.id.library_end_text);

        sourceLabel.setFocusable(false);
        sourceLabel.setClickable(false);
        Ui.focusScale(retry, 1.05f);
        retry.setOnClickListener(this);

        final int columns = getResources().getInteger(R.integer.grid_columns);
        glm = new GridLayoutManager(requireContext(), columns);
        grid.setLayoutManager(glm);
        int halfGap = getResources().getDimensionPixelSize(R.dimen.card_gap) / 2;
        grid.setPadding(halfGap, 0, halfGap, 0);
        grid.setClipToPadding(false);
        grid.setItemAnimator(null);
        adapter = new PosterAdapter(requireContext(), true, new PosterAdapter.Listener() {
            @Override
            public void onItemClick(int position, PosterAdapter.PosterItem item) {
                if (item.payload instanceof Models.Video) {
                    Models.Video v = (Models.Video) item.payload;
                    DetailActivity.start(requireContext(), v.siteApi, v.siteKey, v.siteName, v.id, v.name,
                            v.pic, v.remarks, v.year, v.typeName, false);
                }
            }
        });
        grid.setAdapter(adapter);
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                super.onScrolled(recyclerView, dx, dy);
                if (dy <= 0 || loadingFirst || loadingMore || !hasMore) return;
                int total = adapter.getItemCount();
                if (total == 0) return;
                int last = glm.findLastVisibleItemPosition();
                if (last >= total - columns - 1) loadNextPage();
            }
        });
    }

    private boolean isPageVisible() {
        return isAdded() && !isHidden() && getView() != null && getView().getWindowToken() != null;
    }

    public void onSourceChanged() {
        dirty = true;
        clearLastFocused();
    }

    @Override
    public void onPageShown() {
        if (dirty) {
            clearLastFocused();
            refreshAll();
            dirty = false;
            return;
        }
        super.onPageShown();
    }

    private void refreshAll() {
        if (chipsContainer == null) return;
        final int seq = ++reqSeq;
        dirty = false;
        categories = new ArrayList<>();
        selectedTypeId = null;
        page = 1;
        hasMore = true;
        loadingMore = false;
        loadingFirst = true;
        adapter.setItems(new ArrayList<PosterAdapter.PosterItem>());
        endText.setVisibility(View.GONE);
        more.setVisibility(View.GONE);
        buildChips();
        Models.Site site = App.repo().getCurrentSite();
        sourceLabel.setText(getString(R.string.home_source_fmt, site == null ? "—" : site.name));
        showStateLoading(getString(R.string.library_loading), "");
        final Repo repo = App.repo();
        repo.loadCategories(new Repo.Cb<List<Models.Category>>() {
            @Override
            public void ok(List<Models.Category> data) {
                if (!isAdded() || seq != reqSeq) return;
                categories = data == null ? new ArrayList<Models.Category>() : data;
                buildChips();
                loadFirstPage(seq);
            }

            @Override
            public void fail(String message) {
                if (!isAdded() || seq != reqSeq) return;
                loadingFirst = false;
                showError(getString(R.string.library_error), message);
            }
        });
    }

    private void buildChips() {
        chipsContainer.removeAllViews();
        chipsContainer.addView(makeChip(null, getString(R.string.library_all)));
        for (Models.Category c : categories) {
            chipsContainer.addView(makeChip(c.id, c.name));
        }
    }

    private TextView makeChip(final String typeId, String label) {
        Context ctx = requireContext();
        TextView chip = new TextView(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, getResources().getDimensionPixelSize(R.dimen.chip_height));
        lp.setMarginEnd(getResources().getDimensionPixelSize(R.dimen.chip_gap));
        chip.setLayoutParams(lp);
        int pad = getResources().getDimensionPixelSize(R.dimen.chip_pad_h);
        chip.setPadding(pad, 0, pad, 0);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setIncludeFontPadding(false);
        chip.setText(label);
        chip.setBackgroundResource(R.drawable.bg_chip);
        chip.setTextColor(getResources().getColorStateList(R.color.chip_text));
        chip.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(R.dimen.chip_text));
        chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        chip.setFocusable(true);
        chip.setClickable(true);
        boolean selected = (typeId == null && selectedTypeId == null) || (typeId != null && typeId.equals(selectedTypeId));
        chip.setSelected(selected);
        Ui.focusScale(chip, 1.05f);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (eq(typeId, selectedTypeId)) return;
                selectedTypeId = typeId;
                for (int i = 0; i < chipsContainer.getChildCount(); i++) {
                    View child = chipsContainer.getChildAt(i);
                    child.setSelected(child == v);
                }
                loadFirstPage(++reqSeq);
            }
        });
        return chip;
    }

    private void loadFirstPage(final int seq) {
        loadingFirst = true;
        loadingMore = false;
        page = 1;
        hasMore = true;
        more.setVisibility(View.GONE);
        endText.setVisibility(View.GONE);
        showStateLoading(getString(R.string.library_loading), "");
        App.repo().loadLibrary(selectedTypeId, 1, new Repo.Cb<Models.PageData>() {
            @Override
            public void ok(Models.PageData data) {
                if (!isAdded() || seq != reqSeq) return;
                loadingFirst = false;
                adapter.setItems(toPosterItems(data.items));
                page = data.page;
                hasMore = data.hasMore;
                if (adapter.getItemCount() == 0) {
                    showEmpty();
                } else {
                    hideState();
                    grid.scrollToPosition(0);
                    if (isPageVisible() && !hasOwnFocus()) focusSelectedChip();
                }
            }

            @Override
            public void fail(String message) {
                if (!isAdded() || seq != reqSeq) return;
                loadingFirst = false;
                showError(getString(R.string.library_error), message);
            }
        });
    }

    private void loadNextPage() {
        if (loadingFirst || loadingMore || !hasMore) return;
        final int seq = reqSeq;
        loadingMore = true;
        more.setVisibility(View.VISIBLE);
        App.repo().loadLibrary(selectedTypeId, page + 1, new Repo.Cb<Models.PageData>() {
            @Override
            public void ok(Models.PageData data) {
                if (!isAdded() || seq != reqSeq) return;
                loadingMore = false;
                more.setVisibility(View.GONE);
                if (data.items != null && !data.items.isEmpty()) {
                    adapter.addItems(toPosterItems(data.items));
                    page = data.page;
                    hasMore = data.hasMore;
                } else {
                    hasMore = false;
                }
            }

            @Override
            public void fail(String message) {
                if (!isAdded() || seq != reqSeq) return;
                loadingMore = false;
                more.setVisibility(View.GONE);
                Toast.makeText(requireContext().getApplicationContext(), message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private List<PosterAdapter.PosterItem> toPosterItems(List<Models.Video> videos) {
        List<PosterAdapter.PosterItem> items = new ArrayList<>();
        if (videos == null) return items;
        for (Models.Video v : videos) {
            items.add(new PosterAdapter.PosterItem(v.name, v.pic, v.remarks, v));
        }
        return items;
    }

    private void showStateLoading(String title, String text) {
        stateView.setVisibility(View.VISIBLE);
        progress.setVisibility(View.VISIBLE);
        retry.setVisibility(View.GONE);
        stateTitle.setText(title);
        stateText.setText(text);
        stateText.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
        grid.setVisibility(View.INVISIBLE);
    }

    private void showEmpty() {
        stateView.setVisibility(View.VISIBLE);
        progress.setVisibility(View.GONE);
        retry.setVisibility(View.GONE);
        stateTitle.setText(R.string.library_empty);
        stateText.setText(R.string.library_empty);
        stateText.setVisibility(View.GONE);
        grid.setVisibility(View.INVISIBLE);
    }

    private void showError(String title, String message) {
        stateView.setVisibility(View.VISIBLE);
        progress.setVisibility(View.GONE);
        retry.setVisibility(View.VISIBLE);
        stateTitle.setText(title);
        stateText.setText(message == null ? "" : message);
        stateText.setVisibility(View.VISIBLE);
        grid.setVisibility(View.INVISIBLE);
        if (isPageVisible() && !hasOwnFocus()) {
            stateView.post(new Runnable() {
                @Override
                public void run() {
                    if (isPageVisible() && !hasOwnFocus()) retry.requestFocus();
                }
            });
        }
    }

    private void hideState() {
        stateView.setVisibility(View.GONE);
        grid.setVisibility(View.VISIBLE);
    }

    private void focusSelectedChip() {
        if (chipsContainer == null || chipsContainer.getChildCount() == 0) return;
        for (int i = 0; i < chipsContainer.getChildCount(); i++) {
            View c = chipsContainer.getChildAt(i);
            if (c.isSelected()) {
                c.requestFocus();
                return;
            }
        }
        chipsContainer.getChildAt(0).requestFocus();
    }

    @Override
    public void focusDefault() {
        if (!isPageVisible()) return;
        if (retry.getVisibility() == View.VISIBLE && stateView.getVisibility() == View.VISIBLE) {
            retry.requestFocus();
            return;
        }
        if (chipsContainer != null && chipsContainer.getChildCount() > 0) {
            focusSelectedChip();
        }
    }

    @Override
    public void onClick(View v) {
        if (v.getId() == R.id.library_retry) {
            clearLastFocused();
            if (categories.isEmpty()) {
                refreshAll();
            } else {
                loadFirstPage(++reqSeq);
            }
        }
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
