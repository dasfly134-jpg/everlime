package everlimetests.ru;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/**
 * Обрезка содержимого в круг (видео-кружок как в Telegram).
 */
public class CircleClipLayout extends FrameLayout {

    private final Path clipPath = new Path();
    private final RectF rect = new RectF();

    public CircleClipLayout(Context context) {
        super(context);
        init();
    }

    public CircleClipLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public CircleClipLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setWillNotDraw(false);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        clipPath.reset();
        rect.set(0, 0, w, h);
        clipPath.addOval(rect, Path.Direction.CW);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        int save = canvas.save();
        canvas.clipPath(clipPath);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(save);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
    }
}
