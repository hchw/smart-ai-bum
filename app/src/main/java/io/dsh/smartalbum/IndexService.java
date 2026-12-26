package io.dsh.smartalbum;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.Rect;
import android.net.Uri;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;

import androidx.annotation.NonNull;

import com.google.android.gms.tasks.Tasks;
import com.google.android.gms.tasks.Task;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import com.google.mlkit.vision.label.ImageLabel;
import com.google.mlkit.vision.label.ImageLabeler;
import com.google.mlkit.vision.label.ImageLabeling;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Foreground, single-threaded on-device indexing pipeline. Each photo is decoded once and analyzed
 * for Chinese/English text, content labels and similar-face embeddings. Fully offline.
 */
public class IndexService extends Service {
    public static final String TAG = "SmartAlbumIndex";
    private static final String CHANNEL_ID = "index_progress";
    private static final int NOTIFICATION_ID = 5101;
    private static final int MAX_WORKING_SIDE = 2560;
    /** Tiny detections are usually occluded/avatar-like faces and give unreliable embeddings. */
    private static final float MIN_FACE_WIDTH_PX = 150f;
    private static final int WORKER_THREADS = 5;

    private ExecutorService executor;
    private volatile boolean stopRequested;
    private boolean taskActive;
    private PowerManager.WakeLock wakeLock;
    private File facesDir;
    private long lastNotificationAt;
    private int lastNotificationProgress = -1;

    @Override
    public void onCreate() {
        super.onCreate();
        executor = Executors.newSingleThreadExecutor(r -> new Thread(r, "smart-album-indexer"));
        facesDir = new File(getFilesDir(), "faces");
        if (!facesDir.exists()) {
            facesDir.mkdirs();
        }
        createChannel();
        IndexStatus.running = false;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIFICATION_ID, buildNotification("准备离线索引…", 0, 0));
        if (!taskActive) {
            taskActive = true;
            stopRequested = false;
            IndexStatus.running = true;
            IndexStatus.completed = false;
            executor.execute(this::runIndex);
        }
        return START_STICKY;
    }

    private void runIndex() {
        ExecutorService workerPool = null;
        boolean completedNormally = false;
        try {
            IndexStatus.stage = "正在扫描相册…";
            notifyProgress(true);
            List<AlbumDb.PhotoMeta> metas = scanMediaStore();
            AlbumDb db = AlbumDb.get(this);
            AlbumDb.ScanChange change = db.syncMetadata(metas);
            Log.i(TAG, "Scan: total=" + metas.size() + " added=" + change.added + " changed=" + change.changed + " removed=" + change.removed);
            IndexStatus.total = metas.size();
            AlbumDb.IndexCounts counts = db.getCounts();
            IndexStatus.processed = counts.done + counts.failed;
            IndexStatus.faces = counts.faces;
            notifyProgress(true);

            if (db.needsLabelRemap()) {
                IndexStatus.stage = "正在整理画面标签词典…";
                notifyProgress(true);
                db.remapStoredLabels();
            }

            int pendingCount = db.getPendingPhotoCount();
            boolean algorithmUpgrade = db.getClusterAlgorithmVersion() < FaceClusterer.ALGORITHM_VERSION;
            if (pendingCount == 0 && (db.needsRecluster() || algorithmUpgrade)) {
                IndexStatus.stage = "正在重新整理人物分组…";
                notifyProgress(true);
                long t0 = SystemClock.elapsedRealtime();
                FaceClusterer.reclusterAll(db);
                cleanupOrphanFaceThumbs(db);
                counts = db.getCounts();
                IndexStatus.faces = counts.faces;
                Log.i(TAG, "Recluster finished in " + (SystemClock.elapsedRealtime() - t0) + " ms");
            }

            if (pendingCount == 0) {
                IndexStatus.stage = "索引已就绪";
                completedNormally = true;
                return;
            }

            IndexStatus.stage = "正在加载本地 AI 模型…";
            notifyProgress(true);
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartAlbum:offlineIndex");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire(6 * 60 * 60 * 1000L);
            }

            FaceClusterer clusterer = new FaceClusterer(db);
            final ConcurrentLinkedQueue<Long> queue = new ConcurrentLinkedQueue<>(db.getPendingPhotoIds(Integer.MAX_VALUE));
            final AtomicInteger progress = new AtomicInteger(counts.done + counts.failed);
            final int workerCount = Math.min(WORKER_THREADS, Math.max(1, queue.size()));
            workerPool = Executors.newFixedThreadPool(workerCount);
            final FaceClusterer sharedClusterer = clusterer;
            final List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < workerCount; i++) {
                final int workerId = i + 1;
                futures.add(workerPool.submit(() -> runWorker(workerId, db, queue, progress, sharedClusterer)));
            }
            Log.i(TAG, "Starting " + workerCount + " local AI workers for " + queue.size() + " pending photos");
            IndexStatus.stage = "正在离线识别文字、场景与人物…";
            notifyProgress(true);
            for (Future<?> future : futures) {
                try {
                    future.get();
                } catch (Exception e) {
                    Log.e(TAG, "Index worker ended with an error", e);
                }
            }
            workerPool.shutdown();
            if (stopRequested) {
                IndexStatus.stage = "已暂停，重新打开应用可继续";
            } else {
                IndexStatus.stage = "正在整理相似人脸分组…";
                notifyProgress(true);
                long tCluster = SystemClock.elapsedRealtime();
                FaceClusterer.reclusterAll(db);
                cleanupOrphanFaceThumbs(db);
                Log.i(TAG, "Final quality-aware recluster finished in "
                        + (SystemClock.elapsedRealtime() - tCluster) + " ms");
                counts = db.getCounts();
                IndexStatus.processed = counts.done + counts.failed;
                IndexStatus.total = counts.total;
                IndexStatus.faces = counts.faces;
                completedNormally = true;
                IndexStatus.stage = "索引已就绪";
                notifyProgress(true);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Indexing stopped unexpectedly", t);
            IndexStatus.stage = "索引暂时中断：" + t.getClass().getSimpleName();
        } finally {
            if (workerPool != null) {
                workerPool.shutdownNow();
            }
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
            IndexStatus.running = false;
            IndexStatus.completed = completedNormally;
            taskActive = false;
            try {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } catch (RuntimeException ignored) { }
            stopSelf();
        }
    }

    private void cleanupOrphanFaceThumbs(AlbumDb db) {
        try {
            java.util.Set<String> keep = db.getClusteredFaceThumbs();
            File[] files = facesDir.listFiles();
            if (files == null) {
                return;
            }
            int removed = 0;
            for (File file : files) {
                if (file.isFile() && file.getName().startsWith("f_") && !keep.contains(file.getName())) {
                    if (file.delete()) {
                        removed++;
                    }
                }
            }
            if (removed > 0) {
                Log.i(TAG, "Cleaned " + removed + " unused face thumbnails");
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Face thumbnail cleanup failed", e);
        }
    }

    /** One independent detector stack; ML Kit tasks and the tiny TFLite model run in parallel. */
    private void runWorker(int workerId, AlbumDb db, ConcurrentLinkedQueue<Long> queue,
                           AtomicInteger progress, FaceClusterer clusterer) {
        TextRecognizer ocr = null;
        ImageLabeler labeler = null;
        FaceDetector faceDetector = null;
        FaceEmbedder embedder = null;
        try {
            long tLoad = SystemClock.elapsedRealtime();
            embedder = new FaceEmbedder(this);
            ocr = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
            labeler = ImageLabeling.getClient(new ImageLabelerOptions.Builder()
                    .setConfidenceThreshold(0.55f)
                    .build());
            faceDetector = FaceDetection.getClient(new FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                    .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
                    .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                    .setMinFaceSize(0.04f)
                    .build());
            Log.i(TAG, "Worker " + workerId + " models loaded in " + (SystemClock.elapsedRealtime() - tLoad) + " ms");
            while (!stopRequested) {
                Long next = queue.poll();
                if (next == null) {
                    break;
                }
                long id = next;
                long t0 = SystemClock.elapsedRealtime();
                boolean ok = processPhoto(id, db, ocr, labeler, faceDetector, embedder, clusterer);
                int completed = progress.incrementAndGet();
                IndexStatus.processed = completed;
                Log.d(TAG, "photo " + id + " " + (ok ? "done" : "failed") + " in "
                        + (SystemClock.elapsedRealtime() - t0) + " ms; progress "
                        + completed + "/" + IndexStatus.total + " worker=" + workerId);
                notifyProgress(false);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Worker " + workerId + " failed", t);
        } finally {
            if (ocr != null) {
                try { ocr.close(); } catch (RuntimeException ignored) { }
            }
            if (labeler != null) {
                try { labeler.close(); } catch (RuntimeException ignored) { }
            }
            if (faceDetector != null) {
                try { faceDetector.close(); } catch (RuntimeException ignored) { }
            }
            if (embedder != null) {
                embedder.close();
            }
        }
    }

    private List<AlbumDb.PhotoMeta> scanMediaStore() {
        List<AlbumDb.PhotoMeta> result = new ArrayList<>();
        ContentResolver resolver = getContentResolver();
        Uri uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        String[] projection = {
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Images.Media.RELATIVE_PATH,
                MediaStore.Images.Media.DATE_TAKEN,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.WIDTH,
                MediaStore.Images.Media.HEIGHT,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.MIME_TYPE
        };
        String selection = MediaStore.Images.Media.IS_PENDING + "=0";
        try (Cursor c = resolver.query(uri, projection, selection, null,
                MediaStore.Images.Media.DATE_ADDED + " DESC")) {
            if (c == null) {
                return result;
            }
            int iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID);
            int iName = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME);
            int iBucket = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME);
            int iRel = c.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH);
            int iTaken = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN);
            int iAdded = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED);
            int iW = c.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH);
            int iH = c.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT);
            int iSize = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE);
            int iMime = c.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE);
            while (c.moveToNext()) {
                AlbumDb.PhotoMeta m = new AlbumDb.PhotoMeta();
                m.id = c.getLong(iId);
                m.name = c.getString(iName);
                m.bucket = c.getString(iBucket);
                m.relPath = c.getString(iRel);
                m.dateAdded = c.getLong(iAdded) * 1000L;
                long taken = c.isNull(iTaken) ? 0L : c.getLong(iTaken);
                if (taken > 0 && taken < 100000000000L) {
                    taken *= 1000L;
                }
                m.dateTaken = taken > 0 ? taken : m.dateAdded;
                m.width = c.getInt(iW);
                m.height = c.getInt(iH);
                m.size = c.getLong(iSize);
                m.mime = c.getString(iMime);
                if (m.mime != null && m.mime.startsWith("image/")) {
                    result.add(m);
                }
            }
        }
        return result;
    }

    private boolean processPhoto(long id, AlbumDb db, TextRecognizer ocr, ImageLabeler labeler,
                                 FaceDetector faceDetector, FaceEmbedder embedder, FaceClusterer clusterer) {
        Uri uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
        Bitmap bitmap = null;
        try {
            bitmap = decodeWorking(uri);
            if (bitmap == null) {
                db.markPhotoFailed(id, "decode returned null");
                return false;
            }
            InputImage input = InputImage.fromBitmap(bitmap, 0);

            // Launch the three independent detectors before awaiting any of them. They run on
            // ML Kit's worker threads and can overlap while sharing the same read-only bitmap.
            Task<Text> ocrTask = null;
            Task<List<ImageLabel>> labelTask = null;
            Task<List<Face>> faceTask = null;
            try {
                ocrTask = ocr.process(input);
            } catch (Throwable e) {
                Log.w(TAG, "OCR submission failed for " + id + ": " + e.getClass().getSimpleName());
            }
            try {
                labelTask = labeler.process(input);
            } catch (Throwable e) {
                Log.w(TAG, "Label submission failed for " + id + ": " + e.getClass().getSimpleName());
            }
            try {
                faceTask = faceDetector.process(input);
            } catch (Throwable e) {
                Log.w(TAG, "Face submission failed for " + id + ": " + e.getClass().getSimpleName());
            }

            String ocrRaw = "";
            try {
                if (ocrTask != null) {
                    Text text = Tasks.await(ocrTask, 45, TimeUnit.SECONDS);
                    ocrRaw = text.getText() == null ? "" : text.getText().trim();
                    if (ocrRaw.length() > 60000) {
                        ocrRaw = ocrRaw.substring(0, 60000);
                    }
                }
            } catch (Throwable e) {
                Log.w(TAG, "OCR failed for " + id + ": " + e.getClass().getSimpleName());
            }

            LabelDictionary.LabelResult labels = new LabelDictionary.LabelResult("", "", "");
            try {
                List<String> names = new ArrayList<>();
                if (labelTask != null) {
                    List<ImageLabel> rawLabels = Tasks.await(labelTask, 30, TimeUnit.SECONDS);
                    for (ImageLabel l : rawLabels) {
                        if (l.getConfidence() >= 0.60f) {
                            names.add(l.getText());
                        }
                        if (names.size() >= 8) {
                            break;
                        }
                    }
                }
                labels = LabelDictionary.describe(names);
            } catch (Throwable e) {
                Log.w(TAG, "Labeling failed for " + id + ": " + e.getClass().getSimpleName());
            }

            int facesStored = 0;
            try {
                List<Face> faces = faceTask == null ? new ArrayList<>()
                        : Tasks.await(faceTask, 45, TimeUnit.SECONDS);
                for (Face face : faces) {
                    Rect box = face.getBoundingBox();
                    if (box.width() < MIN_FACE_WIDTH_PX || box.height() < MIN_FACE_WIDTH_PX) {
                        continue;
                    }
                    Bitmap aligned = embedder.align(bitmap, face);
                    float[] embedding = embedder.embed(aligned);
                    if (embedding == null) {
                        continue;
                    }
                    float[] normBox = {
                            box.left / (float) bitmap.getWidth(),
                            box.top / (float) bitmap.getHeight(),
                            box.right / (float) bitmap.getWidth(),
                            box.bottom / (float) bitmap.getHeight()
                    };
                    byte[] jpeg = embedder.encodeJpeg(aligned);
                    String thumbName = saveFaceThumb(jpeg);
                    float quality = box.width();
                    clusterer.insertAndAssign(id, embedding, quality, normBox, thumbName);
                    facesStored++;
                }
            } catch (Throwable e) {
                Log.w(TAG, "Face analysis failed for " + id + ": " + e.getClass().getSimpleName() + " " + e.getMessage());
            }

            db.markPhotoDone(id, ocrRaw, ocrRaw, labels);
            Log.d(TAG, "photo " + id + " ocrChars=" + ocrRaw.length() + " labels=" + labels.labelsDisplay
                    + " faces=" + facesStored);
            return true;
        } catch (Throwable e) {
            Log.e(TAG, "Failed to index photo " + id, e);
            db.markPhotoFailed(id, e.getClass().getSimpleName() + ": " + e.getMessage());
            return false;
        } finally {
            if (bitmap != null && !bitmap.isRecycled()) {
                bitmap.recycle();
            }
        }
    }

    private Bitmap decodeWorking(Uri uri) throws IOException {
        ImageDecoder.Source source = ImageDecoder.createSource(getContentResolver(), uri);
        return ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
            int w = info.getSize().getWidth();
            int h = info.getSize().getHeight();
            int max = Math.max(w, h);
            if (max > MAX_WORKING_SIDE) {
                float scale = MAX_WORKING_SIDE / (float) max;
                decoder.setTargetSize(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)));
            }
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setMemorySizePolicy(ImageDecoder.MEMORY_POLICY_LOW_RAM);
        });
    }

    private String saveFaceThumb(byte[] jpeg) {
        if (jpeg == null || jpeg.length == 0) {
            return "";
        }
        String name = "f_" + UUID.randomUUID().toString().replace("-", "") + ".jpg";
        File out = new File(facesDir, name);
        try (FileOutputStream fos = new FileOutputStream(out)) {
            fos.write(jpeg);
            return name;
        } catch (IOException e) {
            Log.w(TAG, "Could not save face crop", e);
            return "";
        }
    }

    private synchronized void notifyProgress(boolean force) {
        long now = SystemClock.elapsedRealtime();
        int progress = IndexStatus.processed;
        if (!force && now - lastNotificationAt < 650) {
            return;
        }
        lastNotificationAt = now;
        lastNotificationProgress = progress;
        String text;
        if (IndexStatus.total > 0) {
            text = IndexStatus.stage + " · " + IndexStatus.processed + " / " + IndexStatus.total + " 张";
        } else {
            text = IndexStatus.stage;
        }
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(NOTIFICATION_ID, buildNotification(text, IndexStatus.processed, IndexStatus.total));
            }
        } catch (RuntimeException ignored) {
        }
    }

    private Notification buildNotification(String text, int progress, int max) {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_album)
                .setContentTitle("知图相册 · 全本地离线索引")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text + "\n照片不会上传，分析全部在本机完成。"))
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_PROGRESS);
        if (max > 0) {
            builder.setProgress(max, Math.min(progress, max), false);
        } else {
            builder.setProgress(0, 0, true);
        }
        return builder.build();
    }

    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                getString(R.string.channel_index_name), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.channel_index_desc));
        channel.setShowBadge(false);
        channel.setSound(null, null);
        channel.enableVibration(false);
        nm.createNotificationChannel(channel);
    }

    @Override
    public void onDestroy() {
        stopRequested = true;
        if (executor != null) {
            executor.shutdown();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(@NonNull Intent intent) {
        return null;
    }
}
