package com.example.fitnexus.ui.chart;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.example.fitnexus.R;
import com.example.fitnexus.util.IndianFormatters;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Custom responsive Canvas chart rendering Gross Revenue bars and Net Revenue
 * emerald trend curve with Indian rupee (₹) axis ticks and tap-to-inspect points.
 */
public class RevenueTrendChartView extends View {

    public static class ChartPoint {
        public final String key;
        public final String shortLabel;
        public final String fullLabel;
        public final BigDecimal grossValue;
        public final BigDecimal netValue;
        public final int transactionCount;

        public ChartPoint(
                String key,
                String shortLabel,
                String fullLabel,
                BigDecimal grossValue,
                BigDecimal netValue,
                int transactionCount) {
            this.key = key;
            this.shortLabel = shortLabel;
            this.fullLabel = fullLabel;
            this.grossValue = grossValue != null ? grossValue : BigDecimal.ZERO;
            this.netValue = netValue != null ? netValue : BigDecimal.ZERO;
            this.transactionCount = transactionCount;
        }
    }

    public interface OnPointSelectedListener {
        void onPointSelected(ChartPoint point);
    }

    private final List<ChartPoint> points = new ArrayList<>();
    private int selectedIndex = -1;
    private OnPointSelectedListener listener;

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axisTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path linePath = new Path();
    private final Path fillPath = new Path();
    private final RectF barRect = new RectF();

    private final float[] pointXs = new float[256];
    private float density;

    public RevenueTrendChartView(Context context) {
        super(context);
        init(context);
    }

    public RevenueTrendChartView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public RevenueTrendChartView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = getResources().getDisplayMetrics().density;

        gridPaint.setColor(ContextCompat.getColor(context, R.color.chart_grid));
        gridPaint.setStrokeWidth(1f * density);

        axisTextPaint.setColor(ContextCompat.getColor(context, R.color.text_muted));
        axisTextPaint.setTextSize(11f * density);

        barPaint.setColor(ContextCompat.getColor(context, R.color.chart_gross_bar));
        barPaint.setStyle(Paint.Style.FILL);

        int lineColor = ContextCompat.getColor(context, R.color.chart_net_line);
        linePaint.setColor(lineColor);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(2.75f * density);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);

        dotPaint.setColor(lineColor);
        dotPaint.setStyle(Paint.Style.FILL);

        dotInnerPaint.setColor(ContextCompat.getColor(context, R.color.bg_surface));
        dotInnerPaint.setStyle(Paint.Style.FILL);

        haloPaint.setColor(ContextCompat.getColor(context, R.color.emerald_container));
        haloPaint.setStyle(Paint.Style.FILL);

        emptyPaint.setColor(ContextCompat.getColor(context, R.color.text_muted));
        emptyPaint.setTextSize(13f * density);
        emptyPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setOnPointSelectedListener(@Nullable OnPointSelectedListener listener) {
        this.listener = listener;
    }

    public void setPoints(@Nullable List<ChartPoint> newPoints) {
        points.clear();
        if (newPoints != null) {
            points.addAll(newPoints);
        }
        selectedIndex = points.isEmpty() ? -1 : points.size() - 1;
        invalidate();
        if (listener != null && selectedIndex >= 0) {
            listener.onPointSelected(points.get(selectedIndex));
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }

        if (points.isEmpty()) {
            canvas.drawText("No trend data in selected window",
                    width / 2f, height / 2f, emptyPaint);
            return;
        }

        float leftPad = 56f * density;
        float rightPad = 14f * density;
        float topPad = 14f * density;
        float bottomPad = 28f * density;

        float chartWidth = Math.max(1f, width - leftPad - rightPad);
        float chartHeight = Math.max(1f, height - topPad - bottomPad);
        float chartBottom = topPad + chartHeight;

        BigDecimal maxVal = BigDecimal.ONE;
        for (ChartPoint p : points) {
            if (p.grossValue.compareTo(maxVal) > 0) {
                maxVal = p.grossValue;
            }
            if (p.netValue.compareTo(maxVal) > 0) {
                maxVal = p.netValue;
            }
        }
        double maxDouble = Math.max(1.0, maxVal.doubleValue() * 1.12);

        // Horizontal grid lines + Indian rupee axis ticks
        int gridSteps = 3;
        axisTextPaint.setTextAlign(Paint.Align.RIGHT);
        for (int i = 0; i <= gridSteps; i++) {
            float fraction = (float) i / gridSteps;
            float y = chartBottom - fraction * chartHeight;
            canvas.drawLine(leftPad, y, width - rightPad, y, gridPaint);

            BigDecimal tickValue = BigDecimal.valueOf(maxDouble * fraction);
            canvas.drawText(IndianFormatters.formatAxisInr(tickValue),
                    leftPad - 8f * density, y + 4f * density, axisTextPaint);
        }

        int n = points.size();
        float slotWidth = chartWidth / Math.max(1, n);
        float barWidth = Math.min(20f * density, Math.max(4f * density, slotWidth * 0.44f));

        linePath.reset();
        fillPath.reset();

        float firstX = 0f;
        float lastX = 0f;

        for (int i = 0; i < n; i++) {
            ChartPoint pt = points.get(i);
            float cx = n == 1
                    ? leftPad + chartWidth / 2f
                    : leftPad + (i + 0.5f) * slotWidth;
            if (i < pointXs.length) {
                pointXs[i] = cx;
            }

            float grossTop = chartBottom - (float) (Math.max(0.0, pt.grossValue.doubleValue()) / maxDouble) * chartHeight;
            barRect.set(cx - barWidth / 2f, grossTop, cx + barWidth / 2f, chartBottom);
            canvas.drawRoundRect(barRect, 4f * density, 4f * density, barPaint);

            float netY = chartBottom - (float) (Math.max(0.0, pt.netValue.doubleValue()) / maxDouble) * chartHeight;
            if (i == 0) {
                firstX = cx;
                linePath.moveTo(cx, netY);
                fillPath.moveTo(cx, chartBottom);
                fillPath.lineTo(cx, netY);
            } else {
                linePath.lineTo(cx, netY);
                fillPath.lineTo(cx, netY);
            }
            lastX = cx;
        }

        if (n >= 2) {
            fillPath.lineTo(lastX, chartBottom);
            fillPath.lineTo(firstX, chartBottom);
            fillPath.close();

            fillPaint.setShader(new LinearGradient(
                    0f, topPad, 0f, chartBottom,
                    ContextCompat.getColor(getContext(), R.color.chart_net_fill_top),
                    ContextCompat.getColor(getContext(), R.color.chart_net_fill_bottom),
                    Shader.TileMode.CLAMP));
            canvas.drawPath(fillPath, fillPaint);
            canvas.drawPath(linePath, linePaint);
        }

        // Draw X-axis labels cleanly (skip intermediate labels if dense)
        int labelStep = n <= 7 ? 1 : (int) Math.ceil(n / 6.0);
        axisTextPaint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < n; i++) {
            ChartPoint pt = points.get(i);
            float cx = n == 1 ? leftPad + chartWidth / 2f : leftPad + (i + 0.5f) * slotWidth;
            float netY = chartBottom - (float) (Math.max(0.0, pt.netValue.doubleValue()) / maxDouble) * chartHeight;

            if (i == selectedIndex) {
                canvas.drawCircle(cx, netY, 9f * density, haloPaint);
                canvas.drawCircle(cx, netY, 5f * density, dotPaint);
                canvas.drawCircle(cx, netY, 2.2f * density, dotInnerPaint);
            } else if (n <= 18) {
                canvas.drawCircle(cx, netY, 3.2f * density, dotPaint);
            }

            if (i % labelStep == 0 || i == n - 1) {
                canvas.drawText(pt.shortLabel, cx, height - 6f * density, axisTextPaint);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (points.isEmpty()) {
            return super.onTouchEvent(event);
        }
        if (event.getAction() == MotionEvent.ACTION_DOWN || event.getAction() == MotionEvent.ACTION_MOVE) {
            float touchX = event.getX();
            int nearest = 0;
            float bestDist = Float.MAX_VALUE;
            int limit = Math.min(points.size(), pointXs.length);
            for (int i = 0; i < limit; i++) {
                float d = Math.abs(touchX - pointXs[i]);
                if (d < bestDist) {
                    bestDist = d;
                    nearest = i;
                }
            }
            if (nearest != selectedIndex) {
                selectedIndex = nearest;
                invalidate();
                if (listener != null) {
                    listener.onPointSelected(points.get(nearest));
                }
            }
            return true;
        }
        return super.onTouchEvent(event);
    }
}
