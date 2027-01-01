package com.xingmu.tv.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.xingmu.tv.R;
import com.xingmu.tv.data.Models;

import java.util.ArrayList;
import java.util.List;

/** Episode grid on the detail screen (only direct-playable episodes are passed in). */
public class EpisodeAdapter extends RecyclerView.Adapter<EpisodeAdapter.VH> {

    public interface Listener {
        void onEpisodeClick(int position, Models.Episode episode);
    }

    private final Context context;
    private final Listener listener;
    private final List<Models.Episode> items = new ArrayList<>();
    private final int gap;

    public EpisodeAdapter(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
        this.gap = context.getResources().getDimensionPixelSize(R.dimen.episode_gap);
    }

    public void setItems(List<Models.Episode> newItems) {
        items.clear();
        if (newItems != null) items.addAll(newItems);
        notifyDataSetChanged();
    }

    public List<Models.Episode> getItems() {
        return items;
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(context).inflate(R.layout.item_episode, parent, false);
        RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int half = gap / 2;
        lp.setMargins(half, 0, half, gap);
        v.setLayoutParams(lp);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Models.Episode ep = items.get(position);
        holder.text.animate().cancel();
        holder.text.setScaleX(1f);
        holder.text.setScaleY(1f);
        holder.text.setText(ep.name);
        holder.text.setContentDescription("第 " + (position + 1) + " 集，" + ep.name);
    }

    class VH extends RecyclerView.ViewHolder {
        final TextView text;

        VH(View itemView) {
            super(itemView);
            text = (TextView) itemView;
            text.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int pos = getAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION && pos < items.size() && listener != null) {
                        listener.onEpisodeClick(pos, items.get(pos));
                    }
                }
            });
            Ui.focusScale(text, 1.04f);
        }
    }
}
