package io.dsh.smartalbum;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.Rect;
import android.util.Log;

import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceLandmark;

import org.tensorflow.lite.Interpreter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * MobileFaceNet (BSD-3-Clause reference implementation/model asset) running purely on-device via
 * TensorFlow Lite. Input: aligned 112x112 RGB, normalized (pixel - 128) / 128. Output: 192-d
 * L2-normalized embedding. Includes a simple eye-aligned similarity crop using ML Kit landmarks.
 */
public class FaceEmbedder {
    private static final String TAG = "SmartAlbumFace";
    public static final int SIZE = 112;
    public static final int EMBEDDING_DIM = 192;

    private final Interpreter interpreter;
    private final ByteBuffer inputBuffer;
    private final ByteBuffer outputBuffer;
    private final Bitmap cropBitmap;
    private final Canvas cropCanvas;
    private final Paint cropPaint;

    public FaceEmbedder(Context context) throws IOException {
        byte[] model = readAsset(context, "mobilefacenet.tflite");
        ByteBuffer modelBuffer = ByteBuffer.allocateDirect(model.length).order(ByteOrder.nativeOrder());
        modelBuffer.put(model);
        modelBuffer.rewind();
        Interpreter.Options options = new Interpreter.Options();
        options.setNumThreads(2);
        interpreter = new Interpreter(modelBuffer, options);
        inputBuffer = ByteBuffer.allocateDirect(1 * SIZE * SIZE * 3 * 4).order(ByteOrder.nativeOrder());
        outputBuffer = ByteBuffer.allocateDirect(EMBEDDING_DIM * 4).order(ByteOrder.nativeOrder());
        cropBitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        cropCanvas = new Canvas(cropBitmap);
        cropPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    }

    private static byte[] readAsset(Context context, String name) throws IOException {
        try (InputStream in = context.getAssets().open(name);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }

    /**
     * Returns the aligned crop owned by this object. Callers must copy() before persisting it,
     * or simply pass it to embed()/saveCrop().
     */
    public Bitmap align(Bitmap source, Face face) {
        Rect box = face.getBoundingBox();
        FaceLandmark left = face.getLandmark(FaceLandmark.LEFT_EYE);
        FaceLandmark right = face.getLandmark(FaceLandmark.RIGHT_EYE);
        Matrix matrix = new Matrix();
        float targetMidX = 56f;
        float targetMidY = 47f;
        boolean eyeAligned = false;
        if (left != null && right != null && left.getPosition() != null && right.getPosition() != null) {
            PointF a = left.getPosition();
            PointF b = right.getPosition();
            if (a.x > b.x) {
                PointF swap = a;
                a = b;
                b = swap;
            }
            float dx = b.x - a.x;
            float dy = b.y - a.y;
            float ipd = (float) Math.hypot(dx, dy);
            float angleDeg = (float) Math.toDegrees(Math.atan2(dy, dx));
            if (ipd >= 6f && Math.abs(angleDeg) < 75f) {
                float cropSize = Math.max(ipd / 0.34f, Math.max(box.width(), box.height()) * 1.05f);
                float scale = SIZE / cropSize;
                matrix.postTranslate(-(a.x + b.x) / 2f, -(a.y + b.y) / 2f);
                matrix.postRotate(-angleDeg);
                matrix.postScale(scale, scale);
                matrix.postTranslate(targetMidX, targetMidY);
                eyeAligned = true;
            }
        }
        if (!eyeAligned) {
            float cropSize = Math.max(box.width(), box.height()) * 1.28f;
            if (cropSize < 8f) {
                cropSize = Math.max(source.getWidth(), source.getHeight()) * 0.25f;
            }
            float scale = SIZE / Math.max(cropSize, 1f);
            matrix.postTranslate(-box.exactCenterX(), -box.exactCenterY());
            matrix.postScale(scale, scale);
            matrix.postTranslate(56f, 56f);
        }
        cropCanvas.save();
        cropCanvas.drawColor(Color.BLACK);
        cropCanvas.drawBitmap(source, matrix, cropPaint);
        cropCanvas.restore();
        return cropBitmap;
    }

    public float[] embed(Bitmap aligned112) {
        if (aligned112.getWidth() != SIZE || aligned112.getHeight() != SIZE) {
            throw new IllegalArgumentException("expected 112x112 aligned face");
        }
        int[] pixels = new int[SIZE * SIZE];
        aligned112.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE);
        inputBuffer.position(0);
        FloatBuffer floats = inputBuffer.asFloatBuffer();
        floats.rewind();
        for (int pixel : pixels) {
            int r = (pixel >> 16) & 0xFF;
            int g = (pixel >> 8) & 0xFF;
            int b = pixel & 0xFF;
            floats.put((r - 128f) / 128f);
            floats.put((g - 128f) / 128f);
            floats.put((b - 128f) / 128f);
        }
        floats.rewind();
        inputBuffer.position(0);
        outputBuffer.position(0);
        interpreter.run(inputBuffer, outputBuffer);
        outputBuffer.position(0);
        FloatBuffer out = outputBuffer.asFloatBuffer();
        float[] raw = new float[EMBEDDING_DIM];
        out.rewind();
        out.get(raw);
        return FaceClusterer.normalize(raw);
    }

    public byte[] encodeJpeg(Bitmap aligned112) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
        aligned112.compress(Bitmap.CompressFormat.JPEG, 90, out);
        return out.toByteArray();
    }

    public void close() {
        try {
            interpreter.close();
        } catch (RuntimeException e) {
            Log.w(TAG, "interpreter close", e);
        }
    }
}
