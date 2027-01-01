package com.xingmu.tv;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.xingmu.tv.data.Models;
import com.xingmu.tv.data.Repo;
import com.xingmu.tv.ui.BaseActivity;
import com.xingmu.tv.ui.EpisodeAdapter;
import com.xingmu.tv.ui.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * Film/series detail with playable episode grid. Only groups containing direct media URLs are shown.
 */
public class DetailActivity extends BaseActivity implements View.OnClickListener {

    private static final String EXTRA_API = "api";
    private static final String EXTRA_SITE_KEY = "site_key";
    private static final String EXTRA_SITE_NAME = "site_name";
    private static final String EXTRA_VOD_ID = "vod_id";
    private static final String EXTRA_TITLE = "title";
    private static final String EXTRA_PIC = "pic";
    private static final String EXTRA_REMARKS = "remarks";
    private static final String EXTRA_YEAR = "year";
    private static final String EXTRA_TYPE = "type_name";
    private static final String EXTRA_AUTO_PLAY = "auto_play";

    private ImageView backdrop;
    private ImageView poster;
    private TextView titleView;
    private TextView metaView;
    private TextView peopleView;
    private TextView summaryView;
    private TextView sourceView;
    private TextView playBtn;
    private TextView favBtn;
    private LinearLayout groupsRow;
    private LinearLayout groupsContainer;
    private HorizontalScrollView groupsScroll;
    private RecyclerView episodesRv;
    private TextView episodesMeta;
    private TextView emptyView;
    private View loadingView;
    private View errorView;
    private TextView errorMsg;
    private View retryBtn;
    private View errorBackBtn;
    private View backBtn;

    private EpisodeAdapter adapter;
    private String api;
    private String siteKey;
    private String siteName;
    private String vodId;
    private String siteKeyForFav;
    private boolean autoPlay;
    private boolean autoPlayDone = false;

    private Models.DetailData detail;
    private Models.Video video;
    private final List<Models.PlayGroup> groups = new ArrayList<>();
    private Models.PlayGroup selectedGroup;
    private int selectedGroupIndex = 0;
    private int loadSeq = 0;

    public static void start(Context ctx, String api, String siteKey, String siteName, String vodId,
                             String title, String pic, String remarks, String year, String typeName,
                             boolean autoPlay) {
        Intent i = new Intent(ctx, DetailActivity.class);
        i.putExtra(EXTRA_API, api == null ? "" : api);
        i.putExtra(EXTRA_SITE_KEY, siteKey == null ? "" : siteKey);
        i.putExtra(EXTRA_SITE_NAME, siteName == null ? "" : siteName);
        i.putExtra(EXTRA_VOD_ID, vodId == null ? "" : vodId);
        i.putExtra(EXTRA_TITLE, title == null ? "" : title);
        i.putExtra(EXTRA_PIC, pic == null ? "" : pic);
        i.putExtra(EXTRA_REMARKS, remarks == null ? "" : remarks);
        i.putExtra(EXTRA_YEAR, year == null ? "" : year);
        i.putExtra(EXTRA_TYPE, typeName == null ? "" : typeName);
        i.putExtra(EXTRA_AUTO_PLAY, autoPlay);
        ctx.startActivity(i);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detail);
        api = safe(getIntent().getStringExtra(EXTRA_API));
        siteKey = safe(getIntent().getStringExtra(EXTRA_SITE_KEY));
        siteName = safe(getIntent().getStringExtra(EXTRA_SITE_NAME));
        vodId = safe(getIntent().getStringExtra(EXTRA_VOD_ID));
        siteKeyForFav = siteKey;
        autoPlay = getIntent().getBooleanExtra(EXTRA_AUTO_PLAY, false);

        backBtn = findViewById(R.id.detail_back);
        sourceView = findViewById(R.id.detail_source);
        backdrop = findViewById(R.id.detail_backdrop);
        poster = findViewById(R.id.detail_poster);
        titleView = findViewById(R.id.detail_title);
        metaView = findViewById(R.id.detail_meta);
        peopleView = findViewById(R.id.detail_people);
        summaryView = findViewById(R.id.detail_summary);
        playBtn = findViewById(R.id.detail_play);
        favBtn = findViewById(R.id.detail_fav);
        groupsRow = findViewById(R.id.detail_groups_row);
        groupsContainer = findViewById(R.id.detail_groups);
        groupsScroll = findViewById(R.id.detail_groups_scroll);
        episodesRv = findViewById(R.id.detail_episodes);
        episodesMeta = findViewById(R.id.detail_episodes_meta);
        emptyView = findViewById(R.id.detail_empty);
        loadingView = findViewById(R.id.detail_loading);
        errorView = findViewById(R.id.detail_error);
        errorMsg = findViewById(R.id.detail_error_msg);
        retryBtn = findViewById(R.id.detail_retry);
        errorBackBtn = findViewById(R.id.detail_error_back);

        Ui.focusScale(backBtn, 1.05f);
        Ui.focusScale(playBtn, 1.05f);
        Ui.focusScale(favBtn, 1.05f);
        Ui.focusScale(retryBtn, 1.05f);
        Ui.focusScale(errorBackBtn, 1.05f);
        backBtn.setOnClickListener(this);
        playBtn.setOnClickListener(this);
        favBtn.setOnClickListener(this);
        retryBtn.setOnClickListener(this);
        errorBackBtn.setOnClickListener(this);

        int cols = getResources().getInteger(R.integer.episode_columns);
        episodesRv.setLayoutManager(new GridLayoutManager(this, cols));
        int halfGap = getResources().getDimensionPixelSize(R.dimen.episode_gap) / 2;
        episodesRv.setPadding(halfGap, 0, halfGap, 0);
        episodesRv.setClipToPadding(false);
        episodesRv.setItemAnimator(null);
        adapter = new EpisodeAdapter(this, new EpisodeAdapter.Listener() {
            @Override
            public void onEpisodeClick(int position, Models.Episode episode) {
                playEpisode(position);
            }
        });
        episodesRv.setAdapter(adapter);

        // Skeleton from intent
        titleView.setText(safe(getIntent().getStringExtra(EXTRA_TITLE)));
        sourceView.setText(getString(R.string.detail_source_fmt, siteName.isEmpty() ? "—" : siteName));
        String pic = safe(getIntent().getStringExtra(EXTRA_PIC));
        Ui.loadAmbientBackdrop(backdrop, pic);
        Ui.loadPoster(poster, pic, getResources().getDimensionPixelSize(R.dimen.card_radius));
        String meta = Ui.videoMeta(safe(getIntent().getStringExtra(EXTRA_YEAR)), "", safe(getIntent().getStringExtra(EXTRA_TYPE)),
                safe(getIntent().getStringExtra(EXTRA_REMARKS)));
        metaView.setText(meta);
        metaView.setVisibility(meta.isEmpty() ? View.GONE : View.VISIBLE);
        peopleView.setVisibility(View.GONE);

        if (api.isEmpty() || vodId.isEmpty()) {
            showError("缺少影片信息，无法加载详情");
            return;
        }
        loadDetail();
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private void loadDetail() {
        final int seq = ++loadSeq;
        loadingView.setVisibility(View.VISIBLE);
        errorView.setVisibility(View.GONE);
        App.repo().loadDetail(api, siteKey, siteName, vodId, new Repo.Cb<Models.DetailData>() {
            @Override
            public void ok(Models.DetailData data) {
                if (isFinishing() || seq != loadSeq) return;
                detail = data;
                video = data.video;
                loadingView.setVisibility(View.GONE);
                render();
                if (autoPlay && !autoPlayDone) {
                    autoPlayDone = true;
                    playSelectedOrResume();
                }
            }

            @Override
            public void fail(String message) {
                if (isFinishing() || seq != loadSeq) return;
                showError(message);
            }
        });
    }

    private void showError(String message) {
        loadingView.setVisibility(View.GONE);
        errorView.setVisibility(View.VISIBLE);
        errorMsg.setText(message == null ? "" : message);
        errorView.post(new Runnable() {
            @Override
            public void run() {
                if (!isFinishing()) retryBtn.requestFocus();
            }
        });
    }

    private void render() {
        if (video == null) return;
        if (siteKeyForFav.isEmpty()) siteKeyForFav = video.siteKey == null ? "" : video.siteKey;
        if (siteName.isEmpty()) siteName = video.siteName == null ? "" : video.siteName;
        titleView.setText(video.name);
        sourceView.setText(getString(R.string.detail_source_fmt, siteName.isEmpty() ? "—" : siteName));
        String meta = Ui.videoMeta(video.year, video.area, video.typeName, video.remarks);
        try {
            double score = Double.parseDouble(video.score);
            if (score > 0) meta = Ui.joinNonEmpty(" · ", meta, "评分 " + video.score);
        } catch (Exception ignored) {
        }
        metaView.setText(meta);
        metaView.setVisibility(meta.isEmpty() ? View.GONE : View.VISIBLE);

        String director = video.director == null ? "" : video.director.trim();
        String actor = video.actor == null ? "" : video.actor.trim();
        if (actor.length() > 60) actor = actor.substring(0, 60) + "…";
        String people = Ui.joinNonEmpty("    ", director.isEmpty() ? "" : "导演：" + director,
                actor.isEmpty() ? "" : "主演：" + actor);
        peopleView.setText(people);
        peopleView.setVisibility(people.isEmpty() ? View.GONE : View.VISIBLE);

        String summary = video.content == null ? "" : video.content.trim();
        if (summary.isEmpty()) summary = "暂无简介";
        summaryView.setText(summary);

        Ui.loadAmbientBackdrop(backdrop, video.pic);
        Ui.loadPoster(poster, video.pic, getResources().getDimensionPixelSize(R.dimen.card_radius));

        groups.clear();
        groups.addAll(detail.groups);
        groupsContainer.removeAllViews();
        selectedGroupIndex = 0;
        selectedGroup = groups.isEmpty() ? null : groups.get(0);
        if (groups.size() > 1) {
            groupsRow.setVisibility(View.VISIBLE);
            for (int i = 0; i < groups.size(); i++) {
                groupsContainer.addView(makeGroupChip(i, groups.get(i)));
            }
            Ui.riseIn(groupsRow, 8f, 200);
        } else {
            groupsRow.setVisibility(View.GONE);
        }
        Ui.fadeIn(episodesRv, 220);
        if (selectedGroup == null) {
            adapter.setItems(new ArrayList<Models.Episode>());
            playBtn.setEnabled(false);
            playBtn.setText(R.string.detail_no_playable);
            playBtn.setAlpha(0.55f);
            favBtn.setEnabled(true);
            updateFavoriteLabel();
            episodesMeta.setText("");
            emptyView.setVisibility(View.VISIBLE);
            emptyView.setText(getString(R.string.detail_no_playable_hint));
            if (isFinishing()) return;
            backBtn.requestFocus();
        } else {
            playBtn.setEnabled(true);
            playBtn.setAlpha(1f);
            bindEpisodes();
            updatePlayLabel();
            updateFavoriteLabel();
            playBtn.post(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing() && playBtn.isEnabled()) playBtn.requestFocus();
                }
            });
        }
    }

    private TextView makeGroupChip(final int index, Models.PlayGroup group) {
        TextView chip = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, getResources().getDimensionPixelSize(R.dimen.chip_height));
        lp.setMarginEnd(getResources().getDimensionPixelSize(R.dimen.chip_gap));
        chip.setLayoutParams(lp);
        int pad = getResources().getDimensionPixelSize(R.dimen.chip_pad_h);
        chip.setPadding(pad, 0, pad, 0);
        chip.setGravity(android.view.Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setIncludeFontPadding(false);
        chip.setText(group.name.isEmpty() ? ("线路 " + (index + 1)) : group.name);
        chip.setBackgroundResource(R.drawable.bg_chip);
        chip.setTextColor(getResources().getColorStateList(R.color.chip_text));
        chip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(R.dimen.chip_text));
        chip.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        chip.setFocusable(true);
        chip.setClickable(true);
        chip.setSelected(index == selectedGroupIndex);
        chip.setContentDescription(getString(R.string.detail_groups) + " " + chip.getText() + "，共 " + group.playableCount() + " 集");
        Ui.focusScale(chip, 1.04f);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectGroup(index);
            }
        });
        return chip;
    }

    private void selectGroup(int index) {
        if (index < 0 || index >= groups.size() || index == selectedGroupIndex) return;
        selectedGroupIndex = index;
        selectedGroup = groups.get(index);
        for (int i = 0; i < groupsContainer.getChildCount(); i++) {
            groupsContainer.getChildAt(i).setSelected(i == index);
        }
        bindEpisodes();
        updatePlayLabel();
    }

    private void bindEpisodes() {
        List<Models.Episode> list = new ArrayList<>();
        if (selectedGroup != null) {
            for (Models.Episode e : selectedGroup.episodes) {
                if (e.direct) list.add(e);
            }
        }
        adapter.setItems(list);
        if (list.isEmpty()) {
            emptyView.setVisibility(View.VISIBLE);
            emptyView.setText(R.string.detail_empty_episode);
            episodesMeta.setText("");
        } else {
            emptyView.setVisibility(View.GONE);
            episodesMeta.setText(getString(R.string.detail_episode_meta_fmt, list.size(), selectedGroup.name));
            episodesRv.scrollToPosition(0);
        }
    }

    private int findResumeIndex(List<Models.Episode> eps) {
        if (selectedGroup == null || eps == null || eps.isEmpty()) return -1;
        Models.RecentItem r = App.repo().findRecent(api, vodId, selectedGroup.name);
        if (r == null) return -1;
        if (r.episodeIndex < 0 || r.episodeIndex >= eps.size()) return -1;
        if (r.positionMs <= 0) return -1;
        if (r.durationMs > 0 && r.positionMs >= r.durationMs * 0.95) return -1;
        return r.episodeIndex;
    }

    private void updatePlayLabel() {
        if (playBtn == null) return;
        if (selectedGroup == null) return;
        List<Models.Episode> eps = adapter.getItems();
        int resume = findResumeIndex(eps);
        if (resume >= 0) {
            Models.RecentItem r = App.repo().findRecent(api, vodId, selectedGroup.name);
            String name = r != null && r.episodeName != null && !r.episodeName.isEmpty()
                    ? r.episodeName : eps.get(resume).name;
            playBtn.setText(getString(R.string.detail_resume_fmt, name));
        } else {
            playBtn.setText(R.string.detail_play);
        }
        playBtn.setContentDescription(playBtn.getText() + "，" + (video == null ? "" : video.name));
    }

    private void updateFavoriteLabel() {
        if (favBtn == null) return;
        boolean fav = App.repo().isFavorite(api, vodId);
        favBtn.setText(fav ? R.string.detail_favorited : R.string.detail_favorite);
    }

    private void playSelectedOrResume() {
        if (selectedGroup == null) return;
        List<Models.Episode> eps = adapter.getItems();
        if (eps.isEmpty()) return;
        int index = findResumeIndex(eps);
        long startMs = 0;
        if (index < 0) {
            index = 0;
        } else {
            Models.RecentItem r = App.repo().findRecent(api, vodId, selectedGroup.name);
            if (r != null) startMs = r.positionMs;
        }
        launchPlayer(eps, index, startMs);
    }

    private void playEpisode(int position) {
        List<Models.Episode> eps = adapter.getItems();
        if (position < 0 || position >= eps.size() || selectedGroup == null) return;
        long startMs = 0;
        Models.RecentItem r = App.repo().findRecent(api, vodId, selectedGroup.name);
        if (r != null && r.episodeIndex == position && r.positionMs > 0
                && !(r.durationMs > 0 && r.positionMs >= r.durationMs * 0.95)) {
            startMs = r.positionMs;
        }
        launchPlayer(eps, position, startMs);
    }

    private void launchPlayer(List<Models.Episode> eps, int index, long startMs) {
        ArrayList<String> names = new ArrayList<>();
        ArrayList<String> urls = new ArrayList<>();
        for (Models.Episode e : eps) {
            names.add(e.name);
            urls.add(e.url);
        }
        Models.Video v = video;
        String videoApi = v != null && v.siteApi != null && !v.siteApi.isEmpty() ? v.siteApi : api;
        String vId = v != null && v.id != null ? v.id : vodId;
        String vTitle = v != null ? v.name : "";
        String vPic = v != null ? v.pic : "";
        String vRemarks = v != null ? v.remarks : "";
        String vYear = v != null ? v.year : "";
        String vType = v != null ? v.typeName : "";
        PlayerActivity.start(this, videoApi, siteKeyForFav, siteName, vId, vTitle, vPic, vRemarks, vYear, vType,
                selectedGroup.name, names, urls, index, startMs);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (video != null) {
            updateFavoriteLabel();
            updatePlayLabel();
        }
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.detail_back || id == R.id.detail_error_back) {
            finish();
        } else if (id == R.id.detail_retry) {
            loadDetail();
        } else if (id == R.id.detail_play) {
            playSelectedOrResume();
        } else if (id == R.id.detail_fav) {
            if (video == null) return;
            Models.FavoriteItem f = new Models.FavoriteItem();
            f.api = video.siteApi != null && !video.siteApi.isEmpty() ? video.siteApi : api;
            f.siteKey = siteKeyForFav;
            f.siteName = siteName;
            f.videoId = video.id;
            f.title = video.name;
            f.pic = video.pic;
            f.remarks = video.remarks;
            f.year = video.year;
            f.typeName = video.typeName;
            boolean nowFav = App.repo().toggleFavorite(f);
            updateFavoriteLabel();
            Toast.makeText(getApplicationContext(), nowFav ? R.string.toast_favorite_added : R.string.toast_favorite_removed,
                    Toast.LENGTH_SHORT).show();
        }
    }
}
