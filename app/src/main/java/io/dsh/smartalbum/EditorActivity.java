package io.dsh.smartalbum;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Non-destructive local photo editor: rotate left/right, mirror horizontally, drag-to-crop and
 * save the result as a new JPEG copy in Pictures/ZhituAlbum. The original is never overwritten.
 */
public class EditorActivity extends Activity {
    public static final String EXTRA_PHOTO_ID = "edit_photo_id";
    private static final int MAX_EDIT_SIDE = 3072;
    private static final int JPEG_QUALITY = 93;

    private CropImageView cropView;
    private ProgressBar progress;
    private TextView saveButton;
    private TextView cancelButton;
    private final List<TextView> toolButtons = new ArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private Bitmap working;
    private PhotoItem item;
    private boolean busy = true;
    private boolean loaded;
    private int generation;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final long photoId = getIntent().getLongExtra(EXTRA_PHOTO_ID, -1L);
        if (photoId <= 0) {
            finish();
            return;
        }
        configureWindow();
        item = AlbumDb.get(this).getPhoto(photoId);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0E1311);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(10), dp(8), dp(14), dp(8));
        cancelButton = text("取消", 14.5f, 0xFF9DD9C2, false);
        cancelButton.setPadding(dp(14), dp(12), dp(14), dp(12));
        cancelButton.setOnClickListener(v -> {
            if (!busy) {
                finish();
            }
        });
        header.addView(cancelButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView title = text("编辑照片", 17f, Color.WHITE, true);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        saveButton = text("保存副本", 13.5f, Color.WHITE, true);
        saveButton.setGravity(Gravity.CENTER);
        saveButton.setPadding(dp(16), dp(9), dp(16), dp(9));
        GradientDrawable saveBg = new GradientDrawable();
        saveBg.setColor(0xFF1F8F73);
        saveBg.setCornerRadius(dp(22));
        saveButton.setBackground(saveBg);
        saveButton.setOnClickListener(v -> saveCopy());
        header.addView(saveButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout preview = new FrameLayout(this);
        preview.setBackgroundColor(Color.BLACK);
        cropView = new CropImageView(this);
        preview.addView(cropView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        progress = new ProgressBar(this);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(0xFF8DDBBD));
        FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(dp(44), dp(44));
        progressParams.gravity = Gravity.CENTER;
        preview.addView(progress, progressParams);
        root.addView(preview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView hint = text("拖动四角裁剪 · 拖动框内移动 · 编辑结果另存为新副本", 12f, 0xCCFFFFFF, false);
        hint.setGravity(Gravity.CENTER);
        hint.setBackgroundColor(0xFF151D19);
        hint.setPadding(dp(12), dp(9), dp(12), dp(9));
        root.addView(hint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.CENTER);
        tools.setBackgroundColor(0xFF151D19);
        tools.setPadding(dp(8), dp(2), dp(8), dp(10));
        addTool(tools, "左转 90°", () -> transform(-90, false));
        addTool(tools, "右转 90°", () -> transform(90, false));
        addTool(tools, "水平镜像", () -> transform(0, true));
        addTool(tools, "重置裁剪", () -> {
            if (!busy) {
                cropView.resetCrop();
            }
        });
        root.addView(tools, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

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
        setToolsEnabled(false);
        loadBitmap(photoId);
    }

    private void addTool(LinearLayout parent, String label, Runnable action) {
        TextView button = text(label, 13.5f, 0xFFE8F1EC, true);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(4), dp(14), dp(4), dp(14));
        button.setClickable(true);
        button.setFocusable(true);
        button.setOnClickListener(v -> {
            if (!busy) {
                action.run();
            }
        });
        toolButtons.add(button);
        parent.addView(button, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    private void setToolsEnabled(boolean enabled) {
        for (TextView b : toolButtons) {
            b.setEnabled(enabled);
            b.setAlpha(enabled ? 1f : 0.38f);
        }
        saveButton.setEnabled(enabled);
        saveButton.setAlpha(enabled ? 1f : 0.45f);
        cancelButton.setEnabled(enabled);
        cancelButton.setAlpha(enabled ? 1f : 0.45f);
    }

    private void loadBitmap(long photoId) {
        final int myGeneration = ++generation;
        executor.execute(() -> {
            Bitmap bitmap = null;
            Throwable error = null;
            try {
                Uri uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, photoId);
                ImageDecoder.Source source = ImageDecoder.createSource(getContentResolver(), uri);
                bitmap = ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
                    int width = info.getSize().getWidth();
                    int height = info.getSize().getHeight();
                    int max = Math.max(width, height);
                    if (max > MAX_EDIT_SIDE) {
                        float scale = MAX_EDIT_SIDE / (float) max;
                        decoder.setTargetSize(Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)));
                    }
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    decoder.setMemorySizePolicy(ImageDecoder.MEMORY_POLICY_LOW_RAM);
                });
            } catch (Throwable t) {
                error = t;
            }
            final Bitmap loadedBitmap = bitmap;
            final Throwable failure = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || myGeneration != generation) {
                    if (loadedBitmap != null) {
                        loadedBitmap.recycle();
                    }
                    return;
                }
                progress.setVisibility(View.GONE);
                if (loadedBitmap != null) {
                    working = loadedBitmap;
                    cropView.setBitmap(loadedBitmap);
                    busy = false;
                    loaded = true;
                    setToolsEnabled(true);
                } else {
                    Toast.makeText(this, "无法载入照片进行编辑" + (failure != null ? "：" + failure.getClass().getSimpleName() : ""),
                            Toast.LENGTH_LONG).show();
                    finish();
                }
            });
        });
    }

    private void transform(int degrees, boolean mirror) {
        if (busy || !loaded || working == null) {
            return;
        }
        final Bitmap source = working;
        busy = true;
        setToolsEnabled(false);
        executor.execute(() -> {
            Bitmap out = null;
            Throwable error = null;
            try {
                Matrix matrix = new Matrix();
                if (mirror) {
                    matrix.setScale(-1f, 1f);
                }
                if (degrees != 0) {
                    matrix.postRotate(degrees);
                }
                out = Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), matrix, true);
            } catch (Throwable t) {
                error = t;
            }
            final Bitmap result = out;
            final Throwable failure = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    if (result != null && result != source) {
                        result.recycle();
                    }
                    return;
                }
                busy = false;
                if (result != null) {
                    working = result;
                    cropView.setBitmap(result);
                    if (source != result && !source.isRecycled()) {
                        source.recycle();
                    }
                } else {
                    Toast.makeText(this, "操作失败" + (failure != null ? "：" + failure.getClass().getSimpleName() : ""),
                            Toast.LENGTH_SHORT).show();
                }
                setToolsEnabled(true);
            });
        });
    }

    private void saveCopy() {
        if (busy || !loaded || working == null) {
            return;
        }
        final Bitmap source = working;
        final float[] crop = cropView.getCropRect();
        busy = true;
        setToolsEnabled(false);
        executor.execute(() -> {
            Bitmap output = null;
            Uri inserted = null;
            Throwable error = null;
            try {
                int[] px = EditGeometry.cropPixels(source.getWidth(), source.getHeight(), crop);
                int width = px[2] - px[0];
                int height = px[3] - px[1];
                if (width <= 0 || height <= 0) {
                    throw new IOException("裁剪区域为空");
                }
                boolean full = px[0] == 0 && px[1] == 0 && px[2] == source.getWidth() && px[3] == source.getHeight();
                output = full ? source : Bitmap.createBitmap(source, px[0], px[1], width, height);
                inserted = writeEditedCopy(output);
            } catch (Throwable t) {
                error = t;
            } finally {
                if (output != null && output != source && !output.isRecycled()) {
                    output.recycle();
                }
            }
            final Uri savedUri = inserted;
            final Throwable failure = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (savedUri != null) {
                    Toast.makeText(this, "已保存编辑副本到相册 · Pictures/ZhituAlbum（原图未改动）", Toast.LENGTH_LONG).show();
                    Intent result = new Intent();
                    result.setData(savedUri);
                    setResult(RESULT_OK, result);
                    finish();
                } else {
                    busy = false;
                    setToolsEnabled(true);
                    String reason = failure == null ? "未知错误" : failure.getClass().getSimpleName();
                    Toast.makeText(this, "保存失败：" + reason + "，原图未被修改", Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private Uri writeEditedCopy(Bitmap output) throws IOException {
        ContentResolver resolver = getContentResolver();
        String original = item != null && !TextUtils.isEmpty(item.name) ? item.name : "photo";
        int dot = original.lastIndexOf('.');
        if (dot > 0) {
            original = original.substring(0, dot);
        }
        original = original.replaceAll("[\\\\/:*?\"<>|\\r\\n]+", "_");
        if (original.length() > 48) {
            original = original.substring(0, 48);
        }
        if (original.isEmpty()) {
            original = "photo";
        }
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date());
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, original + "_edited_" + stamp + ".jpg");
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/ZhituAlbum");
        values.put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis());
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            throw new IOException("无法创建相册条目");
        }
        boolean success = false;
        try {
            OutputStream stream = resolver.openOutputStream(uri, "w");
            if (stream == null) {
                throw new IOException("无法打开输出流");
            }
            try {
                if (!output.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)) {
                    throw new IOException("JPEG 编码失败");
                }
                stream.flush();
            } finally {
                stream.close();
            }
            ContentValues finished = new ContentValues();
            finished.put(MediaStore.Images.Media.IS_PENDING, 0);
            resolver.update(uri, finished, null, null);
            success = true;
            return uri;
        } finally {
            if (!success) {
                try {
                    resolver.delete(uri, null, null);
                } catch (RuntimeException ignored) {
                }
            }
        }
    }

    private TextView text(String value, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (bold) {
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        return t;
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

    @Override
    public void onBackPressed() {
        if (!busy) {
            super.onBackPressed();
        }
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        generation++;
        executor.shutdownNow();
        if (!busy && working != null && !working.isRecycled()) {
            working.recycle();
        }
        working = null;
        super.onDestroy();
    }
}
