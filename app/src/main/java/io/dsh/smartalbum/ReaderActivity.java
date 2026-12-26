package io.dsh.smartalbum;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shows all photos containing one anonymous on-device face cluster. The title is only a running
 * number sorted by frequency (人物 01, 人物 02...) — no real-world identity is guessed.
 */
public class ReaderActivity extends Activity {
    public static final String EXTRA_CLUSTER_ID = "cluster_id";
    public static final String EXTRA_RANK = "rank";
    private static final int COLOR_INK = 0xFF15251F;
    private static final int COLOR_MUTED = 0xFF65786F;
    private static final int COLOR_ACCENT = 0xFF146C5B;
    private static final int COLOR_ACCENT_SOFT = 0xFFE3F2EC;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private PhotoAdapter adapter;
    private ImageView avatar;
    private TextView subtitle;
    private long clusterId;
    private int loadGeneration;
    private boolean reloadOnNextResume;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        clusterId = getIntent().getLongExtra(EXTRA_CLUSTER_ID, -1L);
        int rank = getIntent().getIntExtra(EXTRA_RANK, 1);
        if (clusterId <= 0) {
            finish();
            return;
        }
        configureWindow();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF4F7F4);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(10), dp(8), dp(16), dp(8));
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back_dark);
        back.setPadding(dp(10), dp(10), dp(10), dp(10));
        back.setContentDescription("返回");
        back.setOnClickListener(v -> finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView toolbarTitle = new TextView(this);
        toolbarTitle.setText("人物相册");
        toolbarTitle.setTextColor(COLOR_INK);
        toolbarTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        toolbarTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        toolbar.addView(toolbarTitle);
        root.addView(toolbar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout profile = new LinearLayout(this);
        profile.setOrientation(LinearLayout.HORIZONTAL);
        profile.setGravity(Gravity.CENTER_VERTICAL);
        profile.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable profileBg = new GradientDrawable();
        profileBg.setColor(0xFFFFFFFF);
        profileBg.setCornerRadius(dp(26));
        profile.setBackground(profileBg);
        profile.setElevation(dp(1));

        avatar = new ImageView(this);
        GradientDrawable oval = new GradientDrawable();
        oval.setShape(GradientDrawable.OVAL);
        oval.setColor(COLOR_ACCENT_SOFT);
        avatar.setBackground(oval);
        avatar.setClipToOutline(true);
        avatar.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        profile.addView(avatar, new LinearLayout.LayoutParams(dp(86), dp(86)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textsParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsParams.leftMargin = dp(16);
        TextView name = new TextView(this);
        name.setText(String.format(Locale.CHINA, "人物 %02d", rank));
        name.setTextColor(COLOR_INK);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(name);
        subtitle = new TextView(this);
        subtitle.setText("正在读取照片…");
        subtitle.setTextColor(COLOR_ACCENT);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        subtitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subParams.topMargin = dp(6);
        texts.addView(subtitle, subParams);
        profile.addView(texts, textsParams);

        LinearLayout.LayoutParams profileParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        profileParams.setMargins(dp(18), dp(6), dp(18), 0);
        root.addView(profile, profileParams);

        TextView note = new TextView(this);
        note.setText("按人脸相似度自动聚合的匿名分组，仅在本机计算，不代表真实身份。");
        note.setTextColor(COLOR_MUTED);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        note.setLineSpacing(dp(2), 1.06f);
        note.setPadding(dp(22), dp(12), dp(22), dp(8));
        root.addView(note);

        RecyclerView grid = new RecyclerView(this);
        grid.setLayoutManager(new GridLayoutManager(this, 3));
        grid.setPadding(dp(11), dp(4), dp(11), dp(16));
        grid.setClipToPadding(false);
        grid.setHasFixedSize(true);
        adapter = new PhotoAdapter(this, (item, position) -> {
            Intent open = new Intent(this, ViewerActivity.class);
            open.putExtra(ViewerActivity.EXTRA_PHOTO_ID, item.id);
            List<PhotoItem> scope = adapter.getItems();
            long[] ids = new long[scope.size()];
            for (int i = 0; i < ids.length; i++) {
                ids[i] = scope.get(i).id;
            }
            open.putExtra(ViewerActivity.EXTRA_PHOTO_IDS, ids);
            startActivity(open);
        });
        grid.setAdapter(adapter);
        LinearLayout.LayoutParams gridParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(grid, gridParams);

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            int bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                top = bars.top;
                bottom = bars.bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(0, top, 0, bottom);
            return insets;
        });
        setContentView(root);
        root.requestApplyInsets();

        loadClusterPhotos();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (reloadOnNextResume) {
            loadClusterPhotos();
        }
        reloadOnNextResume = true;
    }

    private void loadClusterPhotos() {
        final int generation = ++loadGeneration;
        final long groupId = clusterId;
        executor.execute(() -> {
            AlbumDb db = AlbumDb.get(this);
            final List<PhotoItem> photos = db.getPhotosForCluster(groupId);
            String coverThumb = "";
            for (PersonCluster c : db.getPersonClusters(1)) {
                if (c.id == groupId) {
                    coverThumb = c.coverThumb;
                    break;
                }
            }
            final String cover = coverThumb;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || generation != loadGeneration) {
                    return;
                }
                if (photos.isEmpty() && adapter.getItemCount() > 0) {
                    // Every photo in this anonymous group was deleted.
                    finish();
                    return;
                }
                subtitle.setText("同一张脸的相似照片 · " + photos.size() + " 张");
                adapter.submit(photos);
                ThumbnailLoader.get(this).loadFace(avatar, cover);
            });
        });
    }

    @SuppressWarnings("deprecation")
    private void configureWindow() {
        Window window = getWindow();
        window.setStatusBarColor(android.graphics.Color.TRANSPARENT);
        window.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
        }
        window.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
