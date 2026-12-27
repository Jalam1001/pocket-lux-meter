package org.pocketlab.instrument;

/**
 * A measuring instrument built on one hardware source.
 *
 * Pocket Lux Meter ships one instrument (ambient light). Later modules
 * (for example sound level, magnetic field or pressure) implement this
 * same interface so the session, graph and CSV code can be reused.
 */
public interface Instrument {

    /** Stable id used in files and settings, for example "light". */
    String id();

    /** Physical quantity, for example "Illuminance". */
    String quantity();

    /** Unit symbol, for example "lx". */
    String unit();

    /** Description of the hardware behind this instrument. */
    InstrumentInfo info();

    /**
     * Starts delivering readings. Returns false if the hardware refused.
     *
     * @param samplingPeriodUs requested delivery period (a hint to the OS)
     */
    boolean start(ReadingListener listener, int samplingPeriodUs);

    /** Stops delivering readings. Safe to call more than once. */
    void stop();

    /** Receives readings on the main thread. */
    interface ReadingListener {
        /**
         * @param elapsedNanos {@code SystemClock.elapsedRealtimeNanos()} when the reading arrived
         * @param value        value exactly as the hardware reported it
         */
        void onReading(long elapsedNanos, float value);

        /** Accuracy reported by the hardware (SensorManager.SENSOR_STATUS_*). */
        void onAccuracyChanged(int accuracy);
    }
}
