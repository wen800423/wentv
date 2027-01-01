package com.xingmu.tv;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.audio.AudioAttributes;
import com.google.android.exoplayer2.source.MediaSource;
import com.google.android.exoplayer2.source.ProgressiveMediaSource;
import com.google.android.exoplayer2.source.hls.HlsMediaSource;
import com.google.android.exoplayer2.ui.PlayerView;
import com.google.android.exoplayer2.upstream.DefaultDataSource;
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource;
import com.xingmu.tv.data.Http;
import com.xingmu.tv.data.Models;
import com.xingmu.tv.ui.BaseActivity;
import com.xingmu.tv.ui.EpisodePanelAdapter;
import com.xingmu.tv.ui.Ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;

/**
 * Lean-back player: ExoPlayer 2.18 on SurfaceView, custom D-pad overlay, episode drawer,
 * auto-next, aspect switching, retry and watch-progress persistence.
 *
 * Remote map:
 *  - controls hidden: OK = show controls, LEFT/RIGHT = seek 10s, UP/DOWN = show controls
 *  - controls shown:  D-pad moves focus, OK activates, BACK hides controls (second BACK exits)
 *  - episode drawer:  UP/DOWN move, OK plays, LEFT/BACK closes
 *  - media keys: play/pause, next, previous are handled globally
 */
public class PlayerActivity extends BaseActivity implements View.OnClickListener {

    private static final String EXTRA_API = "api";
    private static final String EXTRA_SITE_KEY = "site_key";
    private static final String EXTRA_SITE_NAME = "site_name";
    private static final String EXTRA_VIDEO_ID = "video_id";
    private static final String EXTRA_TITLE = "title";
    private static final String EXTRA_PIC = "pic";
    private static final String EXTRA_REMARKS = "remarks";
    private static final String EXTRA_YEAR = "year";
    private static final String EXTRA_TYPE = "type_name";
    private static final String EXTRA_GROUP = "group_name";
    private static final String EXTRA_NAMES = "episode_names";
    private static final String EXTRA_URLS = "episode_urls";
    private static final String EXTRA_INDEX = "episode_index";
    private static final String EXTRA_START_MS = "start_ms";

    private static final long HIDE_DELAY_MS = 4500L;
    private static final long SEEK_STEP_MS = 10000L;

    private PlayerView playerView;
    private SimpleExoPlayer player;
    private View bufferingView;
    private TextView seekHud;
    private View overlay;
    private TextView titleView;
    private TextView subtitleView;
    private ProgressBar progressBar;
    private TextView timeCurrent;
    private TextView timeTotal;
    private TextView btnPrev;
    private TextView btnRewind;
    private TextView btnPlayPause;
    private TextView btnForward;
    private TextView btnNext;
    private TextView btnEpisodes;
    private TextView btnAspect;
    private View panel;
    private RecyclerView panelList;
    private View errorView;
    private TextView errorMsg;
    private View retryBtn;
    private View errorBackBtn;

    private EpisodePanelAdapter panelAdapter;

    // Playback metadata
    private String api = "";
    private String siteKey = "";
    private String siteName = "";
    private String videoId = "";
    private String title = "";
    private String pic = "";
    private String remarks = "";
    private String year = "";
    private String typeName = "";
    private String groupName = "";
    private final ArrayList<String> names = new ArrayList<>();
    private final ArrayList<String> urls = new ArrayList<>();
    private int currentIndex = 0;

    // State
    private boolean released = false;
    private boolean overlayVisible = false;
    private boolean panelOpen = false;
    private boolean errorShowing = false;
    private boolean userPaused = false;
    private int aspectMode = 0;
    private long lastKnownPosition = 0;
    private long lastKnownDuration = 0;
    private int tickCount = 0;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideRunnable = new Runnable() {
        @Override
        public void run() {
            if (overlayVisible && !panelOpen && !errorShowing && !userPaused) hideOverlay();
        }
    };
    private final Runnable hudRunnable = new Runnable() {
        @Override
        public void run() {
            if (seekHud != null) seekHud.setVisibility(View.GONE);
        }
    };
    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (released) return;
            updateProgressUi();
            if (player != null) {
                int state = player.getPlaybackState();
                long pos = player.getCurrentPosition();
                long dur = player.getDuration();
                if (state == Player.STATE_READY || state == Player.STATE_BUFFERING) {
                    if (pos >= 0) lastKnownPosition = pos;
                    if (dur > 0 && dur != C.TIME_UNSET) lastKnownDuration = dur;
                    tickCount++;
                    if (tickCount % 10 == 0 && state == Player.STATE_READY) saveRecentFromPlayer(false);
                }
            }
            handler.postDelayed(this, 500L);
        }
    };

    public static void start(Context ctx, String api, String siteKey, String siteName, String videoId,
                             String title, String pic, String remarks, String year, String typeName,
                             String groupName, ArrayList<String> names, ArrayList<String> urls,
                             int index, long startPositionMs) {
        Intent i = new Intent(ctx, PlayerActivity.class);
        i.putExtra(EXTRA_API, api == null ? "" : api);
        i.putExtra(EXTRA_SITE_KEY, siteKey == null ? "" : siteKey);
        i.putExtra(EXTRA_SITE_NAME, siteName == null ? "" : siteName);
        i.putExtra(EXTRA_VIDEO_ID, videoId == null ? "" : videoId);
        i.putExtra(EXTRA_TITLE, title == null ? "" : title);
        i.putExtra(EXTRA_PIC, pic == null ? "" : pic);
        i.putExtra(EXTRA_REMARKS, remarks == null ? "" : remarks);
        i.putExtra(EXTRA_YEAR, year == null ? "" : year);
        i.putExtra(EXTRA_TYPE, typeName == null ? "" : typeName);
        i.putExtra(EXTRA_GROUP, groupName == null ? "" : groupName);
        i.putStringArrayListExtra(EXTRA_NAMES, names);
        i.putStringArrayListExtra(EXTRA_URLS, urls);
        i.putExtra(EXTRA_INDEX, index);
        i.putExtra(EXTRA_START_MS, startPositionMs);
        ctx.startActivity(i);
    }

    public static void startFromRecent(Context ctx, Models.RecentItem r) {
        if (r == null || r.episodeUrls == null || r.episodeUrls.isEmpty()) return;
        ArrayList<String> n = new ArrayList<>(r.episodeNames);
        ArrayList<String> u = new ArrayList<>(r.episodeUrls);
        while (n.size() < u.size()) n.add("第" + (n.size() + 1) + "集");
        int idx = r.episodeIndex;
        if (idx < 0 || idx >= u.size()) idx = 0;
        long start = r.positionMs;
        if (r.durationMs > 0 && start >= r.durationMs * 0.95) start = 0;
        start(ctx, r.api, "", r.siteName, r.videoId, r.title, r.pic, r.remarks, r.year, r.typeName,
                r.groupName, n, u, idx, start);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_player);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        api = safe(getIntent().getStringExtra(EXTRA_API));
        siteKey = safe(getIntent().getStringExtra(EXTRA_SITE_KEY));
        siteName = safe(getIntent().getStringExtra(EXTRA_SITE_NAME));
        videoId = safe(getIntent().getStringExtra(EXTRA_VIDEO_ID));
        title = safe(getIntent().getStringExtra(EXTRA_TITLE));
        pic = safe(getIntent().getStringExtra(EXTRA_PIC));
        remarks = safe(getIntent().getStringExtra(EXTRA_REMARKS));
        year = safe(getIntent().getStringExtra(EXTRA_YEAR));
        typeName = safe(getIntent().getStringExtra(EXTRA_TYPE));
        groupName = safe(getIntent().getStringExtra(EXTRA_GROUP));
        ArrayList<String> inNames = getIntent().getStringArrayListExtra(EXTRA_NAMES);
        ArrayList<String> inUrls = getIntent().getStringArrayListExtra(EXTRA_URLS);
        if (inNames != null) names.addAll(inNames);
        if (inUrls != null) urls.addAll(inUrls);
        while (names.size() < urls.size()) names.add("第" + (names.size() + 1) + "集");
        while (names.size() > urls.size()) names.remove(names.size() - 1);
        currentIndex = getIntent().getIntExtra(EXTRA_INDEX, 0);
        long startMs = getIntent().getLongExtra(EXTRA_START_MS, 0L);
        if (currentIndex < 0 || currentIndex >= urls.size()) currentIndex = 0;

        bindViews();
        setupPanel();
        setupPlayer();

        if (urls.isEmpty()) {
            showPlaybackError("没有可以播放的剧集");
            return;
        }
        if (startMs < 0) startMs = 0;
        playEpisode(currentIndex, startMs, startMs > 3000);
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private void bindViews() {
        playerView = findViewById(R.id.player_view);
        bufferingView = findViewById(R.id.player_buffering);
        seekHud = findViewById(R.id.player_seek_hud);
        overlay = findViewById(R.id.player_overlay);
        titleView = findViewById(R.id.player_title);
        subtitleView = findViewById(R.id.player_subtitle);
        progressBar = findViewById(R.id.player_progress);
        timeCurrent = findViewById(R.id.player_time_current);
        timeTotal = findViewById(R.id.player_time_total);
        btnPrev = findViewById(R.id.player_btn_prev);
        btnRewind = findViewById(R.id.player_btn_rewind);
        btnPlayPause = findViewById(R.id.player_btn_play_pause);
        btnForward = findViewById(R.id.player_btn_forward);
        btnNext = findViewById(R.id.player_btn_next);
        btnEpisodes = findViewById(R.id.player_btn_episodes);
        btnAspect = findViewById(R.id.player_btn_aspect);
        panel = findViewById(R.id.player_panel);
        panelList = findViewById(R.id.player_episodes);
        errorView = findViewById(R.id.player_error);
        errorMsg = findViewById(R.id.player_error_msg);
        retryBtn = findViewById(R.id.player_retry);
        errorBackBtn = findViewById(R.id.player_error_back);

        btnPrev.setOnClickListener(this);
        btnRewind.setOnClickListener(this);
        btnPlayPause.setOnClickListener(this);
        btnForward.setOnClickListener(this);
        btnNext.setOnClickListener(this);
        btnEpisodes.setOnClickListener(this);
        btnAspect.setOnClickListener(this);
        retryBtn.setOnClickListener(this);
        errorBackBtn.setOnClickListener(this);
        Ui.focusScale(retryBtn, 1.05f);
        Ui.focusScale(errorBackBtn, 1.05f);
    }

    private void setupPanel() {
        panelList.setLayoutManager(new LinearLayoutManager(this, RecyclerView.VERTICAL, false));
        panelList.setItemAnimator(null);
        panelAdapter = new EpisodePanelAdapter(this, new EpisodePanelAdapter.Listener() {
            @Override
            public void onPick(int position) {
                if (position == currentIndex) {
                    hidePanelNow();
                    panelOpen = false;
                    showOverlay(HIDE_DELAY_MS);
                } else {
                    hidePanelNow();
                    panelOpen = false;
                    playEpisode(position, 0, false);
                }
            }
        });
        panelList.setAdapter(panelAdapter);
    }

    private void setupPlayer() {
        player = new SimpleExoPlayer.Builder(this).build();
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .setUsage(C.USAGE_MEDIA)
                .build();
        player.setAudioAttributes(attrs, true);
        player.setRepeatMode(Player.REPEAT_MODE_OFF);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (released) return;
                onStateChanged(playbackState);
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                if (released) return;
                onPlaybackError(error);
            }
        });
        playerView.setPlayer(player);
        applyAspectMode();
    }

    private MediaSource buildMediaSource(String url) {
        Uri uri = Uri.parse(url);
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(Http.UA)
                .setConnectTimeoutMs(10000)
                .setReadTimeoutMs(15000)
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(Collections.singletonMap("Accept", "*/*"));
        DefaultDataSource.Factory dataSource = new DefaultDataSource.Factory(this, http);
        if (url.toLowerCase(Locale.ROOT).contains(".m3u8")) {
            return new HlsMediaSource.Factory(dataSource)
                    .setAllowChunklessPreparation(true)
                    .createMediaSource(MediaItem.fromUri(uri));
        }
        return new ProgressiveMediaSource.Factory(dataSource).createMediaSource(MediaItem.fromUri(uri));
    }

    // ---------------------------------------------------------------------------------------------
    // Episode playback
    // ---------------------------------------------------------------------------------------------

    private void playEpisode(int index, long startMs, boolean showResumeToast) {
        if (player == null || index < 0 || index >= urls.size()) return;
        currentIndex = index;
        errorShowing = false;
        errorView.setVisibility(View.GONE);
        userPaused = false;
        tickCount = 0;
        lastKnownPosition = Math.max(0, startMs);
        lastKnownDuration = 0;
        String url = urls.get(index);
        try {
            MediaSource source = buildMediaSource(url);
            player.setMediaSource(source, Math.max(0, startMs));
            player.setPlayWhenReady(true);
            player.prepare();
        } catch (Exception e) {
            showPlaybackError("视频地址无效，无法开始播放");
            return;
        }
        updateEpisodeUi();
        updatePlayPauseLabel();
        saveInitialRecent(Math.max(0, startMs));
        showOverlay(3200L);
        if (!userPaused && overlayVisible) rescheduleHide(3200L);
        if (showResumeToast && startMs > 3000) {
            Toast.makeText(getApplicationContext(), R.string.player_toast_resume, Toast.LENGTH_SHORT).show();
        }
    }

    private void updateEpisodeUi() {
        if (currentIndex < 0 || currentIndex >= names.size()) return;
        String epName = names.get(currentIndex);
        titleView.setText(title.isEmpty() ? epName : title);
        subtitleView.setText(Ui.joinNonEmpty(" · ", epName, siteName));
        panelAdapter.setData(names, currentIndex);
        progressBar.setProgress(0);
        timeCurrent.setText(Ui.formatTime(lastKnownPosition));
        timeTotal.setText("--:--");
    }

    private void updatePrevNext() {
        if (btnPrev == null) return;
        boolean canPrev = currentIndex > 0;
        boolean canNext = currentIndex < urls.size() - 1;
        btnPrev.setEnabled(canPrev);
        btnNext.setEnabled(canNext);
        btnPrev.setAlpha(canPrev ? 1f : 0.35f);
        btnNext.setAlpha(canNext ? 1f : 0.35f);
        if (!canPrev && btnPrev.isFocused()) btnPlayPause.requestFocus();
        if (!canNext && btnNext.isFocused()) btnPlayPause.requestFocus();
    }

    private void updatePlayPauseLabel() {
        if (btnPlayPause == null || player == null) return;
        int state = player.getPlaybackState();
        if (state == Player.STATE_ENDED) {
            btnPlayPause.setText(R.string.player_replay);
        } else {
            boolean playing = player.getPlayWhenReady();
            btnPlayPause.setText(playing ? R.string.player_pause : R.string.player_play);
        }
        btnPlayPause.setContentDescription(getString(state == Player.STATE_ENDED ? R.string.player_replay
                : (player.getPlayWhenReady() ? R.string.player_pause : R.string.player_play)));
    }

    private void togglePlayPause() {
        if (player == null || errorShowing) return;
        if (player.getPlaybackState() == Player.STATE_ENDED) {
            player.seekTo(0);
            player.setPlayWhenReady(true);
            userPaused = false;
            updatePlayPauseLabel();
            rescheduleHide(HIDE_DELAY_MS);
            return;
        }
        if (player.getPlayWhenReady()) {
            player.setPlayWhenReady(false);
            userPaused = true;
            updatePlayPauseLabel();
            handler.removeCallbacks(hideRunnable);
        } else {
            player.setPlayWhenReady(true);
            userPaused = false;
            updatePlayPauseLabel();
            rescheduleHide(HIDE_DELAY_MS);
        }
    }

    private void playNextManual() {
        if (currentIndex >= urls.size() - 1) {
            if (overlayVisible) Toast.makeText(getApplicationContext(), R.string.player_toast_last, Toast.LENGTH_SHORT).show();
            return;
        }
        playEpisode(currentIndex + 1, 0, false);
    }

    private void playPrevManual() {
        if (currentIndex <= 0) {
            if (overlayVisible) Toast.makeText(getApplicationContext(), R.string.player_toast_first, Toast.LENGTH_SHORT).show();
            return;
        }
        playEpisode(currentIndex - 1, 0, false);
    }

    private void seekBy(long deltaMs, boolean showHud) {
        if (player == null || errorShowing) return;
        long dur = player.getDuration();
        if (dur <= 0 || dur == C.TIME_UNSET) dur = lastKnownDuration;
        long pos = player.getCurrentPosition();
        if (pos < 0) pos = 0;
        long target = pos + deltaMs;
        if (target < 0) target = 0;
        if (dur > 0 && target > dur) target = dur;
        player.seekTo(target);
        lastKnownPosition = target;
        if (showHud) {
            String prefix = getString(deltaMs >= 0 ? R.string.player_seek_forward : R.string.player_seek_back);
            showHud(getString(R.string.player_seek_fmt, prefix, Ui.formatTime(target)));
        }
        updateProgressUi();
        if (overlayVisible) rescheduleHide(HIDE_DELAY_MS);
    }

    private void showHud(String text) {
        if (seekHud == null) return;
        seekHud.removeCallbacks(hudRunnable);
        seekHud.setText(text);
        seekHud.setVisibility(View.VISIBLE);
        seekHud.setAlpha(1f);
        seekHud.postDelayed(hudRunnable, 900L);
    }

    private void cycleAspect() {
        aspectMode = (aspectMode + 1) % 3;
        applyAspectMode();
        int msg = aspectMode == 0 ? R.string.player_aspect_fit
                : aspectMode == 1 ? R.string.player_aspect_fill : R.string.player_aspect_zoom;
        showHud(getString(msg));
        rescheduleHide(HIDE_DELAY_MS);
    }

    private void applyAspectMode() {
        if (playerView == null) return;
        int mode = aspectMode == 0
                ? com.google.android.exoplayer2.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                : aspectMode == 1
                ? com.google.android.exoplayer2.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                : com.google.android.exoplayer2.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM;
        playerView.setResizeMode(mode);
    }

    // ---------------------------------------------------------------------------------------------
    // Overlay + episode drawer
    // ---------------------------------------------------------------------------------------------

    private void showOverlay(long autoHideDelayMs) {
        if (overlay == null || errorShowing || panelOpen) return;
        overlay.animate().cancel();
        boolean wasVisible = overlayVisible;
        overlayVisible = true;
        overlay.setVisibility(View.VISIBLE);
        overlay.setAlpha(1f);
        updateProgressUi();
        updatePlayPauseLabel();
        updatePrevNext();
        if (!wasVisible) {
            btnPlayPause.requestFocus();
        }
        rescheduleHide(autoHideDelayMs);
    }

    private void hideOverlay() {
        if (!overlayVisible) return;
        overlayVisible = false;
        handler.removeCallbacks(hideRunnable);
        View f = getCurrentFocus();
        if (f != null) f.clearFocus();
        overlay.animate().cancel();
        overlay.animate().alpha(0f).setDuration(150L).withEndAction(new Runnable() {
            @Override
            public void run() {
                if (!overlayVisible) overlay.setVisibility(View.GONE);
            }
        }).start();
    }

    private void hidePanelNow() {
        if (panel == null) return;
        panel.animate().cancel();
        panel.setVisibility(View.GONE);
        panel.setAlpha(1f);
        panel.setTranslationX(0f);
    }

    private void rescheduleHide(long delayMs) {
        handler.removeCallbacks(hideRunnable);
        if (!overlayVisible || panelOpen || errorShowing || userPaused) return;
        if (player != null && player.getPlaybackState() == Player.STATE_ENDED) return;
        if (delayMs <= 0) return;
        handler.postDelayed(hideRunnable, delayMs);
    }

    private void openEpisodePanel() {
        if (urls.isEmpty() || errorShowing) return;
        handler.removeCallbacks(hideRunnable);
        overlay.animate().cancel();
        overlayVisible = false;
        overlay.setVisibility(View.GONE);
        panelOpen = true;
        panel.animate().cancel();
        panel.setVisibility(View.VISIBLE);
        panel.setAlpha(0f);
        panel.setTranslationX(Ui.dp(this, 26));
        panel.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(180)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .start();
        panelAdapter.setData(names, currentIndex);
        panelList.scrollToPosition(currentIndex);
        focusCurrentPanelItem();
    }

    private void focusCurrentPanelItem() {
        panelList.post(new Runnable() {
            @Override
            public void run() {
                if (!panelOpen) return;
                RecyclerView.ViewHolder vh = panelList.findViewHolderForAdapterPosition(currentIndex);
                if (vh != null && vh.itemView.requestFocus()) return;
                panelList.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!panelOpen) return;
                        RecyclerView.ViewHolder vh2 = panelList.findViewHolderForAdapterPosition(currentIndex);
                        if (vh2 != null) {
                            vh2.itemView.requestFocus();
                        } else {
                            panelList.requestFocus();
                        }
                    }
                });
            }
        });
    }

    private void closeEpisodePanel(boolean focusEpisodesButton) {
        if (!panelOpen) return;
        panelOpen = false;
        panel.animate().cancel();
        panel.animate()
                .alpha(0f)
                .translationX(Ui.dp(this, 26))
                .setDuration(130)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!panelOpen) {
                            panel.setVisibility(View.GONE);
                            panel.setAlpha(1f);
                            panel.setTranslationX(0f);
                        }
                    }
                })
                .start();
        showOverlay(HIDE_DELAY_MS);
        if (focusEpisodesButton) {
            btnEpisodes.post(new Runnable() {
                @Override
                public void run() {
                    if (overlayVisible && !panelOpen) btnEpisodes.requestFocus();
                }
            });
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Player callbacks
    // ---------------------------------------------------------------------------------------------

    private void onStateChanged(int state) {
        if (state == Player.STATE_BUFFERING && !errorShowing) {
            bufferingView.setVisibility(View.VISIBLE);
        } else {
            bufferingView.setVisibility(View.GONE);
        }
        if (state == Player.STATE_READY) {
            long d = player.getDuration();
            if (d > 0 && d != C.TIME_UNSET) lastKnownDuration = d;
        }
        if (state == Player.STATE_ENDED) {
            userPaused = false;
            if (currentIndex < urls.size() - 1) {
                playEpisode(currentIndex + 1, 0, false);
            } else {
                saveRecentFromPlayer(true);
                updatePlayPauseLabel();
                updateProgressUi();
                showOverlay(0);
            }
        }
    }

    private void onPlaybackError(PlaybackException error) {
        long pos = player != null ? player.getCurrentPosition() : lastKnownPosition;
        long dur = player != null ? player.getDuration() : C.TIME_UNSET;
        if (pos > 0) lastKnownPosition = pos;
        if (dur > 0 && dur != C.TIME_UNSET) lastKnownDuration = dur;
        if (lastKnownPosition > 0) saveRecentFromPlayer(false);
        showPlaybackError(mapPlayerError(error));
    }

    private String mapPlayerError(PlaybackException error) {
        if (error == null) return getString(R.string.player_error_generic);
        int code = error.errorCode;
        if (code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                || code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                || code == PlaybackException.ERROR_CODE_IO_UNSPECIFIED) {
            return getString(R.string.player_error_network);
        }
        if (code == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
                || code == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
                || code == PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE) {
            return getString(R.string.player_error_http);
        }
        if (code == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
                || code == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED
                || code == PlaybackException.ERROR_CODE_DECODING_FAILED
                || code == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
                || code == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
                || code == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED) {
            return getString(R.string.player_error_decoder);
        }
        if (code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED
                || code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
                || code == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED
                || code == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED) {
            return getString(R.string.player_error_parse);
        }
        if (code >= 6000 && code < 7000) {
            return getString(R.string.player_error_drm);
        }
        return getString(R.string.player_error_generic);
    }

    private void showPlaybackError(String message) {
        handler.removeCallbacks(hideRunnable);
        errorShowing = true;
        if (panelOpen) {
            hidePanelNow();
            panelOpen = false;
        }
        overlayVisible = false;
        overlay.animate().cancel();
        overlay.setVisibility(View.GONE);
        bufferingView.setVisibility(View.GONE);
        errorView.setVisibility(View.VISIBLE);
        errorMsg.setText(message == null || message.isEmpty() ? getString(R.string.player_error_generic) : message);
        errorView.post(new Runnable() {
            @Override
            public void run() {
                if (!released) retryBtn.requestFocus();
            }
        });
    }

    private void retryPlayback() {
        if (urls.isEmpty()) return;
        errorShowing = false;
        errorView.setVisibility(View.GONE);
        playEpisode(currentIndex, Math.max(0, lastKnownPosition), false);
    }

    // ---------------------------------------------------------------------------------------------
    // Progress + persistence
    // ---------------------------------------------------------------------------------------------

    private void updateProgressUi() {
        if (progressBar == null || player == null) return;
        long dur = player.getDuration();
        if (dur <= 0 || dur == C.TIME_UNSET) dur = lastKnownDuration;
        long pos = player.getCurrentPosition();
        if (pos < 0) pos = 0;
        if (dur > 0 && pos > dur) pos = dur;
        int progress = dur > 0 ? (int) Math.max(0, Math.min(1000, pos * 1000L / dur)) : 0;
        progressBar.setProgress(progress);
        timeCurrent.setText(Ui.formatTime(pos));
        timeTotal.setText(dur > 0 ? Ui.formatTime(dur) : "--:--");
    }

    private Models.RecentItem buildRecent(long positionMs, long durationMs) {
        Models.RecentItem r = new Models.RecentItem();
        r.api = api;
        r.siteName = siteName;
        r.videoId = videoId;
        r.title = title;
        r.pic = pic;
        r.remarks = remarks;
        r.year = year;
        r.typeName = typeName;
        r.groupName = groupName;
        r.episodeIndex = currentIndex;
        r.episodeName = currentIndex >= 0 && currentIndex < names.size() ? names.get(currentIndex) : "";
        r.totalEpisodes = urls.size();
        r.positionMs = Math.max(0, positionMs);
        r.durationMs = Math.max(0, durationMs);
        r.episodeNames = new ArrayList<>(names);
        r.episodeUrls = new ArrayList<>(urls);
        return r;
    }

    private void saveInitialRecent(long startMs) {
        if (urls.isEmpty()) return;
        Models.RecentItem r = buildRecent(startMs, 0);
        App.repo().saveRecent(r);
    }

    private void saveRecentFromPlayer(boolean ended) {
        if (urls.isEmpty()) return;
        long dur = player != null ? player.getDuration() : lastKnownDuration;
        if (dur <= 0 || dur == C.TIME_UNSET) dur = lastKnownDuration;
        long pos = player != null ? player.getCurrentPosition() : lastKnownPosition;
        if (ended && dur > 0) pos = dur;
        if (pos < 0) pos = 0;
        if (dur <= 0) return;
        Models.RecentItem r = buildRecent(pos, dur);
        App.repo().saveRecent(r);
    }

    // ---------------------------------------------------------------------------------------------
    // Lifecycle + keys
    // ---------------------------------------------------------------------------------------------

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(tickRunnable);
        handler.post(tickRunnable);
        if (player != null) {
            player.setPlayWhenReady(!userPaused && !errorShowing && player.getPlaybackState() != Player.STATE_ENDED);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tickRunnable);
        handler.removeCallbacks(hideRunnable);
        if (player != null && player.getPlaybackState() == Player.STATE_READY) {
            saveRecentFromPlayer(false);
        }
        if (player != null) player.setPlayWhenReady(false);
    }

    @Override
    protected void onDestroy() {
        released = true;
        handler.removeCallbacksAndMessages(null);
        if (player != null) {
            if (playerView != null) playerView.setPlayer(null);
            player.release();
            player = null;
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (panelOpen) {
            closeEpisodePanel(true);
            return;
        }
        if (errorShowing) {
            finish();
            return;
        }
        if (overlayVisible) {
            hideOverlay();
            return;
        }
        super.onBackPressed();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_MEDIA_PLAY
                    || code == KeyEvent.KEYCODE_MEDIA_PAUSE || code == KeyEvent.KEYCODE_HEADSETHOOK) {
                togglePlayPause();
                if (overlayVisible) rescheduleHide(HIDE_DELAY_MS);
                return true;
            }
            if (code == KeyEvent.KEYCODE_MEDIA_NEXT) {
                playNextManual();
                return true;
            }
            if (code == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
                playPrevManual();
                return true;
            }
            if (panelOpen) {
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                    closeEpisodePanel(true);
                    return true;
                }
                return super.dispatchKeyEvent(event);
            }
            if (errorShowing) {
                return super.dispatchKeyEvent(event);
            }
            boolean center = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                    || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_SPACE;
            if (center) {
                if (!overlayVisible) {
                    showOverlay(HIDE_DELAY_MS);
                    return true;
                }
                if (getCurrentFocus() == null) {
                    btnPlayPause.requestFocus();
                    return true;
                }
                rescheduleHide(HIDE_DELAY_MS);
                return super.dispatchKeyEvent(event);
            }
            if (!overlayVisible) {
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                    seekBy(-SEEK_STEP_MS, true);
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    seekBy(SEEK_STEP_MS, true);
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                        || code == KeyEvent.KEYCODE_MENU) {
                    showOverlay(HIDE_DELAY_MS);
                    return true;
                }
            } else if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                    || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                rescheduleHide(HIDE_DELAY_MS);
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.player_btn_prev) {
            playPrevManual();
        } else if (id == R.id.player_btn_rewind) {
            seekBy(-SEEK_STEP_MS, false);
        } else if (id == R.id.player_btn_play_pause) {
            togglePlayPause();
        } else if (id == R.id.player_btn_forward) {
            seekBy(SEEK_STEP_MS, false);
        } else if (id == R.id.player_btn_next) {
            playNextManual();
        } else if (id == R.id.player_btn_episodes) {
            openEpisodePanel();
        } else if (id == R.id.player_btn_aspect) {
            cycleAspect();
        } else if (id == R.id.player_retry) {
            retryPlayback();
        } else if (id == R.id.player_error_back) {
            finish();
        }
    }
}
