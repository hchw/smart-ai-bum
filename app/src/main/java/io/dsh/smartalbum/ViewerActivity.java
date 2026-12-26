package io.dsh.smartalbum;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentUris;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-screen local photo viewer: swipe left/right within the list the photo was opened from,
 * pinch/double-tap zoom, pan, share, open the non-destructive editor, and delete through Android's
 * system confirmation dialog.
 */
public class ViewerActivity extends Activity {
    public static final String EXTRA_PHOTO_ID = "photo_id";
    /** Ordered list of MediaStore ids defining the swipe scope (all photos/search results/cluster). */
    public static final String EXTRA_PHOTO_IDS = "photo_ids";
    private static final String STATE_PHOTO_IDS = "state_photo_ids";
    private static final String STATE_PHOTO_ID = "state_current_id";
    private static final int REQUEST_DELETE = 4101;
    private static final int REQUEST_EDIT = 4102;
    private static final String TAG = "SmartAlbumViewer";

    private ZoomImageView imageView;
    private ProgressBar progress;
    private TextView titleView;
    private TextView counterView;
    private TextView infoView;
    private final List<View> actionButtons = new ArrayList<>();
    private final ArrayList<Long> photoIds = new ArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private int currentIndex;
    private int generation;
    private PhotoItem currentItem;
    private boolean deleteInFlight;
    private boolean editInFlight;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!resolveScope(savedInstanceState)) {
            finish();
            return;
        }
        configureWindow();
        buildUi();
        final long initialId = getIntent().getLongExtra(EXTRA_PHOTO_ID, -1L);
        if (savedInstanceState != null) {
            long savedId = savedInstanceState.getLong(STATE_PHOTO_ID, -1L);
            int found = photoIds.indexOf(savedId);
            currentIndex = found >= 0 ? found : 0;
        } else {
            int found = photoIds.indexOf(initialId);
            currentIndex = found >= 0 ? found : 0;
        }
        imageView.setOnHorizontalSwipeListener(direction -> {
            if (deleteInFlight || editInFlight) {
                return false;
            }
            int target = currentIndex + direction;
            if (target < 0 || target >= photoIds.size()) {
                return false;
            }
            showPhotoAt(target);
            return true;
        });
        showPhotoAt(currentIndex);
    }

    private boolean resolveScope(Bundle savedInstanceState) {
        long[] restored = savedInstanceState == null ? null : savedInstanceState.getLongArray(STATE_PHOTO_IDS);
        long[] ids = restored != null ? restored : getIntent().getLongArrayExtra(EXTRA_PHOTO_IDS);
        if (ids != null) {
            for (long id : ids) {
                if (id > 0) {
                    photoIds.add(id);
                }
            }
        }
        if (photoIds.isEmpty()) {
            long initial = getIntent().getLongExtra(EXTRA_PHOTO_ID, -1L);
            if (initial > 0) {
                photoIds.add(initial);
            }
        }
        return !photoIds.isEmpty();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        long[] ids = new long[photoIds.size()];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = photoIds.get(i);
        }
        outState.putLongArray(STATE_PHOTO_IDS, ids);
        if (currentIndex >= 0 && currentIndex < photoIds.size()) {
            outState.putLong(STATE_PHOTO_ID, photoIds.get(currentIndex));
        }
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        imageView = new ZoomImageView(this);
        root.addView(imageView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        progress = new ProgressBar(this);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(Color.WHITE));
        FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(dp(44), dp(44));
        progressParams.gravity = Gravity.CENTER;
        root.addView(progress, progressParams);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(0xCC000000);
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setPadding(dp(10), dp(10), dp(10), dp(10));
        GradientDrawable backBg = new GradientDrawable();
        backBg.setColor(0x33000000);
        backBg.setCornerRadius(dp(100));
        back.setBackground(backBg);
        back.setContentDescription("返回");
        back.setOnClickListener(v -> finish());
        topBar.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));

        titleView = new TextView(this);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleParams.leftMargin = dp(10);
        topBar.addView(titleView, titleParams);

        counterView = new TextView(this);
        counterView.setTextColor(Color.WHITE);
        counterView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        counterView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        counterView.setGravity(Gravity.CENTER);
        counterView.setPadding(dp(11), dp(6), dp(11), dp(6));
        GradientDrawable counterBg = new GradientDrawable();
        counterBg.setColor(0x33FFFFFF);
        counterBg.setCornerRadius(dp(30));
        counterView.setBackground(counterBg);
        topBar.addView(counterView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams topParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        topParams.gravity = Gravity.TOP;
        root.addView(topBar, topParams);

        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.VERTICAL);
        bottomBar.setBackgroundColor(0xCC000000);
        infoView = new TextView(this);
        infoView.setTextColor(0xE6FFFFFF);
        infoView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        infoView.setGravity(Gravity.CENTER);
        infoView.setLineSpacing(dp(2), 1.05f);
        infoView.setPadding(dp(16), dp(12), dp(16), dp(7));
        bottomBar.addView(infoView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(dp(10), dp(1), dp(10), dp(5));
        addAction(actions, R.drawable.ic_share_white, "分享", Color.WHITE, v -> shareCurrent());
        addAction(actions, R.drawable.ic_edit_white, "编辑", Color.WHITE, v -> editCurrent());
        addAction(actions, R.drawable.ic_delete_white, "删除", 0xFFFFA3A3, v -> deleteCurrent());
        bottomBar.addView(actions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams bottomParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        bottomParams.gravity = Gravity.BOTTOM;
        root.addView(bottomBar, bottomParams);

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
            topBar.setPadding(dp(8), top + dp(6), dp(12), dp(6));
            bottomBar.setPadding(0, 0, 0, bottom + dp(8));
            return insets;
        });
        setContentView(root);
        root.requestApplyInsets();
    }

    private void addAction(LinearLayout parent, int iconRes, String label, int tint, View.OnClickListener click) {
        LinearLayout button = new LinearLayout(this);
        button.setOrientation(LinearLayout.VERTICAL);
        button.setGravity(Gravity.CENTER);
        button.setPadding(0, dp(8), 0, dp(7));
        button.setClickable(true);
        button.setFocusable(true);
        button.setContentDescription(label);
        TypedValue tv = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true) && tv.resourceId != 0) {
            button.setBackgroundResource(tv.resourceId);
        }
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(tint);
        button.addView(icon, new LinearLayout.LayoutParams(dp(25), dp(25)));
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(tint);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setIncludeFontPadding(false);
        text.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        textParams.topMargin = dp(4);
        button.addView(text, textParams);
        button.setOnClickListener(click);
        actionButtons.add(button);
        parent.addView(button, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    @SuppressWarnings("deprecation")
    private void configureWindow() {
        Window window = getWindow();
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
        }
        window.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void showPhotoAt(int index) {
        if (index < 0 || index >= photoIds.size()) {
            return;
        }
        currentIndex = index;
        long id = photoIds.get(index);
        currentItem = AlbumDb.get(this).getPhoto(id);
        imageView.setSwipeAvailability(index > 0, index + 1 < photoIds.size());
        String name = currentItem != null && !currentItem.name.isEmpty() ? currentItem.name : "照片";
        titleView.setText(name);
        counterView.setText(String.format(Locale.CHINA, "%d / %d", index + 1, photoIds.size()));
        if (currentItem != null) {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.CHINA);
            String dims = currentItem.width > 0 && currentItem.height > 0 ? " · " + currentItem.width + "×" + currentItem.height : "";
            infoView.setText(fmt.format(new Date(currentItem.dateTaken)) + dims + " · 左右滑动切换 · 双指缩放 / 双击放大");
        } else {
            infoView.setText("左右滑动切换 · 双指缩放 / 双击放大");
        }
        boolean available = currentItem != null;
        for (View button : actionButtons) {
            button.setEnabled(available);
            button.setAlpha(available ? 1f : 0.35f);
        }
        loadPhoto(id);
    }

    private void loadPhoto(long id) {
        final int myGeneration = ++generation;
        progress.setVisibility(View.VISIBLE);
        executor.execute(() -> {
            if (myGeneration != generation) {
                return;
            }
            Bitmap bitmap = null;
            Throwable error = null;
            try {
                bitmap = decode(id, 3840);
            } catch (Throwable first) {
                if (myGeneration == generation) {
                    try {
                        bitmap = decode(id, 2048);
                    } catch (Throwable second) {
                        error = second;
                    }
                }
            }
            final Bitmap result = bitmap;
            final Throwable failure = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || myGeneration != generation) {
                    if (result != null && !result.isRecycled()) {
                        result.recycle();
                    }
                    return;
                }
                progress.setVisibility(View.GONE);
                if (result != null) {
                    imageView.setBitmap(result);
                } else {
                    Toast.makeText(this, "无法打开这张照片" + (failure != null ? "：" + failure.getClass().getSimpleName() : ""),
                            Toast.LENGTH_LONG).show();
                    // Leave a reset, fitted previous frame rather than a half-dismissed slide.
                    imageView.prepareForLoad();
                }
            });
        });
    }

    private Bitmap decode(long id, int maxSide) throws IOException {
        Uri uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
        ImageDecoder.Source source = ImageDecoder.createSource(getContentResolver(), uri);
        return ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
            int width = info.getSize().getWidth();
            int height = info.getSize().getHeight();
            int max = Math.max(width, height);
            if (max > maxSide) {
                float scale = maxSide / (float) max;
                decoder.setTargetSize(Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)));
            }
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setMemorySizePolicy(ImageDecoder.MEMORY_POLICY_LOW_RAM);
        });
    }

    private Uri mediaUri(long id) {
        return ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
    }

    private void shareCurrent() {
        if (currentItem == null || currentIndex < 0 || currentIndex >= photoIds.size()) {
            return;
        }
        Uri uri = mediaUri(photoIds.get(currentIndex));
        String mime = currentItem.mime != null && currentItem.mime.startsWith("image/") ? currentItem.mime : "image/*";
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(mime);
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.putExtra(Intent.EXTRA_SUBJECT, currentItem.name);
        send.setClipData(ClipData.newRawUri("照片", uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            Intent chooser = Intent.createChooser(send, "分享照片");
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(chooser);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "没有可用于分享的应用", Toast.LENGTH_SHORT).show();
        }
    }

    private void editCurrent() {
        if (currentItem == null || editInFlight || currentIndex < 0 || currentIndex >= photoIds.size()) {
            return;
        }
        editInFlight = true;
        Intent intent = new Intent(this, EditorActivity.class);
        intent.putExtra(EditorActivity.EXTRA_PHOTO_ID, photoIds.get(currentIndex));
        startActivityForResult(intent, REQUEST_EDIT);
    }

    private void deleteCurrent() {
        if (currentItem == null || deleteInFlight || currentIndex < 0 || currentIndex >= photoIds.size()) {
            return;
        }
        Uri uri = mediaUri(photoIds.get(currentIndex));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                PendingIntent request = MediaStore.createDeleteRequest(getContentResolver(), Collections.singletonList(uri));
                deleteInFlight = true;
                startIntentSenderForResult(request.getIntentSender(), REQUEST_DELETE, null, 0, 0, 0);
            } catch (android.content.IntentSender.SendIntentException | RuntimeException e) {
                deleteInFlight = false;
                Toast.makeText(this, "无法打开系统删除确认，请稍后重试", Toast.LENGTH_SHORT).show();
            }
        } else {
            // Android 10 fallback. The app only holds read access, so MediaStore may require the
            // system photo picker / Settings flow instead. Target device is Android 15.
            try {
                int rows = getContentResolver().delete(uri, null, null);
                if (rows > 0) {
                    onConfirmedDelete();
                } else {
                    Toast.makeText(this, "系统未允许删除这张照片", Toast.LENGTH_SHORT).show();
                }
            } catch (SecurityException e) {
                Toast.makeText(this, "请在系统相册中删除这张照片", Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_DELETE) {
            deleteInFlight = false;
            if (resultCode == RESULT_OK) {
                onConfirmedDelete();
            } else if (!isFinishing() && !isDestroyed()) {
                Toast.makeText(this, "已取消删除", Toast.LENGTH_SHORT).show();
            }
        } else if (requestCode == REQUEST_EDIT) {
            editInFlight = false;
            // The new copy is indexed when MainActivity resumes (or on next app open), so an
            // underlying ReaderActivity's cluster ids stay valid while the viewer is still open.
        }
    }

    private void onConfirmedDelete() {
        if (currentIndex < 0 || currentIndex >= photoIds.size()) {
            return;
        }
        long removedId = photoIds.get(currentIndex);
        try {
            AlbumDb.get(this).removePhotosFromIndex(Collections.singletonList(removedId));
        } catch (RuntimeException e) {
            Toast.makeText(this, "照片已删除，但本地索引更新失败，重开应用会自动修复", Toast.LENGTH_LONG).show();
        }
        photoIds.remove(currentIndex);
        currentItem = null;
        if (photoIds.isEmpty()) {
            Toast.makeText(this, "已删除照片，列表已空", Toast.LENGTH_SHORT).show();
            setResult(RESULT_OK);
            finish();
            return;
        }
        if (currentIndex >= photoIds.size()) {
            currentIndex = photoIds.size() - 1;
        }
        showPhotoAt(currentIndex);
        Toast.makeText(this, "已删除 · 当前列表还有 " + photoIds.size() + " 张", Toast.LENGTH_SHORT).show();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        generation++;
        executor.shutdownNow();
        super.onDestroy();
    }
}
