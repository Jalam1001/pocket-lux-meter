package org.pocketlab.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import org.pocketlab.luxmeter.R;
import org.pocketlab.measure.SampleBuffer;

import java.util.Locale;

/**
 * Illuminance-versus-time graph. Draws the session history with labelled
 * axes; the y axis starts at zero and scales to the largest value shown.
 */
public class GraphView extends View {

    public interface Source {
        SampleBuffer graph();
        double graphFactor();     // calibration factor applied to stored raw values
        double graphNowSeconds(); // right edge of the time axis
    }

    private Source source;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint();
    private final Paint axis = new Paint();
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float density;
    private String emptyText;

    public GraphView(Context c) { this(c, null); }

    public GraphView(Context c, AttributeSet a) {
        super(c, a);
        density = getResources().getDisplayMetrics().density;
        line.setColor(c.getColor(R.color.graph_line));
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2.5f * density);
        line.setStrokeJoin(Paint.Join.ROUND);
        dot.setColor(c.getColor(R.color.graph_line));
        grid.setColor(c.getColor(R.color.graph_grid));
        grid.setStrokeWidth(Math.max(1f, density * 0.75f));
        axis.setColor(c.getColor(R.color.text_secondary));
        axis.setStrokeWidth(1.5f * density);
        text.setColor(c.getColor(R.color.text_primary));
        text.setTextSize(getResources().getDimension(R.dimen.text_graph));
        text.setTypeface(android.graphics.Typeface.MONOSPACE);
        emptyText = c.getString(R.string.graph_empty);
        setContentDescription(c.getString(R.string.graph_title));
    }

    public void setSource(Source s) {
        source = s;
        invalidate();
    }

    /** A "nice" axis step (1, 2 or 5 times a power of ten) giving about {@code n} divisions. */
    public static double niceStep(double range, int n) {
        if (!(range > 0) || n < 1) return 1;
        double raw = range / n;
        double p = Math.pow(10, Math.floor(Math.log10(raw)));
        double f = raw / p;
        double nf = f <= 1 ? 1 : f <= 2 ? 2 : f <= 5 ? 5 : 10;
        return nf * p;
    }

    /** Time-axis step in seconds from a fixed list of readable steps. */
    public static double timeStep(double spanSeconds, int n) {
        double[] steps = {1, 2, 5, 10, 15, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200,
                10800, 21600, 43200, 86400};
        double want = spanSeconds / Math.max(1, n);
        for (double s : steps) if (s >= want) return s;
        return Math.ceil(want / 86400) * 86400;
    }

    public static String timeLabel(double s) {
        long t = Math.round(s);
        long h = t / 3600, m = (t % 3600) / 60, sec = t % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, sec);
        return String.format(Locale.US, "%d:%02d", m, sec);
    }

    public static String luxLabel(double v) {
        if (v >= 10000) return String.format(Locale.US, "%.0fk", v / 1000);
        if (v >= 1000) return String.format(Locale.US, "%.1fk", v / 1000).replace(".0k", "k");
        if (v >= 10 || v == 0) return String.format(Locale.US, "%.0f", v);
        if (v >= 1) return String.format(Locale.US, "%.1f", v);
        return String.format(Locale.US, "%.2f", v);
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth(), h = getHeight();
        float fm = text.getFontMetrics().descent - text.getFontMetrics().ascent;
        float left = text.measureText("00.0k") + 10 * density;
        float bottom = h - fm - 8 * density;
        float top = fm * 0.6f;
        float right = w - 10 * density;
        if (right <= left || bottom <= top) return;

        SampleBuffer b = source == null ? null : source.graph();
        int n = b == null ? 0 : b.size();
        double factor = source == null ? 1 : source.graphFactor();

        double maxV = 0;
        for (int i = 0; i < n; i++) maxV = Math.max(maxV, b.value(i) * factor);
        double yStep = niceStep(maxV > 0 ? maxV : 10, 4);
        double yMax = Math.max(yStep, Math.ceil(maxV / yStep) * yStep);
        if (maxV > 0 && yMax <= maxV) yMax += yStep;

        double tMin = 0; // session start
        double tMax = Math.max(source == null ? 0 : source.graphNowSeconds(), n > 0 ? b.time(n - 1) : 0);
        if (tMax - tMin < 10) tMax = tMin + 10;
        double tStep = timeStep(tMax - tMin, 4);

        // horizontal grid + y labels
        text.setTextAlign(Paint.Align.RIGHT);
        for (double y = 0; y <= yMax + yStep * 0.01; y += yStep) {
            float py = (float) (bottom - (y / yMax) * (bottom - top));
            c.drawLine(left, py, right, py, grid);
            c.drawText(luxLabel(y), left - 6 * density, py + fm * 0.3f, text);
        }
        // vertical grid + time labels
        text.setTextAlign(Paint.Align.CENTER);
        double first = Math.ceil(tMin / tStep) * tStep;
        for (double t = first; t <= tMax + 1e-9; t += tStep) {
            float px = (float) (left + (t - tMin) / (tMax - tMin) * (right - left));
            c.drawLine(px, top, px, bottom, grid);
            float lx = Math.max(left, Math.min(right - text.measureText("0:00:00") / 2, px));
            c.drawText(timeLabel(t), lx, h - 4 * density, text);
        }
        c.drawLine(left, bottom, right, bottom, axis);
        c.drawLine(left, top, left, bottom, axis);

        if (n == 0) {
            text.setTextAlign(Paint.Align.CENTER);
            c.drawText(emptyText, (left + right) / 2, (top + bottom) / 2, text);
            return;
        }

        path.reset();
        boolean penDown = false;
        float lastX = 0, lastY = 0;
        for (int i = 0; i < n; i++) {
            float px = (float) (left + (b.time(i) - tMin) / (tMax - tMin) * (right - left));
            float py = (float) (bottom - (b.value(i) * factor / yMax) * (bottom - top));
            if (!penDown || b.breakBefore(i)) {
                path.moveTo(px, py);
                penDown = true;
            } else {
                path.lineTo(px, py);
            }
            lastX = px;
            lastY = py;
        }
        c.drawPath(path, line);
        c.drawCircle(lastX, lastY, 4 * density, dot);
    }
}
