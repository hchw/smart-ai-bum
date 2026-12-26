package io.dsh.smartalbum;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * Editor preview with an interactive rule-of-thirds crop frame. Drag any corner to resize or drag
 * inside the frame to move it. All mathematics is local; no bitmap pixels are modified until save.
 */
public class CropImageView extends View {
    private static final int CORNER_NONE = -1;

    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint dimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF imageRect = new RectF();
    private final RectF cropScreen = new RectF();
    private final float density;

    private Bitmap bitmap;
    private float[] crop = {0f, 0f, 1f, 1f};
    private int activeCorner = CORNER_NONE;
    private boolean moving;
    private float lastX;
    private float lastY;

    public CropImageView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        dimPaint.setColor(0xB8000000);
        borderPaint.setColor(0xFFFFFFFF);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(dp(1.8f));
        gridPaint.setColor(0x80FFFFFF);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(dp(0.8f));
        handlePaint.setColor(0xFFFFFFFF);
        handlePaint.setStyle(Paint.Style.STROKE);
        handlePaint.setStrokeWidth(dp(4f));
        handlePaint.setStrokeCap(Paint.Cap.ROUND);
        setContentDescription("裁剪预览，可拖动四角调整范围");
    }

    public void setBitmap(Bitmap value) {
        bitmap = value;
        resetCrop();
        invalidate();
    }

    public Bitmap getBitmap() {
        return bitmap;
    }

    public void resetCrop() {
        crop = new float[]{0f, 0f, 1f, 1f};
        activeCorner = CORNER_NONE;
        moving = false;
        invalidate();
    }

    public float[] getCropRect() {
        return crop.clone();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateImageRect(w, h);
    }

    private void updateImageRect(int w, int h) {
        if (bitmap == null || w <= 0 || h <= 0) {
            imageRect.setEmpty();
            return;
        }
        // Keep drag handles comfortably away from the screen's left/right edges. Otherwise an
        // inward drag from the bottom-right crop corner is claimed by Android's back gesture.
        float availableW = Math.max(1f, w - 2f * dp(42));
        float availableH = Math.max(1f, h - 2f * dp(14));
        float bw = bitmap.getWidth();
        float bh = bitmap.getHeight();
        float scale = Math.min(availableW / bw, availableH / bh);
        float dw = bw * scale;
        float dh = bh * scale;
        float left = (w - dw) / 2f;
        float top = (h - dh) / 2f;
        imageRect.set(left, top, left + dw, top + dh);
    }

    private void updateCropScreen() {
        float w = imageRect.width();
        float h = imageRect.height();
        cropScreen.set(imageRect.left + crop[0] * w, imageRect.top + crop[1] * h,
                imageRect.left + crop[2] * w, imageRect.top + crop[3] * h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap == null || bitmap.isRecycled()) {
            return;
        }
        if (imageRect.isEmpty()) {
            updateImageRect(getWidth(), getHeight());
        }
        if (imageRect.isEmpty()) {
            return;
        }
        canvas.drawBitmap(bitmap, null, imageRect, bitmapPaint);
        updateCropScreen();
        RectF r = cropScreen;
        // Dim only outside the selected crop within the photo bounds.
        canvas.drawRect(imageRect.left, imageRect.top, imageRect.right, r.top, dimPaint);
        canvas.drawRect(imageRect.left, r.bottom, imageRect.right, imageRect.bottom, dimPaint);
        canvas.drawRect(imageRect.left, r.top, r.left, r.bottom, dimPaint);
        canvas.drawRect(r.right, r.top, imageRect.right, r.bottom, dimPaint);
        canvas.drawRect(r, borderPaint);
        for (int i = 1; i <= 2; i++) {
            float x = r.left + r.width() * i / 3f;
            float y = r.top + r.height() * i / 3f;
            canvas.drawLine(x, r.top, x, r.bottom, gridPaint);
            canvas.drawLine(r.left, y, r.right, y, gridPaint);
        }
        drawCornerHandles(canvas, r);
    }

    private void drawCornerHandles(Canvas canvas, RectF r) {
        float len = Math.min(dp(20), Math.min(r.width(), r.height()) * 0.24f);
        // Top-left and top-right.
        canvas.drawLine(r.left, r.top, r.left + len, r.top, handlePaint);
        canvas.drawLine(r.left, r.top, r.left, r.top + len, handlePaint);
        canvas.drawLine(r.right, r.top, r.right - len, r.top, handlePaint);
        canvas.drawLine(r.right, r.top, r.right, r.top + len, handlePaint);
        // Bottom-right and bottom-left.
        canvas.drawLine(r.right, r.bottom, r.right - len, r.bottom, handlePaint);
        canvas.drawLine(r.right, r.bottom, r.right, r.bottom - len, handlePaint);
        canvas.drawLine(r.left, r.bottom, r.left + len, r.bottom, handlePaint);
        canvas.drawLine(r.left, r.bottom, r.left, r.bottom - len, handlePaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (bitmap == null || bitmap.isRecycled() || imageRect.isEmpty()) {
            return false;
        }
        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                updateCropScreen();
                activeCorner = findCorner(x, y);
                moving = activeCorner == CORNER_NONE && cropScreen.contains(x, y);
                lastX = x;
                lastY = y;
                return true;
            case MotionEvent.ACTION_MOVE:
                float iw = Math.max(1f, imageRect.width());
                float ih = Math.max(1f, imageRect.height());
                if (activeCorner != CORNER_NONE) {
                    float nx = (x - imageRect.left) / iw;
                    float ny = (y - imageRect.top) / ih;
                    crop = EditGeometry.moveCorner(crop, activeCorner, nx, ny, EditGeometry.MIN_SIZE);
                    invalidate();
                } else if (moving) {
                    crop = EditGeometry.moveCrop(crop, (x - lastX) / iw, (y - lastY) / ih, EditGeometry.MIN_SIZE);
                    lastX = x;
                    lastY = y;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (event.getActionMasked() == MotionEvent.ACTION_UP && activeCorner == CORNER_NONE && !moving) {
                    performClick();
                }
                activeCorner = CORNER_NONE;
                moving = false;
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private int findCorner(float x, float y) {
        float radius = dp(36);
        float[][] corners = {
                {cropScreen.left, cropScreen.top},
                {cropScreen.right, cropScreen.top},
                {cropScreen.right, cropScreen.bottom},
                {cropScreen.left, cropScreen.bottom}
        };
        int best = CORNER_NONE;
        float bestDistance = radius * radius;
        for (int i = 0; i < corners.length; i++) {
            float dx = x - corners[i][0];
            float dy = y - corners[i][1];
            float distance = dx * dx + dy * dy;
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    private float dp(float value) {
        return value * density;
    }
}
