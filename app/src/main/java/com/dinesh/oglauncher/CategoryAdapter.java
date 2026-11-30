package com.dinesh.oglauncher;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/**
 * Left glass category sidebar adapter for the APPS tab.
 */
public class CategoryAdapter extends RecyclerView.Adapter<CategoryAdapter.CatVH> {

    public static class CategoryItem {
        public final String id;
        public final String title;
        public int count;

        public CategoryItem(String id, String title, int count) {
            this.id = id;
            this.title = title;
            this.count = count;
        }
    }

    public interface Listener {
        void onCategorySelected(int position, CategoryItem item);
    }

    private final List<CategoryItem> items;
    private final Listener listener;
    private int selectedPos = 0;

    public CategoryAdapter(@NonNull List<CategoryItem> items, @NonNull Listener listener) {
        this.items = items;
        this.listener = listener;
    }

    public void setSelected(int pos) {
        int prev = selectedPos;
        selectedPos = pos;
        notifyItemChanged(prev);
        notifyItemChanged(selectedPos);
    }

    @NonNull
    @Override
    public CatVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_category, parent, false);
        return new CatVH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull CatVH holder, int position) {
        CategoryItem item = items.get(position);
        holder.title.setText(item.title);
        holder.count.setText(String.valueOf(item.count));
        holder.itemView.setSelected(position == selectedPos);

        holder.itemView.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                setSelected(pos);
                listener.onCategorySelected(pos, items.get(pos));
            }
        });
        holder.itemView.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                int pos = holder.getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION && pos != selectedPos) {
                    setSelected(pos);
                    listener.onCategorySelected(pos, items.get(pos));
                }
            }
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class CatVH extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView count;

        CatVH(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.cat_title);
            count = itemView.findViewById(R.id.cat_count);
        }
    }
}
