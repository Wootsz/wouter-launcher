package nl.wouterbrozius.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Shows which page this is. */
final class Dots extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int count;
    private float position;

    Dots(Context context, int count) {
        super(context);
        this.count = count;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void move(float position) {
        this.position = position;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int gap = Ui.dp(getContext(), 14);
        float radius = Ui.dp(getContext(), 2.5f), left = getWidth() / 2f - gap * (count - 1) / 2f;
        for (int i = 0; i < count; i++) {
            float away = i - position;
            away = Math.abs(away - count * Math.round(away / count));
            paint.setColor(Theme.ink);
            paint.setAlpha(Math.round(70 + 185 * Math.max(0, 1 - away)));
            canvas.drawCircle(left + i * gap, getHeight() / 2f, radius, paint);
        }
    }
}
