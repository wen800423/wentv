package com.xingmu.tv.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.xingmu.tv.R;

import java.util.ArrayList;
import java.util.List;

/** Right-side episode drawer shown inside the player. */
public class EpisodePanelAdapter extends RecyclerView.Adapter<EpisodePanelAdapter.VH> {

    public interface Listener {
        void onPick(int position);
    }

    private final Context context;
    private final Listener listener;
    private final List<String> names = new ArrayList<>();
    private int current = -1;

    public EpisodePanelAdapter(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
    }

    public void setData(List<String> newNames, int currentIndex) {
        names.clear();
        if (newNames != null) names.addAll(newNames);
        current = currentIndex;
        notifyDataSetChanged();
    }

    public void setCurrent(int currentIndex) {
        current = currentIndex;
        notifyDataSetChanged();
    }

    public int getCurrent() {
        return current;
    }

    @Override
    public int getItemCount() {
        return names.size();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(context).inflate(R.layout.item_episode_panel, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        String name = names.get(position);
        boolean isCurrent = position == current;
        holder.text.setSelected(isCurrent);
        holder.text.setText(isCurrent
                ? name + "  ·  " + context.getString(R.string.player_current_tag)
                : name);
        holder.text.setContentDescription("第 " + (position + 1) + " 集，" + name + (isCurrent ? "，播放中" : ""));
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
                    if (pos != RecyclerView.NO_POSITION && pos < names.size() && listener != null) {
                        listener.onPick(pos);
                    }
                }
            });
        }
    }
}
