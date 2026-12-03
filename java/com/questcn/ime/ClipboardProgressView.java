package com.questcn.ime;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * 剪切板用量圆环：深灰底环 + 白色进度弧。
 * 进度从 12 点方向逆时针展开，百分比过小时保留一小段可见弧。
 */
class ClipboardProgressView extends View {
    private static final int SIZE_DP = 16;
    private static final float STROKE_DP = 4f;
    private static final int TRACK_COLOR = 0xFF3A3A3A;
    private static final int ARC_COLOR = 0xFFF2F2F2;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private int used;
    private int total;
    private final float density;

    ClipboardProgressView(Context context, int used, int total) {
        super(context);
        this.used = used;
        this.total = total;
        density = context.getResources().getDisplayMetrics().density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    /** 按 which 条数 / 上限的真实比例更新圆环。 */
    void setProgress(int used, int total) {
        if (this.used == used && this.total == total) {
            return;
        }
        this.used = used;
        this.total = total;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(dp(SIZE_DP), dp(SIZE_DP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight());
        float stroke = STROKE_DP * density;
        float inset = stroke / 2f;
        rect.set(inset, inset, size - inset, size - inset);
        paint.setStrokeWidth(stroke);

        paint.setColor(TRACK_COLOR);
        canvas.drawOval(rect, paint);

        float fraction = total <= 0 ? 0f : Math.min(1f, used / (float) total);
        float sweep = fraction * 360f;
        if (sweep > 0f) {
            paint.setColor(ARC_COLOR);
            // 从 12 点（270°）逆时针展开，按真实占比绘制。
            canvas.drawArc(rect, 270f, -sweep, false, paint);
        }
    }

    private int dp(float value) {
        return Math.round(value * density);
    }
}
