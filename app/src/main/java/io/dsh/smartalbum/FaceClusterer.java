package io.dsh.smartalbum;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Cosine-similarity clustering of 192-d normalized MobileFaceNet embeddings.
 *
 * Final clustering is deterministic, quality-first and deliberately conservative:
 *  - tiny/blurred/occluded detections (face width < 150 px in the working bitmap) are ignored;
 *  - highest-quality faces seed clusters first;
 *  - a face must be similar both to the cluster centroid and to an actual member;
 *  - cosine >= 0.86 is deliberately strict. On the real photo library lower thresholds produced
 *    visibly mixed groups of different adult women; the raw MobileFaceNet embedding already has
 *    unit norm and the reference implementation's matching threshold is even tighter. A strict
 *    threshold may split the same person across several anonymous groups (different ages, angles
 *    or filters), which is preferable to falsely telling the user two different people are one.
 *
 * Clusters are anonymous visual groups, not real-world identity claims. Everything is local.
 */
public class FaceClusterer {
    public static final int ALGORITHM_VERSION = 4;
    public static final float SIMILARITY_THRESHOLD = 0.86f;
    public static final float MIN_CLUSTER_QUALITY = 150f;

    private static final class Cluster {
        long id;
        float[] sum;
        float[] centroid;
        int count;
        long coverFaceId;
        float coverQuality;
        final List<float[]> members = new ArrayList<>();
    }

    private final AlbumDb db;
    private final List<Cluster> clusters = new ArrayList<>();

    public FaceClusterer(AlbumDb db) {
        this.db = db;
        for (AlbumDb.ClusterRow row : db.getClusterRows()) {
            Cluster c = new Cluster();
            c.id = row.id;
            c.sum = fromBlob(row.sum);
            c.centroid = normalize(fromBlob(row.centroid));
            c.count = row.faceCount;
            c.coverFaceId = row.coverFaceId;
            c.coverQuality = row.coverQuality;
            if (c.centroid != null && c.sum != null && c.sum.length == c.centroid.length) {
                clusters.add(c);
            }
        }
    }

    /** Single conservative cosine threshold; kept as a method for future per-quality calibration. */
    public static float thresholdForQuality(float quality) {
        return SIMILARITY_THRESHOLD;
    }

    /**
     * Provisional online assignment while indexing is still running. Final grouping is always
     * rebuilt by {@link #reclusterAll(AlbumDb)} after a batch completes.
     */
    public synchronized long insertAndAssign(long photoId, float[] embedding, float quality, float[] box, String thumbPath) {
        float[] emb = normalize(embedding);
        if (emb == null) {
            throw new IllegalArgumentException("zero face embedding");
        }
        Cluster best = null;
        float bestSimilarity = -2f;
        for (Cluster c : clusters) {
            float similarity = dot(emb, c.centroid);
            if (similarity > bestSimilarity) {
                bestSimilarity = similarity;
                best = c;
            }
        }
        float threshold = thresholdForQuality(quality);
        if (best == null || bestSimilarity < threshold) {
            long id = db.createCluster(toBlob(emb), toBlob(emb));
            Cluster c = new Cluster();
            c.id = id;
            c.sum = emb.clone();
            c.centroid = emb.clone();
            c.count = 0;
            c.coverFaceId = 0;
            c.coverQuality = 0f;
            clusters.add(c);
            best = c;
        }
        for (int i = 0; i < best.sum.length; i++) {
            best.sum[i] += emb[i];
        }
        best.members.add(emb);
        best.count++;
        float[] newCentroid = normalize(best.sum);
        if (newCentroid != null) {
            best.centroid = newCentroid;
        }
        long faceId = db.insertFace(photoId, box, quality, toBlob(emb), best.id, thumbPath);
        if (quality > best.coverQuality || best.coverFaceId == 0) {
            best.coverFaceId = faceId;
            best.coverQuality = quality;
        }
        db.updateCluster(best.id, toBlob(best.sum), toBlob(best.centroid), best.count,
                best.coverFaceId, best.coverQuality);
        return faceId;
    }

    /**
     * Deterministic quality-aware full rebuild from stored embeddings. Runs only on-device and only
     * when the first index completes, a photo changes/disappears, or new faces were added.
     */
    public static void reclusterAll(AlbumDb db) {
        List<AlbumDb.FaceRow> rows = db.getAllFaceRows();
        rows.sort(new Comparator<AlbumDb.FaceRow>() {
            @Override
            public int compare(AlbumDb.FaceRow a, AlbumDb.FaceRow b) {
                int byQuality = Float.compare(b.quality, a.quality);
                return byQuality != 0 ? byQuality : Long.compare(a.id, b.id);
            }
        });
        db.resetClusters();
        List<Cluster> clusters = new ArrayList<>();
        for (AlbumDb.FaceRow row : rows) {
            if (row.quality < MIN_CLUSTER_QUALITY) {
                continue;
            }
            float[] emb = normalize(fromBlob(row.embedding));
            if (emb == null) {
                continue;
            }
            float threshold = thresholdForQuality(row.quality);
            Cluster chosen = null;
            float bestCentroid = -2f;
            float bestMember = -2f;
            for (Cluster c : clusters) {
                float centroidSim = dot(emb, c.centroid);
                if (centroidSim <= bestCentroid) {
                    continue;
                }
                if (centroidSim < threshold) {
                    continue;
                }
                float memberSim = -2f;
                for (float[] member : c.members) {
                    float s = dot(emb, member);
                    if (s > memberSim) {
                        memberSim = s;
                    }
                }
                if (memberSim < threshold) {
                    continue;
                }
                bestCentroid = centroidSim;
                bestMember = memberSim;
                chosen = c;
            }
            if (chosen == null) {
                long id = db.createCluster(toBlob(emb), toBlob(emb));
                Cluster c = new Cluster();
                c.id = id;
                c.sum = emb.clone();
                c.centroid = emb.clone();
                c.count = 0;
                c.coverFaceId = 0;
                c.coverQuality = 0f;
                c.members.add(emb);
                clusters.add(c);
                chosen = c;
            } else {
                chosen.members.add(emb);
            }
            for (int i = 0; i < chosen.sum.length; i++) {
                chosen.sum[i] += emb[i];
            }
            chosen.count++;
            float[] newCentroid = normalize(chosen.sum);
            if (newCentroid != null) {
                chosen.centroid = newCentroid;
            }
            db.setFaceCluster(row.id, chosen.id);
            if (row.quality > chosen.coverQuality || chosen.coverFaceId == 0) {
                chosen.coverFaceId = row.id;
                chosen.coverQuality = row.quality;
            }
            db.updateCluster(chosen.id, toBlob(chosen.sum), toBlob(chosen.centroid), chosen.count,
                    chosen.coverFaceId, chosen.coverQuality);
        }
        // Faces below the quality floor stay unclustered (cluster_id=0) and are pruned from DB.
        db.deleteUnclusteredFaces();
        db.setClusterAlgorithmVersion(ALGORITHM_VERSION);
        db.clearReclusterFlag();
    }

    public static float dot(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) {
            return -2f;
        }
        float sum = 0f;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    public static float[] normalize(float[] source) {
        if (source == null || source.length == 0) {
            return null;
        }
        double sum = 0.0;
        for (float v : source) {
            if (!Float.isFinite(v)) {
                return null;
            }
            sum += v * v;
        }
        double norm = Math.sqrt(sum);
        if (norm < 1e-8) {
            return null;
        }
        float[] out = new float[source.length];
        for (int i = 0; i < source.length; i++) {
            out[i] = (float) (source[i] / norm);
        }
        return out;
    }

    public static byte[] toBlob(float[] values) {
        ByteBuffer buffer = ByteBuffer.allocate(values.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (float value : values) {
            buffer.putFloat(value);
        }
        return buffer.array();
    }

    public static float[] fromBlob(byte[] blob) {
        if (blob == null || blob.length % 4 != 0) {
            return null;
        }
        float[] values = new float[blob.length / 4];
        FloatBuffer buffer = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
        buffer.get(values);
        return values;
    }
}
