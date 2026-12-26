package io.dsh.smartalbum;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Local-only index database. No photo bytes are copied into SQLite: only OCR text, ML labels,
 * face geometry/embeddings and tiny 112px face crops for the "人物" tab live here.
 */
public class AlbumDb extends SQLiteOpenHelper {
    public static final String DB_NAME = "smart_album.db";
    private static final int DB_VERSION = 1;
    private static volatile AlbumDb instance;

    public static final int STATUS_PENDING = 0;
    public static final int STATUS_DONE = 1;
    public static final int STATUS_FAILED = 2;

    private static final String TABLE_PHOTOS = "photos";
    private static final String TABLE_FACES = "faces";
    private static final String TABLE_CLUSTERS = "clusters";
    private static final String TABLE_META = "meta";

    private AlbumDb(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    public static AlbumDb get(Context context) {
        AlbumDb local = instance;
        if (local == null) {
            synchronized (AlbumDb.class) {
                local = instance;
                if (local == null) {
                    local = new AlbumDb(context);
                    instance = local;
                }
            }
        }
        return local;
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        setWriteAheadLoggingEnabled(true);
        db.setForeignKeyConstraintsEnabled(false);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE_PHOTOS + " ("
                + "_id INTEGER PRIMARY KEY,"
                + "name TEXT, name_norm TEXT,"
                + "bucket TEXT, bucket_norm TEXT, rel_path TEXT, rel_norm TEXT,"
                + "date_taken INTEGER, date_added INTEGER,"
                + "width INTEGER, height INTEGER, size INTEGER, mime TEXT,"
                + "priority INTEGER NOT NULL DEFAULT 1,"
                + "status INTEGER NOT NULL DEFAULT 0, error TEXT,"
                + "ocr_text TEXT, ocr_norm TEXT,"
                + "labels_en TEXT, labels_zh TEXT, labels_display TEXT,"
                + "indexed_at INTEGER)");
        db.execSQL("CREATE INDEX idx_photos_status ON " + TABLE_PHOTOS + "(status, priority, date_taken)");
        db.execSQL("CREATE INDEX idx_photos_date ON " + TABLE_PHOTOS + "(date_taken)");

        db.execSQL("CREATE TABLE " + TABLE_FACES + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "photo_id INTEGER NOT NULL,"
                + "box_l REAL, box_t REAL, box_r REAL, box_b REAL,"
                + "quality REAL, embedding BLOB NOT NULL,"
                + "cluster_id INTEGER NOT NULL DEFAULT 0,"
                + "thumb TEXT, created_at INTEGER)");
        db.execSQL("CREATE INDEX idx_faces_photo ON " + TABLE_FACES + "(photo_id)");
        db.execSQL("CREATE INDEX idx_faces_cluster ON " + TABLE_FACES + "(cluster_id)");

        db.execSQL("CREATE TABLE " + TABLE_CLUSTERS + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "sum_blob BLOB NOT NULL, centroid BLOB NOT NULL,"
                + "face_count INTEGER NOT NULL DEFAULT 0,"
                + "cover_face_id INTEGER NOT NULL DEFAULT 0,"
                + "cover_quality REAL NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX idx_clusters_count ON " + TABLE_CLUSTERS + "(face_count)");

        db.execSQL("CREATE TABLE " + TABLE_META + " (key TEXT PRIMARY KEY, value TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Version 1 is the initial local schema. Future versions add migrations here.
    }

    // ---------------------------------------------------------------------------------------------
    // MediaStore metadata synchronization
    // ---------------------------------------------------------------------------------------------

    public static final class PhotoMeta {
        public long id;
        public String name;
        public String bucket;
        public String relPath;
        public long dateTaken;
        public long dateAdded;
        public int width;
        public int height;
        public long size;
        public String mime;
    }

    public static final class ScanChange {
        public int added;
        public int changed;
        public int removed;
        public int total;
    }

    private static final class ExistingPhoto {
        long dateTaken;
        long size;
        int width;
        int height;
    }

    private static String norm(String value) {
        return LabelDictionary.compact(value);
    }

    private static int priorityFor(PhotoMeta m) {
        String bucket = (m.bucket == null ? "" : m.bucket).toLowerCase(Locale.ROOT);
        String path = (m.relPath == null ? "" : m.relPath).toLowerCase(Locale.ROOT);
        String both = bucket + " " + path;
        String[] likelyText = {"screenshot", "weixin", "wechat", "chat", "wap", "comment", "lark",
                "feishu", "wecom", "doc", "scan", "alipay", "dingtalk", "qq", "截屏", "截图", "微信", "钉钉"};
        for (String key : likelyText) {
            if (both.contains(key)) {
                return 0;
            }
        }
        return 1;
    }

    public ScanChange syncMetadata(List<PhotoMeta> incoming) {
        SQLiteDatabase db = getWritableDatabase();
        ScanChange change = new ScanChange();
        change.total = incoming.size();
        Map<Long, ExistingPhoto> existing = new HashMap<>();
        Cursor c = db.rawQuery("SELECT _id,date_taken,size,width,height FROM " + TABLE_PHOTOS, null);
        while (c.moveToNext()) {
            ExistingPhoto e = new ExistingPhoto();
            // Column 0 is only the map key; the remaining metadata starts at index 1.
            e.dateTaken = c.getLong(1);
            e.size = c.getLong(2);
            e.width = c.getInt(3);
            e.height = c.getInt(4);
            existing.put(c.getLong(0), e);
        }
        c.close();
        Set<Long> seen = new HashSet<>();
        boolean clustersDirty = false;
        db.beginTransaction();
        try {
            for (PhotoMeta m : incoming) {
                seen.add(m.id);
                ContentValues v = metadataValues(m);
                ExistingPhoto old = existing.get(m.id);
                if (old == null) {
                    v.put("status", STATUS_PENDING);
                    long row = db.insertOrThrow(TABLE_PHOTOS, null, v);
                    if (row != -1) {
                        change.added++;
                    }
                } else {
                    // Only the file size identifies a replaced/edited photo. WIDTH/HEIGHT can be
                    // freshly backfilled by MediaStore after a process restart and must not cause
                    // a full re-index. DATE_TAKEN is metadata, not pixel content.
                    boolean contentChanged = old.size != m.size;
                    if (contentChanged) {
                        if (deleteFacesForPhoto(db, m.id) > 0) {
                            clustersDirty = true;
                        }
                        resetAnalysis(v);
                        change.changed++;
                    }
                    db.update(TABLE_PHOTOS, v, "_id=?", new String[]{String.valueOf(m.id)});
                }
            }
            for (Long oldId : existing.keySet()) {
                if (!seen.contains(oldId)) {
                    if (deleteFacesForPhoto(db, oldId) > 0) {
                        clustersDirty = true;
                    }
                    db.delete(TABLE_PHOTOS, "_id=?", new String[]{String.valueOf(oldId)});
                    change.removed++;
                }
            }
            if (clustersDirty) {
                putMeta(db, "clusters_dirty", "1");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return change;
    }

    private static ContentValues metadataValues(PhotoMeta m) {
        ContentValues v = new ContentValues();
        v.put("_id", m.id);
        v.put("name", m.name == null ? "" : m.name);
        v.put("name_norm", norm(m.name));
        v.put("bucket", m.bucket == null ? "" : m.bucket);
        String bucketPlusAlias = (m.bucket == null ? "" : m.bucket) + " "
                + LabelDictionary.folderAliases(m.bucket, m.relPath);
        v.put("bucket_norm", norm(bucketPlusAlias));
        v.put("rel_path", m.relPath == null ? "" : m.relPath);
        v.put("rel_norm", norm(m.relPath + " " + LabelDictionary.folderAliases(m.bucket, m.relPath)));
        v.put("date_taken", m.dateTaken);
        v.put("date_added", m.dateAdded);
        v.put("width", m.width);
        v.put("height", m.height);
        v.put("size", m.size);
        v.put("mime", m.mime == null ? "" : m.mime);
        v.put("priority", priorityFor(m));
        return v;
    }

    private static void resetAnalysis(ContentValues v) {
        v.put("status", STATUS_PENDING);
        v.put("error", (String) null);
        v.put("ocr_text", (String) null);
        v.put("ocr_norm", (String) null);
        v.put("labels_en", (String) null);
        v.put("labels_zh", (String) null);
        v.put("labels_display", (String) null);
        v.put("indexed_at", 0L);
    }

    private static int deleteFacesForPhoto(SQLiteDatabase db, long photoId) {
        Cursor f = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_FACES + " WHERE photo_id=?",
                new String[]{String.valueOf(photoId)});
        int count = 0;
        if (f.moveToFirst()) {
            count = f.getInt(0);
        }
        f.close();
        if (count > 0) {
            db.delete(TABLE_FACES, "photo_id=?", new String[]{String.valueOf(photoId)});
        }
        return count;
    }

    private static void putMeta(SQLiteDatabase db, String key, String value) {
        ContentValues v = new ContentValues();
        v.put("key", key);
        v.put("value", value);
        db.insertWithOnConflict(TABLE_META, null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    private static String getMeta(SQLiteDatabase db, String key) {
        Cursor c = db.rawQuery("SELECT value FROM " + TABLE_META + " WHERE key=?", new String[]{key});
        String value = null;
        if (c.moveToFirst()) {
            value = c.getString(0);
        }
        c.close();
        return value;
    }

    public boolean needsRecluster() {
        return "1".equals(getMeta(getWritableDatabase(), "clusters_dirty"));
    }

    public void clearReclusterFlag() {
        putMeta(getWritableDatabase(), "clusters_dirty", "0");
    }

    public int getClusterAlgorithmVersion() {
        try {
            String value = getMeta(getReadableDatabase(), "cluster_algo_version");
            return value == null ? 0 : Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public void setClusterAlgorithmVersion(int version) {
        putMeta(getWritableDatabase(), "cluster_algo_version", String.valueOf(version));
    }

    /** Removes low-quality/ignored faces left at cluster_id=0 after a recluster. */
    public void deleteUnclusteredFaces() {
        getWritableDatabase().delete(TABLE_FACES, "cluster_id=0", null);
    }

    /** Thumbnail filenames still referenced by clustered faces; others are orphaned cache files. */
    public Set<String> getClusteredFaceThumbs() {
        Set<String> names = new HashSet<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT thumb FROM " + TABLE_FACES + " WHERE cluster_id>0 AND thumb IS NOT NULL AND thumb<>''", null);
        while (c.moveToNext()) {
            names.add(c.getString(0));
        }
        c.close();
        return names;
    }

    public boolean needsLabelRemap() {
        return !"2".equals(getMeta(getWritableDatabase(), "label_dict_version"));
    }

    /** Re-applies the expanded Chinese label dictionary to already-indexed photos (no OCR rerun). */
    public void remapStoredLabels() {
        SQLiteDatabase db = getWritableDatabase();
        List<Long> ids = new ArrayList<>();
        List<String> raw = new ArrayList<>();
        Cursor c = db.rawQuery("SELECT _id,labels_en FROM " + TABLE_PHOTOS
                + " WHERE labels_en IS NOT NULL AND labels_en<>''", null);
        while (c.moveToNext()) {
            ids.add(c.getLong(0));
            raw.add(c.getString(1));
        }
        c.close();
        db.beginTransaction();
        try {
            for (int i = 0; i < ids.size(); i++) {
                LabelDictionary.LabelResult result = LabelDictionary.fromStoredEnglish(raw.get(i));
                ContentValues v = new ContentValues();
                v.put("labels_zh", result.labelsZhNorm);
                v.put("labels_display", result.labelsDisplay);
                db.update(TABLE_PHOTOS, v, "_id=?", new String[]{String.valueOf(ids.get(i))});
            }
            putMeta(db, "label_dict_version", "2");
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public int getPendingPhotoCount() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + TABLE_PHOTOS + " WHERE status=0", null);
        int n = 0;
        if (c.moveToFirst()) {
            n = c.getInt(0);
        }
        c.close();
        return n;
    }

    public List<Long> getPendingPhotoIds(int limit) {
        List<Long> ids = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT _id FROM " + TABLE_PHOTOS + " WHERE status=0 ORDER BY priority ASC,date_taken DESC LIMIT ?",
                new String[]{String.valueOf(limit)});
        while (c.moveToNext()) {
            ids.add(c.getLong(0));
        }
        c.close();
        return ids;
    }

    public void markPhotoDone(long id, String ocrRaw, String ocrNorm, LabelDictionary.LabelResult labels) {
        ContentValues v = new ContentValues();
        v.put("status", STATUS_DONE);
        v.put("error", (String) null);
        v.put("ocr_text", ocrRaw == null ? "" : ocrRaw);
        v.put("ocr_norm", norm(ocrNorm == null ? ocrRaw : ocrNorm));
        v.put("labels_en", labels == null ? "" : labels.labelsEnNorm);
        v.put("labels_zh", labels == null ? "" : labels.labelsZhNorm);
        v.put("labels_display", labels == null ? "" : labels.labelsDisplay);
        v.put("indexed_at", System.currentTimeMillis());
        getWritableDatabase().update(TABLE_PHOTOS, v, "_id=?", new String[]{String.valueOf(id)});
    }

    public void markPhotoFailed(long id, String error) {
        ContentValues v = new ContentValues();
        v.put("status", STATUS_FAILED);
        v.put("error", error == null ? "unknown" : (error.length() > 300 ? error.substring(0, 300) : error));
        v.put("indexed_at", System.currentTimeMillis());
        getWritableDatabase().update(TABLE_PHOTOS, v, "_id=?", new String[]{String.valueOf(id)});
    }

    // ---------------------------------------------------------------------------------------------
    // Photo queries
    // ---------------------------------------------------------------------------------------------

    private static final String PHOTO_COLUMNS = "_id,name,bucket,rel_path,date_taken,date_added,"
            + "width,height,size,mime,status,ocr_text,ocr_norm,labels_en,labels_zh,labels_display";

    private static PhotoItem readPhoto(Cursor c) {
        PhotoItem p = new PhotoItem();
        p.id = c.getLong(0);
        p.name = safe(c.getString(1));
        p.bucket = safe(c.getString(2));
        p.relPath = safe(c.getString(3));
        p.dateTaken = c.getLong(4);
        p.dateAdded = c.getLong(5);
        p.width = c.getInt(6);
        p.height = c.getInt(7);
        p.size = c.getLong(8);
        p.mime = safe(c.getString(9));
        p.status = c.getInt(10);
        p.ocrText = safe(c.getString(11));
        p.ocrNorm = safe(c.getString(12));
        p.labelsEn = safe(c.getString(13));
        p.labelsZh = safe(c.getString(14));
        p.labelsDisplay = safe(c.getString(15));
        return p;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    public List<PhotoItem> getAllPhotos() {
        List<PhotoItem> result = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + PHOTO_COLUMNS + " FROM " + TABLE_PHOTOS + " ORDER BY date_taken DESC, _id DESC", null);
        while (c.moveToNext()) {
            result.add(readPhoto(c));
        }
        c.close();
        return result;
    }

    public PhotoItem getPhoto(long id) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + PHOTO_COLUMNS + " FROM " + TABLE_PHOTOS + " WHERE _id=?",
                new String[]{String.valueOf(id)});
        PhotoItem p = null;
        if (c.moveToFirst()) {
            p = readPhoto(c);
        }
        c.close();
        return p;
    }

    public List<PhotoItem> searchPhotos(List<String> rawTokens) {
        List<String> tokens = new ArrayList<>();
        for (String raw : rawTokens) {
            String token = norm(raw);
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        if (tokens.isEmpty()) {
            return new ArrayList<>();
        }
        StringBuilder sql = new StringBuilder("SELECT ").append(PHOTO_COLUMNS).append(" FROM ")
                .append(TABLE_PHOTOS).append(" WHERE 1=1");
        List<String> args = new ArrayList<>();
        for (String token : tokens) {
            String like = "%" + escapeLike(token) + "%";
            sql.append(" AND (IFNULL(ocr_norm,'') LIKE ? ESCAPE '\\'")
                    .append(" OR IFNULL(name_norm,'') LIKE ? ESCAPE '\\'")
                    .append(" OR IFNULL(bucket_norm,'') LIKE ? ESCAPE '\\'")
                    .append(" OR IFNULL(rel_norm,'') LIKE ? ESCAPE '\\'")
                    .append(" OR IFNULL(labels_en,'') LIKE ? ESCAPE '\\'")
                    .append(" OR IFNULL(labels_zh,'') LIKE ? ESCAPE '\\')");
            for (int i = 0; i < 6; i++) {
                args.add(like);
            }
        }
        sql.append(" ORDER BY date_taken DESC, _id DESC");
        List<PhotoItem> result = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(sql.toString(), args.toArray(new String[0]));
        while (c.moveToNext()) {
            result.add(readPhoto(c));
        }
        c.close();
        return result;
    }

    public List<PhotoItem> getPhotosForCluster(long clusterId) {
        List<PhotoItem> result = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + PHOTO_COLUMNS + " FROM " + TABLE_PHOTOS
                        + " WHERE _id IN (SELECT photo_id FROM " + TABLE_FACES + " WHERE cluster_id=?)"
                        + " ORDER BY date_taken DESC, _id DESC",
                new String[]{String.valueOf(clusterId)});
        while (c.moveToNext()) {
            result.add(readPhoto(c));
        }
        c.close();
        return result;
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    // ---------------------------------------------------------------------------------------------
    // Index statistics
    // ---------------------------------------------------------------------------------------------

    public static final class IndexCounts {
        public int total;
        public int done;
        public int failed;
        public int pending;
        public int withOcr;
        public int withLabels;
        public int faces;
        public int peopleClusters;
    }

    public IndexCounts getCounts() {
        SQLiteDatabase db = getReadableDatabase();
        IndexCounts s = new IndexCounts();
        Cursor c = db.rawQuery("SELECT COUNT(*),"
                + "SUM(CASE WHEN status=1 THEN 1 ELSE 0 END),"
                + "SUM(CASE WHEN status=2 THEN 1 ELSE 0 END),"
                + "SUM(CASE WHEN status=0 THEN 1 ELSE 0 END),"
                + "SUM(CASE WHEN ocr_norm IS NOT NULL AND ocr_norm<>'' THEN 1 ELSE 0 END),"
                + "SUM(CASE WHEN labels_en IS NOT NULL AND labels_en<>'' THEN 1 ELSE 0 END)"
                + " FROM " + TABLE_PHOTOS, null);
        if (c.moveToFirst()) {
            s.total = c.getInt(0);
            s.done = c.getInt(1);
            s.failed = c.getInt(2);
            s.pending = c.getInt(3);
            s.withOcr = c.getInt(4);
            s.withLabels = c.getInt(5);
        }
        c.close();
        Cursor f = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_FACES, null);
        if (f.moveToFirst()) {
            s.faces = f.getInt(0);
        }
        f.close();
        Cursor cl = db.rawQuery("SELECT COUNT(*) FROM (SELECT cluster_id FROM " + TABLE_FACES
                + " WHERE cluster_id>0 GROUP BY cluster_id HAVING COUNT(DISTINCT photo_id)>=2)", null);
        if (cl.moveToFirst()) {
            s.peopleClusters = cl.getInt(0);
        }
        cl.close();
        return s;
    }

    // ---------------------------------------------------------------------------------------------
    // Face storage and clustering
    // ---------------------------------------------------------------------------------------------

    public static final class ClusterRow {
        public long id;
        public byte[] sum;
        public byte[] centroid;
        public int faceCount;
        public long coverFaceId;
        public float coverQuality;
    }

    public static final class FaceRow {
        public long id;
        public long photoId;
        public byte[] embedding;
        public float quality;
        public String thumb;
    }

    public List<ClusterRow> getClusterRows() {
        List<ClusterRow> rows = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,sum_blob,centroid,face_count,cover_face_id,cover_quality FROM " + TABLE_CLUSTERS
                        + " WHERE face_count>0 ORDER BY id", null);
        while (c.moveToNext()) {
            ClusterRow row = new ClusterRow();
            row.id = c.getLong(0);
            row.sum = c.getBlob(1);
            row.centroid = c.getBlob(2);
            row.faceCount = c.getInt(3);
            row.coverFaceId = c.getLong(4);
            row.coverQuality = c.getFloat(5);
            rows.add(row);
        }
        c.close();
        return rows;
    }

    public List<FaceRow> getAllFaceRows() {
        List<FaceRow> rows = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,photo_id,embedding,quality,thumb FROM " + TABLE_FACES + " ORDER BY id", null);
        while (c.moveToNext()) {
            FaceRow row = new FaceRow();
            row.id = c.getLong(0);
            row.photoId = c.getLong(1);
            row.embedding = c.getBlob(2);
            row.quality = c.getFloat(3);
            row.thumb = c.getString(4);
            rows.add(row);
        }
        c.close();
        return rows;
    }

    public long createCluster(byte[] sum, byte[] centroid) {
        ContentValues v = new ContentValues();
        v.put("sum_blob", sum);
        v.put("centroid", centroid);
        v.put("face_count", 0);
        return getWritableDatabase().insertOrThrow(TABLE_CLUSTERS, null, v);
    }

    public void updateCluster(long id, byte[] sum, byte[] centroid, int faceCount, long coverFaceId, float coverQuality) {
        ContentValues v = new ContentValues();
        v.put("sum_blob", sum);
        v.put("centroid", centroid);
        v.put("face_count", faceCount);
        v.put("cover_face_id", coverFaceId);
        v.put("cover_quality", coverQuality);
        getWritableDatabase().update(TABLE_CLUSTERS, v, "id=?", new String[]{String.valueOf(id)});
    }

    public void setClusterCover(long clusterId, long faceId, float quality) {
        ContentValues v = new ContentValues();
        v.put("cover_face_id", faceId);
        v.put("cover_quality", quality);
        getWritableDatabase().update(TABLE_CLUSTERS, v, "id=?", new String[]{String.valueOf(clusterId)});
    }

    public long insertFace(long photoId, float[] box, float quality, byte[] embedding, long clusterId, String thumb) {
        ContentValues v = new ContentValues();
        v.put("photo_id", photoId);
        v.put("box_l", box[0]);
        v.put("box_t", box[1]);
        v.put("box_r", box[2]);
        v.put("box_b", box[3]);
        v.put("quality", quality);
        v.put("embedding", embedding);
        v.put("cluster_id", clusterId);
        v.put("thumb", thumb);
        v.put("created_at", System.currentTimeMillis());
        return getWritableDatabase().insertOrThrow(TABLE_FACES, null, v);
    }

    public void resetClusters() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.execSQL("DELETE FROM " + TABLE_CLUSTERS);
            db.execSQL("UPDATE " + TABLE_FACES + " SET cluster_id=0");
            db.execSQL("DELETE FROM sqlite_sequence WHERE name=?", new Object[]{TABLE_CLUSTERS});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void setFaceCluster(long faceId, long clusterId) {
        ContentValues v = new ContentValues();
        v.put("cluster_id", clusterId);
        getWritableDatabase().update(TABLE_FACES, v, "id=?", new String[]{String.valueOf(faceId)});
    }

    /**
     * Removes index rows after the user has confirmed deletion in the system MediaStore dialog.
     * If any deleted photo contributed face embeddings, the next index pass rebuilds groupings.
     */
    public int removePhotosFromIndex(Collection<Long> photoIds) {
        if (photoIds == null || photoIds.isEmpty()) {
            return 0;
        }
        SQLiteDatabase db = getWritableDatabase();
        int removed = 0;
        boolean clustersDirty = false;
        db.beginTransaction();
        try {
            for (Long photoId : photoIds) {
                if (photoId == null) {
                    continue;
                }
                String arg = String.valueOf(photoId);
                if (deleteFacesForPhoto(db, photoId) > 0) {
                    clustersDirty = true;
                }
                removed += db.delete(TABLE_PHOTOS, "_id=?", new String[]{arg});
            }
            if (clustersDirty) {
                putMeta(db, "clusters_dirty", "1");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return removed;
    }

    public List<PersonCluster> getPersonClusters(int minDistinctPhotos) {
        List<PersonCluster> rows = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT c.id,c.face_count,f.photo_id,f.thumb,"
                        + "(SELECT COUNT(DISTINCT f2.photo_id) FROM " + TABLE_FACES
                        + " f2 WHERE f2.cluster_id=c.id) AS photo_count "
                        + "FROM " + TABLE_CLUSTERS + " c JOIN " + TABLE_FACES + " f ON f.id=c.cover_face_id "
                        + "WHERE c.face_count>0 ORDER BY photo_count DESC,c.face_count DESC,c.id ASC", null);
        while (c.moveToNext()) {
            PersonCluster p = new PersonCluster();
            p.id = c.getLong(0);
            p.faceCount = c.getInt(1);
            p.coverPhotoId = c.getLong(2);
            p.coverThumb = safe(c.getString(3));
            p.photoCount = c.getInt(4);
            if (p.photoCount >= minDistinctPhotos) {
                rows.add(p);
            }
        }
        c.close();
        return rows;
    }
}
