package nl.wouterbrozius.launcher;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;

/**
 * Pages side by side, in a loop: after the last one comes the first. Swiping only moves the
 * pages (no measuring or drawing again), which keeps it smooth whatever is on them.
 */
final class LoopPager extends ViewGroup {
    interface Listener {
        void onPage(int page);
        void onMove(float position);
        /** A swipe up that nothing on the page can scroll for. */
        boolean onSwipeUp(int page);
    }

    private final int slop, flingSpeed, pull;
    private Listener listener;
    /** Where we are, in pages. 1.5 is halfway between the second and the third. */
    private float position;
    private int page, from;
    private float downX, downY, lastX;
    private boolean dragging, ignoring;
    private VelocityTracker speed;
    private ValueAnimator animator;

    LoopPager(Context context) {
        super(context);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        flingSpeed = Ui.dp(context, 250);
        pull = Ui.dp(context, 40);
    }

    void setListener(Listener listener) { this.listener = listener; }
    int page() { return page; }

    @Override
    protected void onMeasure(int width, int height) {
        int w = MeasureSpec.getSize(width), h = MeasureSpec.getSize(height);
        setMeasuredDimension(w, h);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).layout(0, 0, r - l, b - t);
        place();
    }

    private void place() {
        int count = getChildCount();
        for (int i = 0; i < count; i++) {
            float away = i - position;
            away -= count * Math.round(away / count); // the short way round
            View child = getChildAt(i);
            child.setTranslationX(away * getWidth());
            child.setVisibility(Math.abs(away) < 1 ? VISIBLE : INVISIBLE);
        }
        if (listener != null) listener.onMove(position);
    }

    void go(int target, boolean smoothly) {
        int count = getChildCount();
        float away = target - position;
        away -= count * Math.round(away / count);
        if (smoothly && getWidth() > 0) settle(position + away, 0);
        else {
            stop();
            position = target;
            arrive();
        }
    }

    private void stop() {
        if (animator != null) {
            animator.removeAllListeners();
            animator.cancel();
            animator = null;
        }
    }

    private void settle(float target, float velocity) {
        stop();
        float distance = Math.abs(target - position) * getWidth();
        long time = velocity == 0 ? 260 : (long) Math.max(140, Math.min(300, 2500 * distance / Math.abs(velocity)));
        animator = ValueAnimator.ofFloat(position, target).setDuration(time);
        animator.setInterpolator(new DecelerateInterpolator(1.7f));
        animator.addUpdateListener(a -> {
            position = (float) a.getAnimatedValue();
            place();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator a) {
                animator = null;
                arrive();
            }
        });
        animator.start();
    }

    private void arrive() {
        int now = Math.floorMod(Math.round(position), getChildCount());
        position = now;
        place();
        if (now != page) {
            page = now;
            if (listener != null) listener.onPage(now);
        }
    }

    // ---------- Touch ----------
    private void down(MotionEvent e) {
        downX = lastX = e.getX();
        downY = e.getY();
        ignoring = false;
        if (speed != null) speed.recycle();
        speed = VelocityTracker.obtain();
        speed.addMovement(e);
        // Touching a moving page catches it.
        dragging = animator != null;
        from = Math.round(position);
        stop();
    }

    /** Decides whether this touch is a swipe between pages, a swipe up, or not for us. */
    private boolean watch(MotionEvent e) {
        if (dragging || ignoring) return dragging;
        float dx = e.getX() - downX, dy = e.getY() - downY;
        if (getChildCount() > 1 && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.2f) {
            dragging = true;
            lastX = e.getX();
            getParent().requestDisallowInterceptTouchEvent(true);
        } else if (dy < -pull && listener != null && listener.onSwipeUp(page)) {
            ignoring = true;
            return true;
        } else if (dy > slop * 2) {
            ignoring = true;
        }
        return dragging;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> down(e);
            case MotionEvent.ACTION_MOVE -> {
                if (speed != null) speed.addMovement(e);
                return watch(e);
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> release(0);
            default -> { }
        }
        return dragging;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (speed != null) speed.addMovement(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE -> {
                if (watch(e) && dragging) {
                    position = Math.max(from - 1, Math.min(from + 1, position - (e.getX() - lastX) / Math.max(1, getWidth())));
                    lastX = e.getX();
                    place();
                }
            }
            case MotionEvent.ACTION_UP -> {
                float v = 0;
                if (speed != null) {
                    speed.computeCurrentVelocity(1000);
                    v = speed.getXVelocity();
                }
                release(v);
            }
            case MotionEvent.ACTION_CANCEL -> release(0);
            default -> { }
        }
        return true;
    }

    private void release(float velocity) {
        if (dragging) {
            dragging = false;
            float target = Math.round(position);
            if (Math.abs(velocity) > flingSpeed) target = (float) (velocity < 0 ? Math.floor(position) + 1 : Math.ceil(position) - 1);
            settle(Math.max(from - 1, Math.min(from + 1, target)), velocity);
        }
        if (speed != null) {
            speed.recycle();
            speed = null;
        }
    }
}
