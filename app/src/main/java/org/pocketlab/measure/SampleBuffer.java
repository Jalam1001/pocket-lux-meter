package org.pocketlab.measure;

/**
 * Fixed-memory history for the graph. When full, every second point is
 * dropped and the keep-rate halves, so the whole session stays visible
 * with bounded memory however long it runs.
 */
public final class SampleBuffer {

    private final double[] t;
    private final float[] v;
    private final boolean[] breakBefore;
    private int n;
    private int stride = 1;
    private int skip;
    private boolean pendingBreak;

    public SampleBuffer(int capacity) {
        if (capacity < 4 || (capacity & 1) != 0) throw new IllegalArgumentException("capacity");
        t = new double[capacity];
        v = new float[capacity];
        breakBefore = new boolean[capacity];
    }

    /** Adds a point; {@code seconds} must not decrease. */
    public void add(double seconds, float value) {
        if (skip != 0 && !pendingBreak) {
            skip = (skip + 1) % stride;
            return;
        }
        if (n == t.length) compact();
        t[n] = seconds;
        v[n] = value;
        breakBefore[n] = pendingBreak && n > 0;
        pendingBreak = false;
        n++;
        skip = stride == 1 ? 0 : 1;
    }

    /** The next point starts a new line segment (measurement was stopped). */
    public void markBreak() {
        pendingBreak = true;
    }

    private void compact() {
        // Keep points 0, 2, 4, ... so the session start stays on the graph.
        // A line break on a dropped point moves to the next kept point.
        int m = 0;
        boolean carry = false;
        for (int i = 0; i < n; i++) {
            if ((i & 1) == 0) {
                t[m] = t[i];
                v[m] = v[i];
                breakBefore[m] = (breakBefore[i] || carry) && m > 0;
                carry = false;
                m++;
            } else {
                carry |= breakBefore[i];
            }
        }
        if (carry) pendingBreak = true; // the dropped last point started a new line
        n = m;
        stride *= 2;
    }

    public void clear() {
        n = 0;
        stride = 1;
        skip = 0;
        pendingBreak = false;
    }

    public int size() { return n; }
    public double time(int i) { return t[i]; }
    public float value(int i) { return v[i]; }
    public boolean breakBefore(int i) { return breakBefore[i]; }
    public int stride() { return stride; }
}
