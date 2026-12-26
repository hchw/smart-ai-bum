package io.dsh.smartalbum;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Search-result cards: thumbnail, highlighted matching text snippet and recognition tags.
 */
public class SearchAdapter extends RecyclerView.Adapter<SearchAdapter.Holder> {
    private static final int COLOR_INK = 0xFF15251F;
    private static final int COLOR_MUTED = 0xFF65786F;
    private static final int COLOR_ACCENT = 0xFF146C5B;
    private static final int COLOR_ACCENT_SOFT = 0xFFE3F2EC;

    private final Context context;
    private final PhotoAdapter.OnPhotoClick click;
    private List<PhotoItem> items = new ArrayList<>();
    private List<String> tokens = new ArrayList<>();
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy/M/d", Locale.CHINA);

    public SearchAdapter(Context context, PhotoAdapter.OnPhotoClick click) {
        this.context = context;
        this.click = click;
        setHasStableIds(true);
    }

    public void submit(List<PhotoItem> newItems, String rawQuery) {
        items = newItems == null ? new ArrayList<>() : new ArrayList<>(newItems);
        tokens = normalizeTokens(rawQuery);
        notifyDataSetChanged();
    }

    public List<PhotoItem> getItems() {
        return items;
    }

    public static List<String> normalizeTokens(String query) {
        List<String> result = new ArrayList<>();
        if (query == null) {
            return result;
        }
        for (String raw : query.trim().split("\\s+")) {
            String token = LabelDictionary.compact(raw);
            if (!token.isEmpty()) {
                result.add(token);
            }
        }
        return result;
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
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(dp(13), dp(12), dp(15), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadius(dp(23));
        root.setBackground(bg);
        root.setElevation(dp(1.2f));
        RecyclerView.LayoutParams rootParams = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rootParams.setMargins(dp(18), dp(1), dp(18), dp(10));
        root.setLayoutParams(rootParams);

        ImageView image = new ImageView(context);
        image.setLayoutParams(new LinearLayout.LayoutParams(dp(88), dp(88)));
        GradientDrawable placeholder = new GradientDrawable();
        placeholder.setColor(0xFFE2EBE6);
        placeholder.setCornerRadius(dp(17));
        image.setBackground(placeholder);
        image.setClipToOutline(true);
        image.setOutlineProvider(ViewOutlineProvider.BACKGROUND);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        columnParams.leftMargin = dp(14);
        column.setLayoutParams(columnParams);

        TextView snippet = new TextView(context);
        snippet.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        snippet.setTextColor(COLOR_INK);
        snippet.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        snippet.setLineSpacing(dp(2.5f), 1.06f);
        snippet.setMaxLines(3);
        snippet.setEllipsize(android.text.TextUtils.TruncateAt.END);
        snippet.setIncludeFontPadding(false);
        column.addView(snippet);

        TextView meta = new TextView(context);
        meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        meta.setTextColor(COLOR_MUTED);
        meta.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        meta.setMaxLines(1);
        meta.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        meta.setIncludeFontPadding(false);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaParams.topMargin = dp(6);
        column.addView(meta, metaParams);

        TextView tags = new TextView(context);
        tags.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tags.setTextColor(COLOR_ACCENT);
        tags.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tags.setPadding(dp(9), dp(4), dp(9), dp(4));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(COLOR_ACCENT_SOFT);
        pill.setCornerRadius(dp(50));
        tags.setBackground(pill);
        tags.setIncludeFontPadding(false);
        tags.setMaxLines(1);
        tags.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tagsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tagsParams.topMargin = dp(7);
        column.addView(tags, tagsParams);

        root.addView(image);
        root.addView(column);
        return new Holder(root, image, snippet, meta, tags);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        PhotoItem item = items.get(position);
        ThumbnailLoader.get(context).loadMedia(holder.image, item.id, 300);
        holder.snippet.setText(buildSnippet(item, tokens));
        String bucket = item.bucket.isEmpty() ? "相册" : item.bucket;
        holder.meta.setText(dateFormat.format(new Date(item.dateTaken)) + " · " + bucket + " · " + item.name);
        if (item.labelsDisplay == null || item.labelsDisplay.isEmpty()) {
            holder.tags.setVisibility(View.GONE);
        } else {
            holder.tags.setVisibility(View.VISIBLE);
            String display = item.labelsDisplay;
            if (display.length() > 26) {
                display = display.substring(0, 26) + "…";
            }
            holder.tags.setText("画面识别 · " + display);
        }
        holder.itemView.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION && click != null) {
                click.onClick(items.get(pos), pos);
            }
        });
    }

    private static CharSequence buildSnippet(PhotoItem item, List<String> tokens) {
        String text = null;
        boolean matchedOcr = false;
        if (item.ocrText != null && !item.ocrText.isEmpty()) {
            String[] lines = item.ocrText.split("\\r?\\n");
            for (String line : lines) {
                String compact = LabelDictionary.compact(line);
                if (compact.isEmpty()) {
                    continue;
                }
                for (String token : tokens) {
                    if (compact.contains(token)) {
                        text = line.replaceAll("\\s+", " ").trim();
                        matchedOcr = true;
                        break;
                    }
                }
                if (matchedOcr) {
                    break;
                }
            }
        }
        if (!matchedOcr) {
            String labelSearch = LabelDictionary.compact(item.labelsEn + " " + item.labelsZh);
            boolean labelMatch = false;
            for (String token : tokens) {
                if (labelSearch.contains(token)) {
                    labelMatch = true;
                    break;
                }
            }
            if (labelMatch && item.labelsDisplay != null && !item.labelsDisplay.isEmpty()) {
                text = "画面识别：" + item.labelsDisplay;
            }
        }
        if (text == null) {
            String nameCompact = LabelDictionary.compact(item.name);
            String bucketCompact = LabelDictionary.compact(item.bucket);
            for (String token : tokens) {
                if (nameCompact.contains(token) || bucketCompact.contains(token)) {
                    text = (item.bucket.isEmpty() ? "" : item.bucket + " · ") + item.name;
                    break;
                }
            }
        }
        if (text == null || text.isEmpty()) {
            if (item.ocrText != null && !item.ocrText.isEmpty()) {
                text = item.ocrText.replaceAll("\\s+", " ").trim();
            } else if (item.labelsDisplay != null && !item.labelsDisplay.isEmpty()) {
                text = "画面识别：" + item.labelsDisplay;
            } else {
                text = item.name;
            }
        }
        if (text.length() > 116) {
            text = cropAround(text, tokens, 116);
        }
        return highlight(text, tokens);
    }

    /** Crop a long OCR line around the first token match, keeping a readable window. */
    private static String cropAround(String original, List<String> tokens, int maxChars) {
        String compact = LabelDictionary.compact(original); // same length mapping helper below
        int[] map = originalIndexMap(original);
        int compactPos = -1;
        for (String token : tokens) {
            int idx = compact.indexOf(token);
            if (idx >= 0 && (compactPos < 0 || idx < compactPos)) {
                compactPos = idx;
            }
        }
        if (compactPos < 0 || map.length == 0) {
            return original.substring(0, maxChars - 1) + "…";
        }
        int originalPos = map[Math.min(compactPos, map.length - 1)];
        int start = Math.max(0, originalPos - maxChars / 3);
        int end = Math.min(original.length(), start + maxChars);
        start = Math.max(0, end - maxChars);
        return (start > 0 ? "…" : "") + original.substring(start, end) + (end < original.length() ? "…" : "");
    }

    private static int[] originalIndexMap(String original) {
        int count = 0;
        int[] temp = new int[original.length()];
        for (int i = 0; i < original.length(); i++) {
            char c = original.charAt(i);
            if (!Character.isWhitespace(c) && c != '\u00A0' && c != '\u200B') {
                temp[count++] = i;
            }
        }
        int[] map = new int[count];
        System.arraycopy(temp, 0, map, 0, count);
        return map;
    }

    private static CharSequence highlight(String text, List<String> tokens) {
        SpannableString span = new SpannableString(text);
        String compact = LabelDictionary.compact(text);
        int[] map = originalIndexMap(text);
        if (compact.length() != map.length) {
            return span;
        }
        for (String token : tokens) {
            if (token.isEmpty()) {
                continue;
            }
            int from = 0;
            while (from <= compact.length() - token.length()) {
                int idx = compact.indexOf(token, from);
                if (idx < 0) {
                    break;
                }
                int start = map[idx];
                int end = map[idx + token.length() - 1] + 1;
                span.setSpan(new ForegroundColorSpan(COLOR_ACCENT), start, end,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                span.setSpan(new StyleSpan(Typeface.BOLD), start, end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                from = idx + Math.max(1, token.length());
            }
        }
        return span;
    }

    private int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static class Holder extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView snippet;
        final TextView meta;
        final TextView tags;

        Holder(View itemView, ImageView image, TextView snippet, TextView meta, TextView tags) {
            super(itemView);
            this.image = image;
            this.snippet = snippet;
            this.meta = meta;
            this.tags = tags;
        }
    }
}
