package app.hitomi.core.widget;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.PathInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.hippo.android.resource.AttrResources;

/** Rounded indeterminate bottom track bar shown while loading more rows. */
public class TrackLoadingBar extends View {

    private static final long CYCLE_DURATION_MS = 1250L;
    private static final long FADE_DURATION_MS = 140L;
    private static final int TRACK_ALPHA = 56;
    private static final int FALLBACK_ACCENT = 0xFFD57E79;

    private final Paint mTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mTrackRect = new RectF();
    private final RectF mBarRect = new RectF();

    @Nullable
    private ValueAnimator mAnimator;
    private float mFraction;
    private boolean mTargetVisible;

    public TrackLoadingBar(Context context) {
        super(context);
        init(context);
    }

    public TrackLoadingBar(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public TrackLoadingBar(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        int accent = AttrResources.getAttrColor(context, androidx.appcompat.R.attr.colorPrimary);
        if (accent == 0) {
            accent = FALLBACK_ACCENT;
        }
        mBarPaint.setColor(accent);
        mBarPaint.setStyle(Paint.Style.FILL);
        mTrackPaint.setColor(Color.argb(
                TRACK_ALPHA,
                Color.red(accent),
                Color.green(accent),
                Color.blue(accent)));
        mTrackPaint.setStyle(Paint.Style.FILL);
        mTargetVisible = getVisibility() == VISIBLE;
    }

    public void setLoading(boolean loading) {
        if (mTargetVisible == loading) {
            if (loading && getVisibility() == VISIBLE) {
                startAnimationIfNeeded();
            }
            return;
        }
        mTargetVisible = loading;
        animate().cancel();
        if (loading) {
            if (getVisibility() != VISIBLE) {
                setAlpha(0f);
                setVisibility(VISIBLE);
            }
            startAnimationIfNeeded();
            animate().alpha(1f).setDuration(FADE_DURATION_MS).setListener(null).start();
        } else {
            if (getVisibility() != VISIBLE) {
                stopAnimation();
                return;
            }
            animate().alpha(0f).setDuration(FADE_DURATION_MS)
                    .setListener(new AnimatorListenerAdapter() {
                        private boolean mCancelled;

                        @Override
                        public void onAnimationCancel(Animator animation) {
                            mCancelled = true;
                        }

                        @Override
                        public void onAnimationEnd(Animator animation) {
                            if (!mCancelled && !mTargetVisible) {
                                stopAnimation();
                                setVisibility(GONE);
                                setAlpha(1f);
                            }
                        }
                    }).start();
        }
    }

    private void startAnimationIfNeeded() {
        if (mAnimator != null) {
            if (!mAnimator.isRunning()) {
                mAnimator.start();
            }
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(CYCLE_DURATION_MS);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
        animator.addUpdateListener(a -> {
            mFraction = (float) a.getAnimatedValue();
            postInvalidateOnAnimation();
        });
        mAnimator = animator;
        animator.start();
    }

    private void stopAnimation() {
        if (mAnimator != null) {
            mAnimator.cancel();
            mAnimator = null;
        }
        mFraction = 0f;
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && mTargetVisible) {
            startAnimationIfNeeded();
        } else if (visibility != VISIBLE) {
            stopAnimation();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (mTargetVisible && getVisibility() == VISIBLE) {
            startAnimationIfNeeded();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        animate().cancel();
        stopAnimation();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) {
            return;
        }
        float radius = h / 2f;
        mTrackRect.set(0f, 0f, w, h);
        canvas.drawRoundRect(mTrackRect, radius, radius, mTrackPaint);

        // Mirrors the preview keyframes: (-0.35, 0.32) -> (0.45, 0.48) -> (1.00, 0.22).
        float t = mFraction;
        float leftFrac;
        float widthFrac;
        if (t <= 0.55f) {
            float k = t / 0.55f;
            leftFrac = -0.35f + 0.80f * k;
            widthFrac = 0.32f + 0.16f * k;
        } else {
            float k = (t - 0.55f) / 0.45f;
            leftFrac = 0.45f + 0.55f * k;
            widthFrac = 0.48f - 0.26f * k;
        }
        float left = Math.max(0f, leftFrac * w);
        float right = Math.min(w, (leftFrac + widthFrac) * w);
        if (right > left) {
            mBarRect.set(left, 0f, right, h);
            canvas.drawRoundRect(mBarRect, radius, radius, mBarPaint);
        }
    }
}
