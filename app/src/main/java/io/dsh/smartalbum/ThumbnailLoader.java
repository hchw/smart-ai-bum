package io.dsh.smartalbum;

import android.content.ContentUris;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;

import java.io.File;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Bounded memory cache + background thumbnail decoding for the gallery. */
public final class ThumbnailLoader {
    private static volatile ThumbnailLoader instance;

    private final Context appContext;
    private final LruCache<String, Bitmap> cache;
    private final Set<String> loading = Collections.synchronizedSet(new HashSet<>());
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final Handler main = new Handler(Looper.getMainLooper());

    private ThumbnailLoader(Context context) {
        appContext = context.getApplicationContext();
        int maxKb = (int) Math.min(Integer.MAX_VALUE, Runtime.getRuntime().maxMemory() / 1024L / 7L);
        cache = new LruCache<String, Bitmap>(maxKb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getAllocationByteCount() / 1024);
            }
        };
    }

    public static ThumbnailLoader get(Context context) {
        ThumbnailLoader local = instance;
        if (local == null) {
            synchronized (ThumbnailLoader.class) {
                local = instance;
                if (local == null) {
                    local = new ThumbnailLoader(context);
                    instance = local;
                }
            }
        }
        return local;
    }

    public void clearMemory() {
        cache.evictAll();
    }

    /** Loads a MediaStore thumbnail asynchronously into an ImageView. */
    public void loadMedia(ImageView view, long mediaId, int requestedPx) {
        String key = "m:" + mediaId + ":" + requestedPx;
        view.setTag(key);
        Bitmap cached = cache.get(key);
        if (cached != null) {
            view.setScaleType(ImageView.ScaleType.CENTER_CROP);
            view.setImageBitmap(cached);
            return;
        }
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setImageDrawable(null);
        if (!loading.add(key)) {
            return;
        }
        pool.execute(() -> {
            Bitmap bitmap = null;
            try {
                Uri uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, mediaId);
                bitmap = appContext.getContentResolver().loadThumbnail(uri, new Size(requestedPx, requestedPx), null);
                if (bitmap != null) {
                    cache.put(key, bitmap);
                }
            } catch (Throwable ignored) {
                // Missing/unsupported media or revoked permission; keep the placeholder.
            } finally {
                loading.remove(key);
            }
            final Bitmap result = bitmap;
            main.post(() -> {
                if (result != null && key.equals(view.getTag())) {
                    view.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    view.setImageBitmap(result);
                }
            });
        });
    }

    /** Loads one of our tiny aligned face crops from internal app storage. */
    public void loadFace(ImageView view, String fileName) {
        if (fileName == null || fileName.isEmpty()) {
            view.setTag("f:missing");
            view.setImageDrawable(null);
            return;
        }
        String key = "f:" + fileName;
        view.setTag(key);
        Bitmap cached = cache.get(key);
        if (cached != null) {
            view.setScaleType(ImageView.ScaleType.CENTER_CROP);
            view.setImageBitmap(cached);
            return;
        }
        view.setImageDrawable(null);
        if (!loading.add(key)) {
            return;
        }
        pool.execute(() -> {
            Bitmap bitmap = null;
            try {
                File file = new File(new File(appContext.getFilesDir(), "faces"), fileName);
                bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
                if (bitmap != null) {
                    cache.put(key, bitmap);
                }
            } catch (Throwable ignored) {
            } finally {
                loading.remove(key);
            }
            final Bitmap result = bitmap;
            main.post(() -> {
                if (result != null && key.equals(view.getTag())) {
                    view.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    view.setImageBitmap(result);
                }
            });
        });
    }
}
