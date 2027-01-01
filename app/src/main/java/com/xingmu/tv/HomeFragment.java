package com.xingmu.tv;

import android.content.Context;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.xingmu.tv.data.Models;
import com.xingmu.tv.data.Repo;
import com.xingmu.tv.ui.BaseFragment;
import com.xingmu.tv.ui.PosterAdapter;
import com.xingmu.tv.ui.Ui;

import java.util.ArrayList;
import java.util.List;

public class HomeFragment extends BaseFragment implements View.OnClickListener {

    private ScrollView scroll;
    private LinearLayout content;
    private LinearLayout rows;
    private LinearLayout loadingView;
    private LinearLayout errorView;
    private TextView loadingStep;
    private TextView errorMsg;
    private TextView sourcePill;
    private FrameLayout heroLayer;
    private LinearLayout heroContainer;
    private ImageView heroBg;
    private ImageView heroPoster;
    private TextView heroBadge;
    private TextView heroTitle;
    private TextView heroMeta;
    private TextView heroDesc;
    private TextView heroRemarks;
    private TextView heroPlay;
    private TextView heroDetail;
    private View retry;
    private View switchSource;

    private Models.Video heroVideo;
    private Models.HomeData lastData;
    private int loadSeq = 0;
    private boolean rendered = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_home, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        scroll = view.findViewById(R.id.home_scroll);
        content = view.findViewById(R.id.home_content);
        rows = view.findViewById(R.id.home_rows);
        loadingView = view.findViewById(R.id.home_loading);
        errorView = view.findViewById(R.id.home_error);
        loadingStep = view.findViewById(R.id.home_loading_step);
        errorMsg = view.findViewById(R.id.home_error_msg);
        sourcePill = view.findViewById(R.id.home_source_pill);
        heroLayer = view.findViewById(R.id.hero_layer);
        heroContainer = view.findViewById(R.id.hero_container);
        heroBg = view.findViewById(R.id.hero_bg);
        heroPoster = view.findViewById(R.id.hero_poster);
        heroBadge = view.findViewById(R.id.hero_badge);
        heroTitle = view.findViewById(R.id.hero_title);
        heroMeta = view.findViewById(R.id.hero_meta);
        heroDesc = view.findViewById(R.id.hero_desc);
        heroRemarks = view.findViewById(R.id.hero_remarks);
        heroPlay = view.findViewById(R.id.hero_play);
        heroDetail = view.findViewById(R.id.hero_detail);
        retry = view.findViewById(R.id.home_retry);
        switchSource = view.findViewById(R.id.home_switch);

        Ui.focusScale(heroPlay, 1.05f);
        Ui.focusScale(heroDetail, 1.05f);
        Ui.focusScale(sourcePill, 1.04f);
        Ui.focusScale(retry, 1.05f);
        Ui.focusScale(switchSource, 1.05f);

        heroPlay.setOnClickListener(this);
        heroDetail.setOnClickListener(this);
        sourcePill.setOnClickListener(this);
        retry.setOnClickListener(this);
        switchSource.setOnClickListener(this);

        startLoad(false);
    }

    private boolean isPageVisible() {
        return isAdded() && !isHidden() && getView() != null && getView().getWindowToken() != null;
    }

    public void onSourceChanged() {
        clearLastFocused();
        startLoad(false);
    }

    public void reloadFromConfigChange() {
        clearLastFocused();
        startLoad(true);
    }

    /** Re-render recent / favorites rows without re-fetching the network. */
    public void refreshLocalSections() {
        if (!isAdded() || !rendered || lastData == null || content == null) return;
        render(lastData);
    }

    private void startLoad(final boolean reloadConfig) {
        final int seq = ++loadSeq;
        rendered = false;
        showLoading(getString(reloadConfig ? R.string.home_loading_step_config : R.string.home_loading_step_config));
        final Repo repo = App.repo();
        repo.ensureReady(reloadConfig, new Repo.Cb<Models.Selection>() {
            @Override
            public void ok(final Models.Selection sel) {
                if (!isAdded() || seq != loadSeq) return;
                updateSourcePill(sel.line, sel.site);
                showLoadingStep(getString(R.string.home_loading_step_home));
                repo.loadHome(new Repo.Cb<Models.HomeData>() {
                    @Override
                    public void ok(Models.HomeData data) {
                        if (!isAdded() || seq != loadSeq) return;
                        if (data.switchedFrom != null && data.site != null) {
                            updateSourcePill(sel.line, data.site);
                            android.widget.Toast.makeText(requireContext().getApplicationContext(),
                                    getString(R.string.toast_switched_site, data.site.name),
                                    android.widget.Toast.LENGTH_SHORT).show();
                        }
                        render(data);
                    }

                    @Override
                    public void fail(String message) {
                        if (!isAdded() || seq != loadSeq) return;
                        showError(message);
                    }
                });
            }

            @Override
            public void fail(String message) {
                if (!isAdded() || seq != loadSeq) return;
                showError(message);
            }
        });
    }

    private void updateSourcePill(Models.Line line, Models.Site site) {
        if (site == null) return;
        sourcePill.setText(getString(R.string.home_source_fmt, site.name));
        sourcePill.setContentDescription(getString(R.string.home_source_fmt, site.name) + "，点击切换片源");
    }

    private void showLoading(String step) {
        if (content == null) return;
        loadingView.setVisibility(View.VISIBLE);
        errorView.setVisibility(View.GONE);
        content.setVisibility(View.GONE);
        loadingStep.setText(step);
    }

    private void showLoadingStep(String step) {
        if (loadingStep != null) loadingStep.setText(step);
    }

    private void showError(String message) {
        loadingView.setVisibility(View.GONE);
        content.setVisibility(View.GONE);
        errorView.setVisibility(View.VISIBLE);
        errorMsg.setText(message == null ? "" : message);
        if (isPageVisible()) {
            errorView.post(new Runnable() {
                @Override
                public void run() {
                    if (isPageVisible()) retry.requestFocus();
                }
            });
        }
    }

    private void render(Models.HomeData data) {
        rendered = true;
        lastData = data;
        boolean wasVisible = content.getVisibility() == View.VISIBLE;
        loadingView.setVisibility(View.GONE);
        errorView.setVisibility(View.GONE);
        content.setVisibility(View.VISIBLE);
        if (!wasVisible) Ui.riseIn(content, 14f, 240);

        heroVideo = data.hero;
        bindHero(data.hero);
        rows.removeAllViews();

        List<Models.RecentItem> recent = App.repo().getRecent();
        if (!recent.isEmpty()) {
            List<PosterAdapter.PosterItem> items = new ArrayList<>();
            int limit = Math.min(10, recent.size());
            for (int i = 0; i < limit; i++) {
                Models.RecentItem r = recent.get(i);
                PosterAdapter.PosterItem pi = new PosterAdapter.PosterItem(
                        r.title, r.pic, r.episodeName == null ? "" : r.episodeName, r);
                pi.progress = Ui.clamp(r.progressPercent(), 0, 100);
                items.add(pi);
            }
            addPosterRow(getString(R.string.home_continue), items, new PosterAdapter.Listener() {
                @Override
                public void onItemClick(int position, PosterAdapter.PosterItem item) {
                    if (item.payload instanceof Models.RecentItem) {
                        Models.RecentItem r = (Models.RecentItem) item.payload;
                        if (r.episodeUrls != null && !r.episodeUrls.isEmpty()) {
                            PlayerActivity.startFromRecent(requireContext(), r);
                        } else {
                            openDetailFromRecent(r);
                        }
                    }
                }
            });
        }

        List<Models.FavoriteItem> favorites = App.repo().getFavorites();
        if (!favorites.isEmpty()) {
            List<PosterAdapter.PosterItem> items = new ArrayList<>();
            int limit = Math.min(14, favorites.size());
            for (int i = 0; i < limit; i++) {
                Models.FavoriteItem f = favorites.get(i);
                items.add(new PosterAdapter.PosterItem(f.title, f.pic, f.remarks, f));
            }
            addPosterRow(getString(R.string.home_favorites), items, new PosterAdapter.Listener() {
                @Override
                public void onItemClick(int position, PosterAdapter.PosterItem item) {
                    if (item.payload instanceof Models.FavoriteItem) {
                        Models.FavoriteItem f = (Models.FavoriteItem) item.payload;
                        DetailActivity.start(requireContext(), f.api, f.siteKey, f.siteName, f.videoId,
                                f.title, f.pic, f.remarks, f.year, f.typeName, false);
                    }
                }
            });
        }

        for (final Models.HomeRow row : data.rows) {
            if (row.items == null || row.items.isEmpty()) continue;
            List<PosterAdapter.PosterItem> items = new ArrayList<>();
            for (Models.Video v : row.items) {
                items.add(new PosterAdapter.PosterItem(v.name, v.pic, v.remarks, v));
            }
            addPosterRow(row.title, items, new PosterAdapter.Listener() {
                @Override
                public void onItemClick(int position, PosterAdapter.PosterItem item) {
                    if (item.payload instanceof Models.Video) {
                        openDetail((Models.Video) item.payload, false);
                    }
                }
            });
        }

        if (!wasVisible && rows.getChildCount() > 0) {
            int animateCount = Math.min(4, rows.getChildCount());
            for (int i = 0; i < animateCount; i++) {
                View row = rows.getChildAt(i);
                row.setAlpha(0f);
                row.setTranslationY(Ui.dp(requireContext(), 10));
                row.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setStartDelay(70L + i * 45L)
                        .setDuration(220L)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator())
                        .start();
            }
        }

        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.scrollTo(0, 0);
            }
        });
        if (isPageVisible()) {
            getView().post(new Runnable() {
                @Override
                public void run() {
                    if (isPageVisible()) focusDefault();
                }
            });
        }
    }

    private void bindHero(final Models.Video hero) {
        if (hero == null) {
            heroContainer.setVisibility(View.GONE);
            heroLayer.setVisibility(View.GONE);
            return;
        }
        heroContainer.setVisibility(View.VISIBLE);
        heroLayer.setVisibility(View.VISIBLE);
        heroBadge.setText(R.string.home_hero_badge);
        heroTitle.setText(hero.name);
        String meta = Ui.videoMeta(hero.year, hero.area, hero.typeName, hero.remarks);
        if (meta.isEmpty()) meta = Ui.joinNonEmpty(" · ", hero.area, hero.lang);
        heroMeta.setText(meta);
        heroMeta.setVisibility(meta.isEmpty() ? View.GONE : View.VISIBLE);
        String desc = hero.content == null ? "" : hero.content.trim();
        if (desc.isEmpty()) {
            desc = "精彩热播，一键大屏观看。按“立即播放”直接开始，或在详情页选集。";
        }
        heroDesc.setText(desc);
        if (hero.remarks != null && !hero.remarks.isEmpty()) {
            heroRemarks.setVisibility(View.VISIBLE);
            heroRemarks.setText(hero.remarks);
        } else {
            heroRemarks.setVisibility(View.GONE);
        }
        Ui.loadAmbientBackdrop(heroBg, hero.pic);
        heroBg.setAlpha(0.9f);
        int radius = getResources().getDimensionPixelSize(R.dimen.card_radius);
        Ui.loadPoster(heroPoster, hero.pic, radius);
        heroPlay.setContentDescription(getString(R.string.home_play_now) + "：" + hero.name);
        heroDetail.setContentDescription(getString(R.string.home_view_detail) + "：" + hero.name);
    }

    private void addPosterRow(String title, List<PosterAdapter.PosterItem> items, PosterAdapter.Listener listener) {
        View rowView = LayoutInflater.from(requireContext()).inflate(R.layout.view_home_row, rows, false);
        TextView titleView = rowView.findViewById(R.id.row_title);
        titleView.setText(title);
        RecyclerView list = rowView.findViewById(R.id.row_list);
        LinearLayoutManager lm = new LinearLayoutManager(requireContext(), RecyclerView.HORIZONTAL, false);
        list.setLayoutManager(lm);
        list.setHasFixedSize(false);
        list.setNestedScrollingEnabled(false);
        list.setClipChildren(false);
        list.setClipToPadding(false);
        list.setItemAnimator(null);
        list.setHorizontalScrollBarEnabled(false);
        PosterAdapter adapter = new PosterAdapter(requireContext(), false, listener);
        adapter.setItems(items);
        list.setAdapter(adapter);
        rows.addView(rowView);
    }

    private void openDetail(Models.Video v, boolean autoPlay) {
        DetailActivity.start(requireContext(), v.siteApi, v.siteKey, v.siteName, v.id, v.name, v.pic,
                v.remarks, v.year, v.typeName, autoPlay);
    }

    private void openDetailFromRecent(Models.RecentItem r) {
        DetailActivity.start(requireContext(), r.api, null, r.siteName, r.videoId, r.title, r.pic,
                r.remarks, r.year, r.typeName, false);
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.hero_play) {
            if (heroVideo != null) openDetail(heroVideo, true);
        } else if (id == R.id.hero_detail) {
            if (heroVideo != null) openDetail(heroVideo, false);
        } else if (id == R.id.home_source_pill || id == R.id.home_switch) {
            if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).openSourcesPage();
        } else if (id == R.id.home_retry) {
            startLoad(true);
        }
    }

    @Override
    public void focusDefault() {
        if (content == null || content.getVisibility() != View.VISIBLE) return;
        // The primary CTA is the most obvious starting point on a TV screen.
        if (heroPlay != null && heroPlay.isShown() && heroPlay.requestFocus()) return;
        for (int i = 0; i < rows.getChildCount(); i++) {
            View row = rows.getChildAt(i);
            RecyclerView rv = row.findViewById(R.id.row_list);
            if (rv != null && rv.getChildCount() > 0) {
                View first = rv.getChildAt(0);
                if (first != null && first.requestFocus()) return;
            }
        }
    }
}
