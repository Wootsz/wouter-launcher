package nl.wouterbrozius.launcher;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.Consumer;

/**
 * One item of a to-do list. Tap it to tick it; swipe its text sideways to remove it. Only a swipe
 * that starts on the text itself is for the item: anywhere else it turns the page.
 */
final class TodoRow extends FrameLayout {
    interface Owner {
        /** The row starts or stops moving. Meanwhile the list must not be drawn again. */
        void moving(boolean on);
        void ticked(TodoRow row);
        void swipedAway(TodoRow row);
    }

    final String todo, text;
    private final Owner owner;
    private final LinearLayout inside;
    private final TextView box;
    private final Struck words;
    private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String remove;
    private final int slop;
    private boolean done, leaving, onWords, swiping, far;
    private float downX, downY, start, enough;
    private VelocityTracker speed;
    private ValueAnimator ticking;

    TodoRow(Context c, String todo, TodoText.Item item, Owner owner) {
        super(c);
        this.todo = todo;
        this.owner = owner;
        text = item.text();
        done = item.done();
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        remove = c.getString(R.string.remove);
        hint.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 14, getResources().getDisplayMetrics()));
        setWillNotDraw(false);
        setBackground(Theme.press(c));
        inside = new LinearLayout(c);
        inside.setGravity(Gravity.CENTER_VERTICAL);
        inside.setMinimumHeight(Ui.dp(c, 54));
        box = Ui.text(c, "", 22, Theme.ink);
        inside.addView(box, new LinearLayout.LayoutParams(Ui.dp(c, 36), -2));
        words = new Struck(c);
        words.setText(text);
        words.setTextSize(18);
        inside.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        addView(inside, new LayoutParams(-1, -2));
        words.struck = done ? 1 : 0;
        look();
        setOnClickListener(v -> { if (!leaving) tick(); });
    }

    boolean done() { return done; }

    private void look() {
        int colour = (int) new ArgbEvaluator().evaluate(words.struck, Theme.ink, Theme.soft);
        box.setText(done ? "☑" : "☐");
        box.setTextColor(colour);
        words.setTextColor(colour);
        words.invalidate();
        setContentDescription(text);
        setStateDescription(done ? "☑" : "☐");
    }

    /** Moves from one value to another; the owner leaves the list alone until it is there. */
    private ValueAnimator move(float from, float to, long time, Consumer<Float> step, Runnable then) {
        owner.moving(true);
        ValueAnimator a = ValueAnimator.ofFloat(from, to).setDuration(time);
        a.setInterpolator(new DecelerateInterpolator(1.5f));
        a.addUpdateListener(x -> step.accept((float) x.getAnimatedValue()));
        a.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator x) { cancelled = true; }
            @Override public void onAnimationEnd(Animator x) {
                if (!cancelled && then != null) then.run(); // may start the next move
                owner.moving(false);
            }
        });
        a.start();
        return a;
    }

    // ---------- Ticking ----------
    private void tick() {
        if (ticking != null) ticking.cancel();
        done = !done;
        performHapticFeedback(done ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.CLOCK_TICK);
        float from = words.struck, to = done ? 1 : 0;
        ticking = move(from, to, 260, at -> {
            words.struck = at;
            float way = to == from ? 1 : (at - from) / (to - from);
            float size = 1 + 0.25f * (float) Math.sin(Math.PI * way); // the box jumps a little
            box.setPivotX(box.getHeight() / 3f);
            box.setPivotY(box.getHeight() / 2f);
            box.setScaleX(size);
            box.setScaleY(size);
            look();
        }, () -> ticking = null);
        owner.ticked(this);
    }

    // ---------- Coming and going ----------
    /** Closes the gap, so that what is below moves up. */
    void fold(Runnable then) {
        leaving = true;
        float seen = inside.getAlpha();
        int full = getHeight();
        move(1, 0, 200, at -> {
            height(Math.round(full * at));
            inside.setAlpha(seen * at);
        }, then);
    }

    private void height(int h) {
        getLayoutParams().height = h;
        requestLayout();
    }

    /** Slides the text away, to the side it was going, and closes the gap. */
    void slideAway(Runnable then) {
        leaving = true;
        float from = inside.getTranslationX();
        move(from, from < 0 ? -getWidth() : getWidth(), 180, this::slide, () -> fold(then));
    }

    void unfold(int width) {
        inside.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED);
        int full = inside.getMeasuredHeight();
        height(0);
        move(0, 1, 220, at -> {
            height(Math.round(full * at));
            inside.setAlpha(at);
        }, () -> height(LayoutParams.WRAP_CONTENT));
    }

    private void slide(float x) {
        inside.setTranslationX(x);
        inside.setAlpha(1 - Math.min(1, Math.abs(x) / Math.max(1, getWidth())));
        invalidate();
    }

    /** Behind the text that moves away it says what will happen, brighter once letting go does it. */
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float x = inside.getTranslationX(), width = hint.measureText(remove);
        if (x == 0 || leaving && !swiping) return;
        hint.setColor(far ? Theme.ink : Theme.soft);
        hint.setAlpha((int) (255 * Math.max(0, Math.min(1, (Math.abs(x) - width) / Ui.dp(getContext(), 24))))); // once there is room
        canvas.drawText(remove, x > 0 ? 0 : getWidth() - width, getHeight() / 2f - (hint.ascent() + hint.descent()) / 2, hint);
    }

    // ---------- Swiping ----------
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (leaving) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                downX = e.getX();
                downY = e.getY();
                onWords = words.has(downX - inside.getLeft() - words.getLeft());
                if (onWords) {
                    // Until it is clear where this goes, neither the pages nor the list may take it.
                    getParent().requestDisallowInterceptTouchEvent(true);
                    speed = VelocityTracker.obtain();
                }
            }
            case MotionEvent.ACTION_MOVE -> {
                float dx = e.getX() - downX, dy = e.getY() - downY;
                if (onWords && !swiping) {
                    if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) begin(e, dx);
                    else if (Math.abs(dy) > slop) { // scrolling
                        onWords = false;
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                }
                if (swiping) {
                    speed.addMovement(e);
                    slide(e.getX() - start);
                    boolean now = Math.abs(e.getX() - start) > enough;
                    if (now != far) {
                        far = now;
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    }
                }
            }
            default -> { }
        }
        if (speed != null && !swiping) speed.addMovement(e);
        if (!swiping) {
            boolean used = super.onTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) forget();
            return used;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_UP) release(false);
        else if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) release(true);
        return true;
    }

    private void begin(MotionEvent e, float dx) {
        swiping = true;
        owner.moving(true);
        start = downX + Math.signum(dx) * slop; // so the text doesn't jump
        // Text near the edge of the screen has less room to go there.
        float room = dx > 0 ? getResources().getDisplayMetrics().widthPixels - e.getRawX() + dx : e.getRawX() - dx;
        enough = Math.min(Ui.dp(getContext(), 120), Math.max(Ui.dp(getContext(), 40), room * 0.55f));
        MotionEvent cancel = MotionEvent.obtain(e);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        super.onTouchEvent(cancel); // it is no tap any more
        cancel.recycle();
    }

    private void release(boolean cancelled) {
        speed.computeCurrentVelocity(1000);
        float x = inside.getTranslationX(), v = speed.getXVelocity();
        boolean flung = Math.abs(v) > Ui.dp(getContext(), 500) && Math.signum(v) == Math.signum(x) && Math.abs(x) > Ui.dp(getContext(), 24);
        boolean back = Math.abs(v) > Ui.dp(getContext(), 500) && Math.signum(v) != Math.signum(x);
        if (!cancelled && !back && (far || flung)) owner.swipedAway(this);
        else move(x, 0, 200, this::slide, null);
        swiping = far = false;
        forget();
        owner.moving(false);
    }

    private void forget() {
        onWords = false;
        if (speed != null) speed.recycle();
        speed = null;
    }

    /** Text with a line through it, that can be partly there. */
    private static final class Struck extends TextView {
        float struck;

        Struck(Context c) { super(c); }

        /** Whether there is text at this distance from the left; a finger may be a little beside it. */
        boolean has(float x) {
            Layout layout = getLayout();
            if (layout == null) return false;
            float width = 0;
            for (int i = 0; i < layout.getLineCount(); i++) width = Math.max(width, layout.getLineWidth(i));
            return x >= 0 && x <= width + Ui.dp(getContext(), 12);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            Layout layout = getLayout();
            if (struck == 0 || layout == null) return;
            Paint paint = getPaint();
            float all = 0, thick = paint.getStrokeWidth();
            for (int i = 0; i < layout.getLineCount(); i++) all += layout.getLineWidth(i);
            float left = all * struck;
            paint.setStrokeWidth(Math.max(1, getTextSize() / 16));
            for (int i = 0; i < layout.getLineCount() && left > 0; i++) {
                float from = layout.getLineLeft(i) + getTotalPaddingLeft(), y = layout.getLineBaseline(i) + getTotalPaddingTop() - getTextSize() * 0.27f;
                canvas.drawLine(from, y, from + Math.min(left, layout.getLineWidth(i)), y, paint);
                left -= layout.getLineWidth(i);
            }
            paint.setStrokeWidth(thick);
        }
    }
}
