package io.dsh.smartalbum;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * Lightweight pinch-zoom / double-tap / pan image view. When the photo is at fit-to-screen zoom,
 * horizontal drags rubber-band and a left/right swipe asks the viewer to move to the adjacent
 * photo. Once zoomed in, horizontal drags pan the enlarged image instead, so the two gestures do
 * not fight each other.
 */
public class ZoomImageView extends View {
    public interface OnHorizontalSwipeListener {
        /** direction +1 = next photo (finger moved left), -1 = previous photo. Return true if accepted. */
        boolean onHorizontalSwipe(int direction);
    }

    private final Matrix matrix = new Matrix();
    private final float[] values = new float[9];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private final float dismissDistance;
    private final float flingVelocity;

    private Bitmap bitmap;
    private float baseScale = 1f;
    private float currentScale = 1f;
    private boolean fitted;

    private OnHorizontalSwipeListener swipeListener;
    private boolean canSwipeNext = true;
    private boolean canSwipePrevious = true;
    private float swipeOffsetX;
    private boolean horizontalDrag;
    private boolean animatingSwipe;
    private int pendingDirection;
    private float flingVelocityX;
    private ValueAnimator swipeAnimator;

    public ZoomImageView(Context context) {
        super(context);
        float density = context.getResources().getDisplayMetrics().density;
        dismissDistance = 68f * density;
        flingVelocity = 850f * density;
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                zoomBy(detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                return true;
            }
        });
        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
                if (animatingSwipe || bitmap == null || !fitted) {
                    return true;
                }
                if (scaleDetector.isInProgress() || currentScale > baseScale * 1.01f) {
                    if (horizontalDrag) {
                        horizontalDrag = false;
                        swipeOffsetX = 0f;
                        invalidate();
                    }
                    panBy(-distanceX, -distanceY);
                    return true;
                }
                if (!horizontalDrag) {
                    if (Math.abs(distanceX) > Math.abs(distanceY)) {
                        horizontalDrag = true;
                        flingVelocityX = 0f;
                    } else {
                        return true;
                    }
                }
                float delta = -distanceX;
                float candidate = swipeOffsetX + delta;
                if ((candidate < 0f && !canSwipeNext) || (candidate > 0f && !canSwipePrevious)) {
                    delta *= 0.28f;
                }
                float max = Math.max(1f, getWidth()) * 0.72f;
                swipeOffsetX = Math.max(-max, Math.min(max, swipeOffsetX + delta));
                invalidate();
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (horizontalDrag) {
                    flingVelocityX = velocityX;
                    return true;
                }
                return false;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (animatingSwipe) {
                    return true;
                }
                if (currentScale > baseScale * 1.5f) {
                    fit();
                } else {
                    zoomBy((baseScale * 2.6f) / Math.max(currentScale, 0.0001f), e.getX(), e.getY());
                }
                return true;
            }
        });
        setBackgroundColor(0xFF000000);
        setFocusable(true);
    }

    public ZoomImageView(Context context, AttributeSet attrs) {
        this(context);
    }

    public void setOnHorizontalSwipeListener(OnHorizontalSwipeListener listener) {
        swipeListener = listener;
    }

    public void setSwipeAvailability(boolean canPrevious, boolean canNext) {
        canSwipePrevious = canPrevious;
        canSwipeNext = canNext;
    }

    public void setBitmap(Bitmap newBitmap) {
        cancelSwipeAnimation();
        pendingDirection = 0;
        horizontalDrag = false;
        swipeOffsetX = 0f;
        if (bitmap != null && bitmap != newBitmap && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
        bitmap = newBitmap;
        fitted = false;
        fit();
        invalidate();
    }

    /** Cancels any in-flight swipe translation while the next photo decodes. */
    public void prepareForLoad() {
        cancelSwipeAnimation();
        pendingDirection = 0;
        horizontalDrag = false;
        swipeOffsetX = 0f;
        invalidate();
    }

    public Bitmap getBitmap() {
        return bitmap;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        fit();
    }

    private void fit() {
        if (bitmap == null || bitmap.isRecycled() || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        float vw = getWidth();
        float vh = getHeight();
        float scale = Math.min(vw / bitmap.getWidth(), vh / bitmap.getHeight());
        baseScale = scale;
        currentScale = scale;
        matrix.reset();
        matrix.setScale(scale, scale);
        matrix.postTranslate((vw - bitmap.getWidth() * scale) / 2f, (vh - bitmap.getHeight() * scale) / 2f);
        fitted = true;
        invalidate();
    }

    private void zoomBy(float factor, float focusX, float focusY) {
        if (!fitted || bitmap == null) {
            return;
        }
        float target = Math.max(baseScale, Math.min(baseScale * 7f, currentScale * factor));
        float applied = target / currentScale;
        if (Math.abs(applied - 1f) < 0.0005f) {
            return;
        }
        matrix.postScale(applied, applied, focusX, focusY);
        currentScale = target;
        constrain();
        invalidate();
    }

    private void panBy(float dx, float dy) {
        if (!fitted || bitmap == null || currentScale <= baseScale * 1.001f) {
            return;
        }
        matrix.postTranslate(dx, dy);
        constrain();
        invalidate();
    }

    private void constrain() {
        if (bitmap == null) {
            return;
        }
        matrix.getValues(values);
        currentScale = values[Matrix.MSCALE_X];
        float dw = bitmap.getWidth() * currentScale;
        float dh = bitmap.getHeight() * currentScale;
        float vw = getWidth();
        float vh = getHeight();
        float tx = values[Matrix.MTRANS_X];
        float ty = values[Matrix.MTRANS_Y];
        if (dw <= vw) {
            tx = (vw - dw) / 2f;
        } else {
            tx = Math.min(0f, Math.max(vw - dw, tx));
        }
        if (dh <= vh) {
            ty = (vh - dh) / 2f;
        } else {
            ty = Math.min(0f, Math.max(vh - dh, ty));
        }
        values[Matrix.MTRANS_X] = tx;
        values[Matrix.MTRANS_Y] = ty;
        matrix.setValues(values);
    }

    private void finishHorizontalDrag() {
        horizontalDrag = false;
        float offset = swipeOffsetX;
        int direction = 0;
        if (offset <= -dismissDistance || (flingVelocityX <= -flingVelocity && offset < -dismissDistance * 0.25f)) {
            direction = 1;
        } else if (offset >= dismissDistance || (flingVelocityX >= flingVelocity && offset > dismissDistance * 0.25f)) {
            direction = -1;
        }
        if ((direction > 0 && !canSwipeNext) || (direction < 0 && !canSwipePrevious)) {
            direction = 0;
        }
        if (direction != 0 && swipeListener != null) {
            animateSwipeOut(direction);
        } else {
            springBack();
        }
    }

    private void animateSwipeOut(int direction) {
        cancelSwipeAnimation();
        pendingDirection = direction;
        animatingSwipe = true;
        float edge = Math.max(1f, getWidth()) * 1.08f;
        float target = direction > 0 ? -edge : edge;
        swipeAnimator = ValueAnimator.ofFloat(swipeOffsetX, target);
        swipeAnimator.setDuration(165L);
        swipeAnimator.setInterpolator(new DecelerateInterpolator());
        swipeAnimator.addUpdateListener(a -> {
            swipeOffsetX = (float) a.getAnimatedValue();
            invalidate();
        });
        swipeAnimator.addListener(new SimpleAnimatorListener() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (animation != swipeAnimator) {
                    return;
                }
                swipeAnimator = null;
                if (!animatingSwipe) {
                    return;
                }
                animatingSwipe = false;
                int dir = pendingDirection;
                pendingDirection = 0;
                if (dir != 0) {
                    boolean accepted = swipeListener != null && swipeListener.onHorizontalSwipe(dir);
                    if (!accepted) {
                        springBack();
                    }
                }
            }
        });
        swipeAnimator.start();
    }

    private void springBack() {
        if (Math.abs(swipeOffsetX) < 0.5f) {
            swipeOffsetX = 0f;
            invalidate();
            return;
        }
        cancelSwipeAnimation();
        pendingDirection = 0;
        animatingSwipe = true;
        swipeAnimator = ValueAnimator.ofFloat(swipeOffsetX, 0f);
        swipeAnimator.setDuration(180L);
        swipeAnimator.setInterpolator(new DecelerateInterpolator());
        swipeAnimator.addUpdateListener(a -> {
            swipeOffsetX = (float) a.getAnimatedValue();
            invalidate();
        });
        swipeAnimator.addListener(new SimpleAnimatorListener() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (animation == swipeAnimator) {
                    swipeAnimator = null;
                    animatingSwipe = false;
                    swipeOffsetX = 0f;
                    invalidate();
                }
            }
        });
        swipeAnimator.start();
    }

    private void cancelSwipeAnimation() {
        animatingSwipe = false;
        if (swipeAnimator != null) {
            ValueAnimator old = swipeAnimator;
            swipeAnimator = null;
            old.cancel();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap != null && !bitmap.isRecycled()) {
            if (swipeOffsetX != 0f) {
                canvas.save();
                canvas.translate(swipeOffsetX, 0f);
                canvas.drawBitmap(bitmap, matrix, paint);
                canvas.restore();
            } else {
                canvas.drawBitmap(bitmap, matrix, paint);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (animatingSwipe) {
                cancelSwipeAnimation();
                pendingDirection = 0;
                swipeOffsetX = 0f;
                invalidate();
            }
            flingVelocityX = 0f;
        }
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (horizontalDrag) {
                if (action == MotionEvent.ACTION_CANCEL) {
                    horizontalDrag = false;
                    springBack();
                } else {
                    finishHorizontalDrag();
                }
            }
        }
        return true;
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelSwipeAnimation();
        super.onDetachedFromWindow();
    }

    private static class SimpleAnimatorListener implements android.animation.Animator.AnimatorListener {
        @Override
        public void onAnimationStart(android.animation.Animator animation) {
        }

        @Override
        public void onAnimationEnd(android.animation.Animator animation) {
        }

        @Override
        public void onAnimationCancel(android.animation.Animator animation) {
        }

        @Override
        public void onAnimationRepeat(android.animation.Animator animation) {
        }
    }
}
