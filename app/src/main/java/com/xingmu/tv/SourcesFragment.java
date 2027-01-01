package com.xingmu.tv;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.xingmu.tv.data.Http;
import com.xingmu.tv.data.Models;
import com.xingmu.tv.data.Repo;
import com.xingmu.tv.ui.BaseFragment;
import com.xingmu.tv.ui.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * Two-pane line/site browser. Selecting a line previews its sites on the right;
 * pressing OK on a site switches the active source and returns to Home.
 */
public class SourcesFragment extends BaseFragment implements View.OnClickListener {

    private RecyclerView linesRv;
    private RecyclerView sitesRv;
    private TextView linesCount;
    private TextView sitesMeta;
    private LinearLayoutHelper stateHelper;
    private ProgressBar stateProgress;
    private TextView stateTitle;
    private TextView stateText;
    private TextView retry;

    private LineAdapter lineAdapter;
    private SiteAdapter siteAdapter;
    private Models.Line currentLine;
    private Models.Site currentSite;
    private Models.Line previewLine;
    private String boundSignature = "";
    private int previewSeq = 0;
    private int bindSeq = 0;
    private boolean loadingSites = false;

    /** Small holder so we avoid importing android.widget.LinearLayout just for one cast. */
    private static class LinearLayoutHelper {
        View root;

        LinearLayoutHelper(View root) {
            this.root = root;
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_sources, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        linesRv = view.findViewById(R.id.sources_lines);
        sitesRv = view.findViewById(R.id.sources_sites);
        linesCount = view.findViewById(R.id.sources_lines_count);
        sitesMeta = view.findViewById(R.id.sources_sites_meta);
        stateHelper = new LinearLayoutHelper(view.findViewById(R.id.sources_sites_state));
        stateProgress = view.findViewById(R.id.sources_progress);
        stateTitle = view.findViewById(R.id.sources_state_title);
        stateText = view.findViewById(R.id.sources_state_text);
        retry = view.findViewById(R.id.sources_retry);
        Ui.focusScale(retry, 1.05f);
        retry.setOnClickListener(this);

        linesRv.setLayoutManager(new LinearLayoutManager(requireContext(), RecyclerView.VERTICAL, false));
        sitesRv.setLayoutManager(new LinearLayoutManager(requireContext(), RecyclerView.VERTICAL, false));
        linesRv.setItemAnimator(null);
        sitesRv.setItemAnimator(null);
        linesRv.setHasFixedSize(false);
        sitesRv.setHasFixedSize(false);

        lineAdapter = new LineAdapter();
        siteAdapter = new SiteAdapter();
        linesRv.setAdapter(lineAdapter);
        sitesRv.setAdapter(siteAdapter);
    }

    private boolean isPageVisible() {
        return isAdded() && !isHidden() && getView() != null && getView().getWindowToken() != null;
    }

    private String currentSignature() {
        Repo repo = App.repo();
        Models.ConfigInfo cfg = repo.getConfigInfo();
        Models.Line line = repo.getCurrentLine();
        Models.Site site = repo.getCurrentSite();
        if (cfg == null || line == null || site == null) return "none";
        return cfg.sourceUrl + "|" + line.url + "|" + site.api;
    }

    @Override
    public void onPageShown() {
        if (!currentSignature().equals(boundSignature)) {
            clearLastFocused();
            bindFromRepo();
            return;
        }
        super.onPageShown();
    }

    @Override
    public void focusDefault() {
        focusPreviewLine();
    }

    public void onSourceChanged() {
        boundSignature = "";
    }

    private void bindFromRepo() {
        final Repo repo = App.repo();
        final Models.ConfigInfo cfg = repo.getConfigInfo();
        final Models.Line line = repo.getCurrentLine();
        if (cfg == null || line == null) {
            showStateLoading(getString(R.string.sources_loading), "");
            stateHelper.root.post(new Runnable() {
                @Override
                public void run() {
                    repo.ensureReady(false, new Repo.Cb<Models.Selection>() {
                        @Override
                        public void ok(Models.Selection sel) {
                            if (!isAdded()) return;
                            populate(sel.config, sel.line, sel.site);
                        }

                        @Override
                        public void fail(String message) {
                            if (!isAdded()) return;
                            showConfigError(message);
                        }
                    });
                }
            });
            return;
        }
        populate(cfg, line, repo.getCurrentSite());
    }

    private void populate(Models.ConfigInfo cfg, Models.Line line, Models.Site site) {
        if (cfg == null || line == null || site == null) return;
        boundSignature = currentSignature();
        currentLine = line;
        currentSite = site;
        previewLine = line;
        loadingSites = false;
        previewSeq++;
        linesCount.setText(getString(R.string.sources_lines_count_fmt, cfg.lines.size()));
        lineAdapter.setData(cfg.lines, line.url, previewLine.url);
        showSitesForLine(line, false);
        if (isPageVisible() && !hasOwnFocus()) {
            linesRv.post(new Runnable() {
                @Override
                public void run() {
                    if (isPageVisible() && !hasOwnFocus()) focusPreviewLine();
                }
            });
        }
    }

    private void focusPreviewLine() {
        if (lineAdapter == null || lineAdapter.getItemCount() == 0) {
            if (retry != null && retry.getVisibility() == View.VISIBLE) retry.requestFocus();
            return;
        }
        int pos = lineAdapter.indexOfUrl(previewLine == null ? null : previewLine.url);
        if (pos < 0) pos = 0;
        linesRv.scrollToPosition(pos);
        final int target = pos;
        linesRv.post(new Runnable() {
            @Override
            public void run() {
                if (!isPageVisible()) return;
                RecyclerView.ViewHolder vh = linesRv.findViewHolderForAdapterPosition(target);
                if (vh != null) {
                    vh.itemView.requestFocus();
                } else {
                    linesRv.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isPageVisible()) return;
                            RecyclerView.ViewHolder vh2 = linesRv.findViewHolderForAdapterPosition(target);
                            if (vh2 != null) vh2.itemView.requestFocus();
                        }
                    });
                }
            }
        });
    }

    private void showSitesForLine(Models.Line line, boolean isLoading) {
        boolean isCurrentLine = currentLine != null && line.url.equals(currentLine.url);
        List<Models.Site> sites = line.sites == null ? new ArrayList<Models.Site>() : line.sites;
        if (isLoading) {
            siteAdapter.setData(new ArrayList<Models.Site>(), null, false);
            sitesRv.setVisibility(View.INVISIBLE);
            showStateLoading(getString(R.string.sources_loading), line.name);
            sitesMeta.setText("");
            return;
        }
        siteAdapter.setData(sites, isCurrentLine ? currentSite.api : null, isCurrentLine);
        if (sites.isEmpty()) {
            sitesRv.setVisibility(View.INVISIBLE);
            stateProgress.setVisibility(View.GONE);
            retry.setVisibility(View.GONE);
            stateHelper.root.setVisibility(View.VISIBLE);
            stateTitle.setText(R.string.sources_no_sites);
            stateText.setText(R.string.sources_no_sites_desc);
            stateText.setVisibility(View.VISIBLE);
            sitesMeta.setText("");
            return;
        }
        stateHelper.root.setVisibility(View.GONE);
        sitesRv.setVisibility(View.VISIBLE);
        String meta = getString(R.string.sources_site_count_fmt, sites.size());
        if (line.unsupportedSites > 0) {
            meta += " · " + getString(R.string.sources_filtered_fmt, line.unsupportedSites);
        }
        sitesMeta.setText(meta);
    }

    private void showStateLoading(String title, String text) {
        stateHelper.root.setVisibility(View.VISIBLE);
        stateProgress.setVisibility(View.VISIBLE);
        retry.setVisibility(View.GONE);
        stateTitle.setText(title);
        stateTitle.setVisibility(View.VISIBLE);
        stateText.setText(text == null ? "" : text);
        stateText.setVisibility(View.VISIBLE);
    }

    private void showConfigError(String message) {
        boundSignature = "";
        siteAdapter.setData(new ArrayList<Models.Site>(), null, false);
        sitesRv.setVisibility(View.INVISIBLE);
        stateHelper.root.setVisibility(View.VISIBLE);
        stateProgress.setVisibility(View.GONE);
        retry.setVisibility(View.VISIBLE);
        stateTitle.setText(R.string.sources_error_title);
        stateTitle.setVisibility(View.VISIBLE);
        stateText.setText(message == null ? "" : message);
        stateText.setVisibility(View.VISIBLE);
        sitesMeta.setText("");
        if (isPageVisible()) {
            stateHelper.root.post(new Runnable() {
                @Override
                public void run() {
                    if (isPageVisible() && !hasOwnFocus()) retry.requestFocus();
                }
            });
        }
    }

    @Override
    public void onClick(View v) {
        if (v.getId() == R.id.sources_retry) {
            clearLastFocused();
            bindFromRepo();
        }
    }

    private void onLineClicked(final Models.Line line) {
        if (line == null) return;
        previewLine = line;
        lineAdapter.setPreviewUrl(line.url);
        if (line.loaded && line.sites != null) {
            loadingSites = false;
            showSitesForLine(line, false);
            return;
        }
        final int seq = ++previewSeq;
        loadingSites = true;
        showSitesForLine(line, true);
        App.repo().loadLineForPreview(line, new Repo.Cb<Models.Line>() {
            @Override
            public void ok(Models.Line loaded) {
                if (!isAdded() || seq != previewSeq) return;
                loadingSites = false;
                if (previewLine == line) showSitesForLine(line, false);
            }

            @Override
            public void fail(String message) {
                if (!isAdded() || seq != previewSeq) return;
                loadingSites = false;
                siteAdapter.setData(new ArrayList<Models.Site>(), null, false);
                sitesRv.setVisibility(View.INVISIBLE);
                showStateLoading(getString(R.string.sources_error_title), message);
                stateProgress.setVisibility(View.GONE);
            }
        });
    }

    private void onSiteClicked(Models.Site site) {
        if (site == null || previewLine == null || loadingSites) return;
        Models.Line line = previewLine;
        if (line.sites == null || !line.sites.contains(site)) return;
        Repo repo = App.repo();
        repo.selectSite(line, site);
        Toast.makeText(requireContext().getApplicationContext(),
                getString(R.string.sources_selected_fmt, line.name, site.name), Toast.LENGTH_SHORT).show();
        boundSignature = "";
        if (getActivity() instanceof MainActivity) {
            MainActivity activity = (MainActivity) getActivity();
            activity.onSourceChanged();
            activity.goHomePage();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Adapters
    // ---------------------------------------------------------------------------------------------

    private class LineAdapter extends RecyclerView.Adapter<LineVH> {
        private final List<Models.Line> data = new ArrayList<>();
        private String currentUrl;
        private String previewUrl;

        void setData(List<Models.Line> lines, String currentUrl, String previewUrl) {
            data.clear();
            if (lines != null) data.addAll(lines);
            this.currentUrl = currentUrl;
            this.previewUrl = previewUrl;
            notifyDataSetChanged();
        }

        void setPreviewUrl(String url) {
            this.previewUrl = url;
            notifyDataSetChanged();
        }

        int indexOfUrl(String url) {
            if (url == null) return -1;
            for (int i = 0; i < data.size(); i++) {
                if (url.equals(data.get(i).url)) return i;
            }
            return -1;
        }

        @Override
        public int getItemCount() {
            return data.size();
        }

        @NonNull
        @Override
        public LineVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_line, parent, false);
            return new LineVH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull LineVH holder, int position) {
            final Models.Line line = data.get(position);
            holder.name.setText(line.name);
            boolean isCurrent = line.url.equals(currentUrl);
            boolean isPreview = line.url.equals(previewUrl);
            String sub;
            if (!line.loaded) {
                sub = Http.host(line.url) + " · 按确定键加载";
            } else {
                sub = (isCurrent ? "当前 · " : "") + getString(R.string.sources_site_count_fmt, line.supportedCount());
                if (line.unsupportedSites > 0) {
                    sub += " · 过滤 " + line.unsupportedSites;
                }
            }
            holder.sub.setText(sub);
            holder.itemView.setSelected(isPreview);
            holder.itemView.setContentDescription(line.name + "，" + sub);
            holder.itemView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onLineClicked(line);
                }
            });
        }
    }

    private class LineVH extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView sub;

        LineVH(View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.line_name);
            sub = itemView.findViewById(R.id.line_sub);
            Ui.focusScale(itemView, 1.025f);
        }
    }

    private class SiteAdapter extends RecyclerView.Adapter<SiteVH> {
        private final List<Models.Site> data = new ArrayList<>();
        private String currentApi;
        private boolean previewIsCurrentLine;

        void setData(List<Models.Site> sites, String currentApi, boolean previewIsCurrentLine) {
            data.clear();
            if (sites != null) data.addAll(sites);
            this.currentApi = currentApi;
            this.previewIsCurrentLine = previewIsCurrentLine;
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return data.size();
        }

        @NonNull
        @Override
        public SiteVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_site, parent, false);
            return new SiteVH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull SiteVH holder, int position) {
            final Models.Site site = data.get(position);
            boolean isCurrent = previewIsCurrentLine && currentApi != null && currentApi.equals(site.api);
            holder.name.setText(site.name);
            if (isCurrent) {
                holder.badge.setVisibility(View.VISIBLE);
                holder.badge.setText(R.string.sources_current);
            } else if (site.searchable) {
                holder.badge.setVisibility(View.VISIBLE);
                holder.badge.setText(R.string.sources_searchable);
            } else {
                holder.badge.setVisibility(View.GONE);
            }
            String sub = site.host() + (site.searchable ? " · 支持搜索" : " · 仅浏览");
            holder.sub.setText(sub);
            holder.itemView.setSelected(isCurrent);
            holder.itemView.setContentDescription(site.name + "，" + sub + (isCurrent ? "，当前片源" : ""));
            holder.itemView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onSiteClicked(site);
                }
            });
        }
    }

    private class SiteVH extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView sub;
        final TextView badge;

        SiteVH(View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.site_name);
            sub = itemView.findViewById(R.id.site_sub);
            badge = itemView.findViewById(R.id.site_badge);
            Ui.focusScale(itemView, 1.025f);
        }
    }
}
