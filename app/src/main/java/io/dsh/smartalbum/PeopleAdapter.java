package io.dsh.smartalbum;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Anonymous, on-device face clusters sorted by how many different photos contain that face. */
public class PeopleAdapter extends RecyclerView.Adapter<PeopleAdapter.Holder> {
    public interface OnClusterClick {
        void onClick(PersonCluster cluster, int position);
    }

    private static final int COLOR_INK = 0xFF15251F;
    private static final int COLOR_MUTED = 0xFF65786F;
    private static final int COLOR_SOFT = 0xFFDDEFE7;

    private final Context context;
    private final OnClusterClick click;
    private List<PersonCluster> items = new ArrayList<>();

    public PeopleAdapter(Context context, OnClusterClick click) {
        this.context = context;
        this.click = click;
        setHasStableIds(true);
    }

    public void submit(List<PersonCluster> newItems) {
        items = newItems == null ? new ArrayList<>() : new ArrayList<>(newItems);
        notifyDataSetChanged();
    }

    public List<PersonCluster> getItems() {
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
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(6), dp(12), dp(6), dp(12));
        root.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView avatar = new ImageView(context);
        avatar.setLayoutParams(new LinearLayout.LayoutParams(dp(86), dp(86)));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(COLOR_SOFT);
        avatar.setBackground(bg);
        avatar.setClipToOutline(true);
        avatar.setOutlineProvider(ViewOutlineProvider.BACKGROUND);

        TextView name = new TextView(context);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        name.setTextColor(COLOR_INK);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setGravity(Gravity.CENTER);
        name.setIncludeFontPadding(false);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameParams.topMargin = dp(9);

        TextView count = new TextView(context);
        count.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        count.setTextColor(COLOR_MUTED);
        count.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        count.setGravity(Gravity.CENTER);
        count.setIncludeFontPadding(false);
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        countParams.topMargin = dp(4);

        root.addView(avatar);
        root.addView(name, nameParams);
        root.addView(count, countParams);
        return new Holder(root, avatar, name, count);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        PersonCluster cluster = items.get(position);
        holder.name.setText(String.format(Locale.CHINA, "人物 %02d", position + 1));
        holder.count.setText(cluster.photoCount + " 张照片");
        holder.avatar.setContentDescription("人物 " + (position + 1) + "，出现在 " + cluster.photoCount + " 张照片");
        ThumbnailLoader.get(context).loadFace(holder.avatar, cluster.coverThumb);
        holder.itemView.setOnClickListener(v -> {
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
        final ImageView avatar;
        final TextView name;
        final TextView count;

        Holder(LinearLayout itemView, ImageView avatar, TextView name, TextView count) {
            super(itemView);
            this.avatar = avatar;
            this.name = name;
            this.count = count;
        }
    }
}
