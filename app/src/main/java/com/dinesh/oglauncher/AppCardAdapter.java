package com.dinesh.oglauncher;

import android.graphics.Bitmap;
import android.graphics.Outline;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * v2 Clean Premium App Card Adapter:
 * - True hardware-accelerated rounded corner clipping (12dp radius)
 * - Automatic custom 640x360 artwork from /sdcard/OGLauncher/cards/<pkg>.jpg
 * - Zero grey banner bars; brand colors stay intact
 * - Subtle 1.06x scale + hairline crimson focus border
 */
public class AppCardAdapter extends RecyclerView.Adapter<AppCardAdapter.CardVH> {

    public interface Listener {
        void onAppClick(AppRepository.AppItem item);
        void onAppLongClick(AppRepository.AppItem item);
        void onAppFocused(AppRepository.AppItem item);
    }

    private final List<AppRepository.AppItem> items = new ArrayList<>();
    private final Listener listener;
    private final OgAssetStore assetStore;
    private final boolean gridMode;

    public AppCardAdapter(@NonNull Listener listener, @NonNull OgAssetStore assetStore, boolean gridMode) {
        this.listener = listener;
        this.assetStore = assetStore;
        this.gridMode = gridMode;
    }

    public void submit(List<AppRepository.AppItem> list) {
        items.clear();
        if (list != null) items.addAll(list);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public CardVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_app_card, parent, false);
        float density = parent.getResources().getDisplayMetrics().density;
        float radiusPx = 12f * density;

        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
        v.setClipToOutline(true);

        if (gridMode) {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = Math.round(88f * density);
            v.setLayoutParams(lp);
        }
        return new CardVH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull CardVH holder, int position) {
        AppRepository.AppItem item = items.get(position);
        Bitmap customCard = assetStore.getCustomCard(item.packageName);

        if (customCard != null) {
            holder.banner.setVisibility(View.VISIBLE);
            holder.banner.setScaleType(ImageView.ScaleType.CENTER_CROP);
            holder.banner.setImageBitmap(customCard);
            holder.iconWrap.setVisibility(View.GONE);
        } else if (item.banner != null) {
            holder.banner.setVisibility(View.VISIBLE);
            holder.banner.setScaleType(ImageView.ScaleType.CENTER_CROP);
            holder.banner.setImageDrawable(item.banner);
            holder.iconWrap.setVisibility(View.GONE);
        } else {
            holder.banner.setVisibility(View.GONE);
            holder.iconWrap.setVisibility(View.VISIBLE);
            holder.icon.setImageDrawable(item.icon);
            holder.label.setText(item.label);
        }

        holder.itemView.setOnClickListener(v -> listener.onAppClick(item));
        holder.itemView.setOnLongClickListener(v -> {
            listener.onAppLongClick(item);
            return true;
        });
        holder.itemView.setOnFocusChangeListener((v, hasFocus) -> {
            float scale = hasFocus ? 1.06f : 1.0f;
            v.animate().cancel();
            v.animate()
                    .scaleX(scale)
                    .scaleY(scale)
                    .setDuration(110)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f))
                    .withLayer()
                    .start();
            v.setZ(hasFocus ? 10f : 0f);
            if (hasFocus) {
                listener.onAppFocused(item);
            }
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class CardVH extends RecyclerView.ViewHolder {
        final ImageView banner;
        final View iconWrap;
        final ImageView icon;
        final TextView label;

        CardVH(@NonNull View itemView) {
            super(itemView);
            banner = itemView.findViewById(R.id.card_banner);
            iconWrap = itemView.findViewById(R.id.card_icon_wrap);
            icon = itemView.findViewById(R.id.card_icon);
            label = itemView.findViewById(R.id.card_label);
        }
    }
}
