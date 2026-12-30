package com.dinesh.oglauncher;

import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import androidx.recyclerview.widget.RecyclerView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * v2 Clean Premium App Card Adapter:
 * - True hardware-accelerated rounded corner clipping (12dp radius)
 * - Automatic custom 640x360 artwork from /sdcard/OGLauncher/cards/<pkg>.jpg
 * - Zero grey banner bars; brand colors stay intact
 * - Spring lift, slight curved-screen tilt, one-shot light sweep
 * - Focus stroke tinted with the current scene accent
 */
public class AppCardAdapter extends RecyclerView.Adapter<AppCardAdapter.CardVH> {

    public interface Listener {
        void onAppClick(AppRepository.AppItem item, View card);
        void onAppLongClick(AppRepository.AppItem item);
        void onAppFocused(AppRepository.AppItem item);
    }

    private static final float FOCUS_SCALE = 1.07f;
    private static final float MAX_TILT_DEG = 3.5f;
    private static final android.view.animation.DecelerateInterpolator EASE =
            new android.view.animation.DecelerateInterpolator(1.8f);

    private static int accentColor = SceneAccent.DEFAULT;
    private static WeakReference<CardVH> focusedCard = new WeakReference<>(null);

    /** Re-tints the focused card now; other cards pick the colour up on their next focus. */
    public static void setAccent(int color) {
        if (color == accentColor) return;
        accentColor = color;
        CardVH vh = focusedCard.get();
        if (vh != null && vh.itemView.hasFocus()) vh.applyStroke(true);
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

        holder.itemView.setOnClickListener(v -> listener.onAppClick(item, v));
        holder.itemView.setOnLongClickListener(v -> {
            listener.onAppLongClick(item);
            return true;
        });
        holder.itemView.setOnFocusChangeListener((v, hasFocus) -> {
            holder.animateFocus(hasFocus);
            if (hasFocus) {
                focusedCard = new WeakReference<>(holder);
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
        final View shine;
        final GradientDrawable stroke = new GradientDrawable();
        final SpringAnimation springX;
        final SpringAnimation springY;
        final float density;

        CardVH(@NonNull View itemView) {
            super(itemView);
            banner = itemView.findViewById(R.id.card_banner);
            iconWrap = itemView.findViewById(R.id.card_icon_wrap);
            icon = itemView.findViewById(R.id.card_icon);
            label = itemView.findViewById(R.id.card_label);
            shine = itemView.findViewById(R.id.card_shine);
            density = itemView.getResources().getDisplayMetrics().density;

            stroke.setCornerRadius(12f * density);
            itemView.findViewById(R.id.card_stroke).setBackground(stroke);
            applyStroke(false);

            itemView.setCameraDistance(9000f * density);
            springX = spring(DynamicAnimation.SCALE_X);
            springY = spring(DynamicAnimation.SCALE_Y);
        }

        private SpringAnimation spring(DynamicAnimation.ViewProperty prop) {
            SpringAnimation a = new SpringAnimation(itemView, prop, 1f);
            a.getSpring().setStiffness(SpringForce.STIFFNESS_MEDIUM).setDampingRatio(0.72f);
            return a;
        }

        void applyStroke(boolean focused) {
            if (focused) {
                stroke.setStroke(Math.round(2f * density), accentColor);
            } else {
                stroke.setStroke(Math.max(1, Math.round(density)), 0x26FFFFFF);
            }
        }

        void animateFocus(boolean focused) {
            float target = focused ? FOCUS_SCALE : 1f;
            springX.animateToFinalPosition(target);
            springY.animateToFinalPosition(target);
            itemView.setZ(focused ? 10f : 0f);
            applyStroke(focused);

            itemView.animate().cancel();
            itemView.animate().rotationY(focused ? tiltFor(itemView) : 0f)
                    .setDuration(focused ? 260 : 160).setInterpolator(EASE).start();

            shine.animate().cancel();
            if (focused && itemView.getWidth() > 0) {
                float w = itemView.getWidth();
                shine.setTranslationX(-w);
                shine.setVisibility(View.VISIBLE);
                shine.animate().translationX(w).setStartDelay(80).setDuration(650)
                        .setInterpolator(EASE)
                        .withEndAction(() -> shine.setVisibility(View.INVISIBLE))
                        .start();
            } else {
                shine.setVisibility(View.INVISIBLE);
            }
        }

        /** Cards away from the centre turn slightly toward the viewer, like a curved cinema screen. */
        private static float tiltFor(View v) {
            int screenW = v.getResources().getDisplayMetrics().widthPixels;
            int[] loc = new int[2];
            v.getLocationOnScreen(loc);
            float offset = (loc[0] + v.getWidth() / 2f - screenW / 2f) / (screenW / 2f);
            offset = Math.max(-1f, Math.min(1f, offset));
            return -offset * MAX_TILT_DEG;
        }
    }
}
