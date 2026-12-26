package io.dsh.smartalbum;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EditGeometryTest {
    @Test
    public void cornerCannotCrossOppositeEdges() {
        float[] full = {0f, 0f, 1f, 1f};
        float[] moved = EditGeometry.moveCorner(full, 0, 0.98f, 0.99f, EditGeometry.MIN_SIZE);
        assertEquals(1f - EditGeometry.MIN_SIZE, moved[0], 1e-6f);
        assertEquals(1f - EditGeometry.MIN_SIZE, moved[1], 1e-6f);
        assertEquals(1f, moved[2], 0f);
        assertEquals(1f, moved[3], 0f);
    }

    @Test
    public void draggingPastImageEdgeClampsBothAxes() {
        float[] start = {0.2f, 0.25f, 0.7f, 0.8f};
        float[] topRight = EditGeometry.moveCorner(start, 1, 1.5f, -0.4f, 0.08f);
        assertEquals(1f, topRight[2], 0f);
        assertEquals(0f, topRight[1], 0f);
        assertEquals(0.2f, topRight[0], 0f);
        assertEquals(0.8f, topRight[3], 0f);
        float[] bottomLeft = EditGeometry.moveCorner(start, 3, -1f, 2f, 0.08f);
        assertEquals(0f, bottomLeft[0], 0f);
        assertEquals(1f, bottomLeft[3], 0f);
    }

    @Test
    public void movingCropKeepsSizeAndStaysInsideUnitSquare() {
        float[] crop = {0.2f, 0.1f, 0.6f, 0.7f};
        float[] moved = EditGeometry.moveCrop(crop, 0.9f, 0.9f, 0.08f);
        assertEquals(0.4f, moved[2] - moved[0], 1e-6f);
        assertEquals(0.6f, moved[3] - moved[1], 1e-6f);
        assertEquals(0.6f, moved[0], 1e-6f);
        assertEquals(0.4f, moved[1], 1e-6f);
        assertEquals(1f, moved[2], 1e-6f);
        assertEquals(1f, moved[3], 1e-6f);
    }

    @Test
    public void pixelCropIsAlwaysValidAndFullRectIsLosslessBounds() {
        int[] full = EditGeometry.cropPixels(4032, 3024, new float[]{0f, 0f, 1f, 1f});
        assertArrayEquals(new int[]{0, 0, 4032, 3024}, full);
        int[] tiny = EditGeometry.cropPixels(100, 80, new float[]{0.9999f, 0.9999f, 1f, 1f});
        assertArrayEquals(new int[]{99, 79, 100, 80}, tiny);
        int[] odd = EditGeometry.cropPixels(33, 17, new float[]{0.1f, 0.2f, 0.8f, 0.9f});
        assertTrue(odd[0] >= 0 && odd[1] >= 0 && odd[2] <= 33 && odd[3] <= 17);
        assertTrue(odd[2] > odd[0] && odd[3] > odd[1]);
    }
}
