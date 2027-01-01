package com.xingmu.tv.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.xingmu.tv.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Poster card adapter used by home rows, search results, favorites and the library grid.
 * Horizontal rows use a fixed card width; grids use match_parent cells with margins.
 */
public class PosterAdapter extends RecyclerView.Adapter<PosterAdapter.VH> {

    public interface Listener {
        void onItemClick(int position, PosterItem item);
    }

    public static class PosterItem {
        public String title = "";
        public String subtitle = "";
        public String image = "";
        public String badge = "";
        /** 0..100 shows the continue-watching bar; negative hides it. */
        public int progress = -1;
        public Object payload;

        public PosterItem() {
        }

        public PosterItem(String title, String image, String badge, Object payload) {
            this.title = title;
            this.image = image;
            this.badge = badge;
            this.payload = payload;
        }
    }

    private final Context context;
    private final boolean grid;
    private final Listener listener;
    private final List<PosterItem> items = new ArrayList<>();
    private final int cardWidth;
    private final int gap;
    private final int radiusPx;

    public PosterAdapter(Context context, boolean grid, Listener listener) {
        this.context = context;
        this.grid = grid;
        this.listener = listener;
        this.cardWidth = context.getResources().getDimensionPixelSize(R.dimen.card_width);
        this.gap = context.getResources().getDimensionPixelSize(R.dimen.card_gap);
        this.radiusPx = context.getResources().getDimensionPixelSize(R.dimen.card_radius);
    }

    public void setItems(List<PosterItem> newItems) {
        items.clear();
        if (newItems != null) items.addAll(newItems);
        notifyDataSetChanged();
    }

    public void addItems(List<PosterItem> more) {
        if (more == null || more.isEmpty()) return;
        int start = items.size();
        items.addAll(more);
        notifyItemRangeInserted(start, more.size());
    }

    public List<PosterItem> getItems() {
        return items;
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(context).inflate(R.layout.item_poster, parent, false);
        RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                grid ? ViewGroup.LayoutParams.MATCH_PARENT : cardWidth,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        if (grid) {
            int half = gap / 2;
            lp.setMargins(half, 0, half, gap);
        } else {
            lp.setMargins(0, 0, gap, 0);
        }
        v.setLayoutParams(lp);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        PosterItem it = items.get(position);
        holder.itemView.animate().cancel();
        holder.itemView.setScaleX(1f);
        holder.itemView.setScaleY(1f);
        holder.title.setText(it.title);
        if (it.subtitle != null && !it.subtitle.isEmpty()) {
            holder.subtitle.setVisibility(View.VISIBLE);
            holder.subtitle.setText(it.subtitle);
        } else {
            holder.subtitle.setVisibility(View.GONE);
        }
        if (it.badge != null && !it.badge.isEmpty()) {
            holder.badge.setVisibility(View.VISIBLE);
            holder.badge.setText(it.badge);
        } else {
            holder.badge.setVisibility(View.GONE);
        }
        if (it.progress >= 0) {
            holder.progress.setVisibility(View.VISIBLE);
            holder.progress.setProgress(Ui.clamp(it.progress, 0, 100));
        } else {
            holder.progress.setVisibility(View.GONE);
        }
        String desc = it.title;
        if (it.badge != null && !it.badge.isEmpty()) desc = desc + "，" + it.badge;
        holder.image.setContentDescription(context.getString(R.string.cd_poster) + "：" + desc);
        Ui.loadPoster(holder.image, it.image, radiusPx);
    }

    @Override
    public void onViewRecycled(@NonNull VH holder) {
        super.onViewRecycled(holder);
        holder.itemView.animate().cancel();
        holder.itemView.setScaleX(1f);
        holder.itemView.setScaleY(1f);
        try {
            Glide.with(holder.image.getContext().getApplicationContext()).clear(holder.image);
        } catch (Exception ignored) {
        }
    }

    class VH extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView title;
        final TextView subtitle;
        final TextView badge;
        final ProgressBar progress;

        VH(View itemView) {
            super(itemView);
            image = itemView.findViewById(R.id.poster_image);
            title = itemView.findViewById(R.id.poster_title);
            subtitle = itemView.findViewById(R.id.poster_subtitle);
            badge = itemView.findViewById(R.id.poster_badge);
            progress = itemView.findViewById(R.id.poster_progress);
            itemView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int pos = getAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION && pos < items.size() && listener != null) {
                        listener.onItemClick(pos, items.get(pos));
                    }
                }
            });
            Ui.focusScale(itemView, 1.05f);
        }
    }
}
