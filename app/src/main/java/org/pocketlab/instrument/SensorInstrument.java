package org.pocketlab.instrument;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;

/**
 * An instrument backed by one Android {@link Sensor}. It forwards
 * {@code values[0]} of each event unchanged; nothing is generated or smoothed.
 */
public class SensorInstrument implements Instrument, SensorEventListener {

    private final SensorManager manager;
    private final Sensor sensor;
    private final String id;
    private final String quantity;
    private final String unit;
    private ReadingListener listener;
    private boolean running;

    public SensorInstrument(SensorManager manager, Sensor sensor, String id,
                            String quantity, String unit) {
        this.manager = manager;
        this.sensor = sensor;
        this.id = id;
        this.quantity = quantity;
        this.unit = unit;
    }

    public Sensor sensor() {
        return sensor;
    }

    @Override public String id() { return id; }
    @Override public String quantity() { return quantity; }
    @Override public String unit() { return unit; }

    @Override
    public InstrumentInfo info() {
        return new InstrumentInfo(
                sensor.getName(),
                sensor.getVendor(),
                sensor.getVersion(),
                sensor.getResolution(),
                sensor.getMaximumRange(),
                sensor.getPower(),
                sensor.getMinDelay(),
                reportingModeName(sensor.getReportingMode()),
                sensor.isWakeUpSensor(),
                unit);
    }

    static String reportingModeName(int mode) {
        switch (mode) {
            case Sensor.REPORTING_MODE_CONTINUOUS: return "continuous";
            case Sensor.REPORTING_MODE_ON_CHANGE: return "on change";
            case Sensor.REPORTING_MODE_ONE_SHOT: return "one shot";
            case Sensor.REPORTING_MODE_SPECIAL_TRIGGER: return "special trigger";
            default: return "unknown (" + mode + ")";
        }
    }

    @Override
    public boolean start(ReadingListener l, int samplingPeriodUs) {
        stop();
        listener = l;
        running = manager.registerListener(this, sensor, samplingPeriodUs);
        if (!running) listener = null;
        return running;
    }

    @Override
    public void stop() {
        if (running) {
            manager.unregisterListener(this, sensor);
            running = false;
        }
        listener = null;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        ReadingListener l = listener;
        if (l == null || event == null || event.values == null || event.values.length == 0) return;
        float v = event.values[0];
        if (Float.isNaN(v) || Float.isInfinite(v)) return; // not a measurement
        l.onReading(SystemClock.elapsedRealtimeNanos(), v);
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {
        ReadingListener l = listener;
        if (l != null) l.onAccuracyChanged(accuracy);
    }
}
