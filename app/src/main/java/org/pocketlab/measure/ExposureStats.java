package org.pocketlab.measure;

/**
 * Minimum, maximum, time-weighted average and cumulative exposure of a
 * sensor whose readings hold until the next reading arrives (Android light
 * sensors report "on change": no new event means the value is unchanged).
 *
 * All values are kept in raw sensor units. A calibration factor is applied
 * by the caller, so changing it rescales everything consistently.
 *
 * Time with no reading yet (after Start, before the first event) is not
 * counted, and nothing is counted while stopped.
 */
public final class ExposureStats {

    private boolean running;
    private boolean hasValue;
    private double lastValue;
    private long lastNanos;

    private double integralValueSeconds; // sum of value x seconds
    private double coveredSeconds;       // seconds with a known value
    private double min = Double.NaN;
    private double max = Double.NaN;
    private long readings;

    public void start(long nowNanos) {
        running = true;
        hasValue = false; // wait for a fresh reading after every Start
    }

    public void onReading(long nowNanos, double value) {
        if (!running) return;
        if (hasValue) accumulate(nowNanos);
        lastValue = value;
        lastNanos = nowNanos;
        hasValue = true;
        if (Double.isNaN(min) || value < min) min = value;
        if (Double.isNaN(max) || value > max) max = value;
        readings++;
    }

    public void stop(long nowNanos) {
        if (running && hasValue) accumulate(nowNanos);
        running = false;
        hasValue = false;
    }

    /** Clears all statistics. If running, keeps running from now with the current value. */
    public void reset(long nowNanos) {
        integralValueSeconds = 0;
        coveredSeconds = 0;
        readings = 0;
        if (running && hasValue) {
            lastNanos = nowNanos;
            min = lastValue;
            max = lastValue;
        } else {
            min = Double.NaN;
            max = Double.NaN;
        }
    }

    private void accumulate(long nowNanos) {
        long dt = nowNanos - lastNanos;
        if (dt > 0) {
            double s = dt / 1e9;
            integralValueSeconds += lastValue * s;
            coveredSeconds += s;
            lastNanos = nowNanos;
        }
    }

    private double pendingSeconds(long nowNanos) {
        if (!running || !hasValue) return 0;
        long dt = nowNanos - lastNanos;
        return dt > 0 ? dt / 1e9 : 0;
    }

    public boolean isRunning() { return running; }
    public boolean hasValue() { return hasValue; }
    public double lastValue() { return lastValue; }
    public double min() { return min; }
    public double max() { return max; }
    public long readingCount() { return readings; }

    /** Seconds during which a value was known. */
    public double coveredSeconds(long nowNanos) {
        return coveredSeconds + pendingSeconds(nowNanos);
    }

    /** Time-weighted average, or NaN before any time has been covered. */
    public double timeWeightedAverage(long nowNanos) {
        double p = pendingSeconds(nowNanos);
        double t = coveredSeconds + p;
        if (t <= 0) return hasValue ? lastValue : Double.NaN;
        return (integralValueSeconds + lastValue * p) / t;
    }

    /** Cumulative exposure in value-hours (lux-hours for a light sensor). */
    public double valueHours(long nowNanos) {
        return (integralValueSeconds + lastValue * pendingSeconds(nowNanos)) / 3600.0;
    }
}
