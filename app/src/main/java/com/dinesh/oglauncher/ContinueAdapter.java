package com.dinesh.oglauncher;

import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/** Compact "Continue watching" pills. Text and app icon only, because the launcher has no internet access. */
final class ContinueAdapter extends RecyclerView.Adapter<ContinueAdapter.EntryVH> {

    interface Listener {
        void onEntryClick(ContinueWatching.Entry entry);

        void onEntryFocused(ContinueWatching.Entry entry);
    }

    private static final float FOCUS_SCALE = 1.05f;

    private final List<ContinueWatching.Entry> entries = new ArrayList<>();
    private final Listener listener;

    ContinueAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    void submit(@NonNull List<ContinueWatching.Entry> list) {
        entries.clear();
        entries.addAll(list);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public EntryVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new EntryVH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_continue, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull EntryVH holder, int position) {
        ContinueWatching.Entry entry = entries.get(position);
        holder.title.setText(entry.title);
        holder.subtitle.setText(entry.subtitle);
        holder.subtitle.setVisibility(entry.subtitle.isEmpty() ? View.GONE : View.VISIBLE);
        holder.progress.setProgress(entry.progressPercent);
        holder.progress.setVisibility(entry.progressPercent > 0 ? View.VISIBLE : View.INVISIBLE);
        try {
            holder.icon.setImageDrawable(
                    holder.itemView.getContext().getPackageManager().getApplicationIcon(entry.packageName));
        } catch (PackageManager.NameNotFoundException e) {
            holder.icon.setImageDrawable(null);
        }
        holder.itemView.setOnClickListener(v -> listener.onEntryClick(entry));
        holder.itemView.setOnFocusChangeListener((v, hasFocus) -> {
            float scale = hasFocus ? FOCUS_SCALE : 1f;
            v.animate().scaleX(scale).scaleY(scale).setDuration(160).start();
            if (hasFocus) listener.onEntryFocused(entry);
        });
    }

    @Override
    public int getItemCount() {
        return entries.size();
    }

    static final class EntryVH extends RecyclerView.ViewHolder {
        final ImageView icon;
        final TextView title;
        final TextView subtitle;
        final ProgressBar progress;

        EntryVH(@NonNull View itemView) {
            super(itemView);
            icon = itemView.findViewById(R.id.cont_icon);
            title = itemView.findViewById(R.id.cont_title);
            subtitle = itemView.findViewById(R.id.cont_subtitle);
            progress = itemView.findViewById(R.id.cont_progress);
            progress.setProgressTintList(ColorStateList.valueOf(itemView.getContext().getColor(R.color.og_crimson)));
            progress.setProgressBackgroundTintList(ColorStateList.valueOf(0x40FFFFFF));
        }
    }
}
