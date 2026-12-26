package io.dsh.smartalbum;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/** Dense 3-column photo grid used for all photos and for one person's/face group's photos. */
public class PhotoAdapter extends RecyclerView.Adapter<PhotoAdapter.Holder> {
    public interface OnPhotoClick {
        void onClick(PhotoItem item, int position);
    }

    private final Context context;
    private final OnPhotoClick click;
    private List<PhotoItem> items = new ArrayList<>();

    public PhotoAdapter(Context context, OnPhotoClick click) {
        this.context = context;
        this.click = click;
        setHasStableIds(true);
    }

    public void submit(List<PhotoItem> newItems) {
        items = newItems == null ? new ArrayList<>() : new ArrayList<>(newItems);
        notifyDataSetChanged();
    }

    public List<PhotoItem> getItems() {
        return items;
    }

    @Override
    public long getItemId(int position) {
        return items.get(position).id;
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        SquareImageView image = new SquareImageView(context);
        int gap = dp(2.5f);
        RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(gap, gap, gap, gap);
        image.setLayoutParams(params);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFE1EAE5);
        bg.setCornerRadius(dp(15));
        image.setBackground(bg);
        image.setClipToOutline(true);
        image.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        return new Holder(image);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        PhotoItem item = items.get(position);
        holder.image.setContentDescription(item.name);
        ThumbnailLoader.get(context).loadMedia(holder.image, item.id, 384);
        holder.image.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION && click != null) {
                click.onClick(items.get(pos), pos);
            }
        });
    }

    private int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static class Holder extends RecyclerView.ViewHolder {
        final SquareImageView image;

        Holder(SquareImageView image) {
            super(image);
            this.image = image;
        }
    }
}
