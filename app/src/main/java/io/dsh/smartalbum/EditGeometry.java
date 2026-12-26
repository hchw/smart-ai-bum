package io.dsh.smartalbum;

/**
 * Pure geometry helpers for the local editor's normalized crop rectangle [left, top, right, bottom].
 * Kept free of Android types so boundary behavior is verified by ordinary JVM unit tests.
 */
public final class EditGeometry {
    public static final float MIN_SIZE = 0.08f;

    private EditGeometry() {
    }

    public static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * Moves one corner (0=top-left, 1=top-right, 2=bottom-right, 3=bottom-left) while keeping
     * the crop inside the image and at least {@link #MIN_SIZE} in both dimensions.
     */
    public static float[] moveCorner(float[] crop, int corner, float nx, float ny, float minSize) {
        float left = crop[0];
        float top = crop[1];
        float right = crop[2];
        float bottom = crop[3];
        switch (corner) {
            case 0:
                left = clamp(nx, 0f, right - minSize);
                top = clamp(ny, 0f, bottom - minSize);
                break;
            case 1:
                right = clamp(nx, left + minSize, 1f);
                top = clamp(ny, 0f, bottom - minSize);
                break;
            case 2:
                right = clamp(nx, left + minSize, 1f);
                bottom = clamp(ny, top + minSize, 1f);
                break;
            default:
                left = clamp(nx, 0f, right - minSize);
                bottom = clamp(ny, top + minSize, 1f);
                break;
        }
        return new float[]{left, top, right, bottom};
    }

    /** Translates a crop rectangle inside the unit square without changing its size. */
    public static float[] moveCrop(float[] crop, float dx, float dy, float minSize) {
        float width = Math.max(minSize, crop[2] - crop[0]);
        float height = Math.max(minSize, crop[3] - crop[1]);
        float left = clamp(crop[0] + dx, 0f, 1f - width);
        float top = clamp(crop[1] + dy, 0f, 1f - height);
        return new float[]{left, top, left + width, top + height};
    }

    /** Converts normalized crop bounds to at least a 1x1 pixel rectangle inside the bitmap. */
    public static int[] cropPixels(int width, int height, float[] crop) {
        if (width <= 0 || height <= 0) {
            return new int[]{0, 0, 0, 0};
        }
        int left = Math.max(0, Math.min(width - 1, Math.round(clamp(crop[0], 0f, 1f) * width)));
        int top = Math.max(0, Math.min(height - 1, Math.round(clamp(crop[1], 0f, 1f) * height)));
        int right = Math.max(left + 1, Math.min(width, Math.round(clamp(crop[2], 0f, 1f) * width)));
        int bottom = Math.max(top + 1, Math.min(height, Math.round(clamp(crop[3], 0f, 1f) * height)));
        return new int[]{left, top, Math.min(width, right), Math.min(height, bottom)};
    }
}
