package io.dsh.smartalbum;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FaceClustererTest {
    @Test
    public void blobRoundTripPreservesEmbedding() {
        float[] original = {0.25f, -0.5f, 0.75f, 1.0f};
        float[] restored = FaceClusterer.fromBlob(FaceClusterer.toBlob(original));
        assertArrayEquals(original, restored, 0f);
    }

    @Test
    public void normalizeProducesUnitVector() {
        float[] v = FaceClusterer.normalize(new float[]{3f, 4f});
        assertEquals(0.6f, v[0], 1e-6f);
        assertEquals(0.8f, v[1], 1e-6f);
    }

    @Test
    public void normalizeRejectsZeroNanAndInfinity() {
        assertNull(FaceClusterer.normalize(new float[]{0f, 0f}));
        assertNull(FaceClusterer.normalize(new float[]{Float.NaN, 1f}));
        assertNull(FaceClusterer.normalize(new float[]{Float.POSITIVE_INFINITY, 1f}));
        assertNull(FaceClusterer.normalize(null));
    }

    @Test
    public void cosineSimilarityOfIdenticalAndOrthogonalVectors() {
        float[] a = {1f, 0f};
        float[] b = {0f, 1f};
        assertEquals(1f, FaceClusterer.dot(a, a), 1e-6f);
        assertEquals(0f, FaceClusterer.dot(a, b), 1e-6f);
        assertTrue(FaceClusterer.dot(a, new float[]{1f}) < -1f);
    }

    @Test
    public void strictThresholdAvoidsMixingLookalikePeople() {
        float high = FaceClusterer.thresholdForQuality(400f);
        float mid = FaceClusterer.thresholdForQuality(250f);
        float low = FaceClusterer.thresholdForQuality(160f);
        assertEquals(0.86f, high, 1e-6f);
        assertEquals(0.86f, mid, 1e-6f);
        assertEquals(0.86f, low, 1e-6f);
        assertTrue(high >= 0.84f);
        assertTrue(FaceClusterer.MIN_CLUSTER_QUALITY >= 120f);
        assertTrue(FaceClusterer.ALGORITHM_VERSION >= 4);
    }
}
