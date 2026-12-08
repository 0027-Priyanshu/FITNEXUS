package com.example.fitnexus.ui.chart;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.example.fitnexus.R;
import java.util.ArrayList;
import java.util.List;

/**
 * Clean rounded horizontal stacked ratio bar for membership and attendance breakdowns.
 */
public class HorizontalRatioBarView extends View {

    public static class Segment {
        public final float value;
        @ColorInt
        public final int color;

        public Segment(float value, @ColorInt int color) {
            this.value = Math.max(0f, value);
            this.color = color;
        }
    }

    private final List<Segment> segments = new ArrayList<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final RectF fullRect = new RectF();
    private final RectF segRect = new RectF();

    public HorizontalRatioBarView(Context context) {
        super(context);
        init(context);
    }

    public HorizontalRatioBarView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public HorizontalRatioBarView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        bgPaint.setColor(ContextCompat.getColor(context, R.color.stroke_subtle));
        bgPaint.setStyle(Paint.Style.FILL);
        paint.setStyle(Paint.Style.FILL);
    }

    public void setSegments(@Nullable List<Segment> newSegments) {
        segments.clear();
        if (newSegments != null) {
            segments.addAll(newSegments);
        }
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float radius = h / 2f;
        fullRect.set(0f, 0f, w, h);

        clipPath.reset();
        clipPath.addRoundRect(fullRect, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clipPath);
        canvas.drawRect(fullRect, bgPaint);

        float total = 0f;
        for (Segment s : segments) {
            total += s.value;
        }
        if (total > 0f) {
            float x = 0f;
            for (Segment s : segments) {
                if (s.value <= 0f) {
                    continue;
                }
                float segWidth = (s.value / total) * w;
                paint.setColor(s.color);
                segRect.set(x, 0f, x + segWidth, h);
                canvas.drawRect(segRect, paint);
                x += segWidth;
            }
        }
        canvas.restore();
    }
}
