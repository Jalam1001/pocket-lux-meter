package org.pocketlab.luxmeter;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.pocketlab.instrument.Instrument;
import org.pocketlab.instrument.InstrumentInfo;
import org.pocketlab.instrument.light.LightInstrument;
import org.pocketlab.measure.ExposureStats;
import org.pocketlab.measure.SampleBuffer;
import org.pocketlab.record.CsvFormat;
import org.pocketlab.record.Recording;
import org.pocketlab.record.RecordingStore;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The measuring session. It lives for the whole app process so a screen
 * rotation does not interrupt a measurement. All calls run on the main thread.
 */
public final class LuxSession implements Instrument.ReadingListener {

    public static final long[] INTERVALS_MS = {250, 500, 1000, 2000, 5000, 10000, 30000, 60000};
    public static final long DEFAULT_INTERVAL_MS = 1000;
    public static final double MIN_FACTOR = 0.01;
    public static final double MAX_FACTOR = 100.0;
    static final int GRAPH_CAPACITY = 2048;

    public interface Listener {
        void onSessionChanged();
    }

    private static LuxSession instance;

    public static LuxSession get(Context c) {
        if (instance == null) instance = new LuxSession(c.getApplicationContext());
        return instance;
    }

    /** For tests: forget the process-wide session. */
    static void clearForTests() {
        if (instance != null) instance.stop(null);
        instance = null;
    }

    private final Context app;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final ExposureStats stats = new ExposureStats();
    private final SampleBuffer graph = new SampleBuffer(GRAPH_CAPACITY);
    private final List<LightInstrument> instruments;

    private int selected;
    private boolean measuring;
    private long sessionStartNanos = -1;   // first Start since Reset (graph time zero)
    private long fileStartNanos;
    private long readingsSinceRow;
    private int accuracy = SensorManager.SENSOR_STATUS_ACCURACY_HIGH;
    private Recording recording;
    private String lastFilePath;
    private Uri lastFileUri;
    private String message;
    private long nextTickAt;

    private final Runnable tick = new Runnable() {
        @Override public void run() { onTick(); }
    };

    private LuxSession(Context app) {
        this.app = app;
        this.prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE);
        this.instruments = LightInstrument.discover(app);
        int s = prefs.getInt("sensor_index", 0);
        selected = (s >= 0 && s < instruments.size()) ? s : 0;
    }

    // ---------- listeners ----------

    public void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }

    private void changed() {
        for (Listener l : listeners) l.onSessionChanged();
    }

    // ---------- settings ----------

    public long intervalMs() {
        long v = prefs.getLong("interval_ms", DEFAULT_INTERVAL_MS);
        for (long x : INTERVALS_MS) if (x == v) return v;
        return DEFAULT_INTERVAL_MS;
    }

    public void setIntervalMs(long ms) {
        if (measuring) return;
        prefs.edit().putLong("interval_ms", ms).apply();
        changed();
    }

    public double calibrationFactor() {
        double f = Double.longBitsToDouble(prefs.getLong("calibration", Double.doubleToLongBits(1.0)));
        return validFactor(f) ? f : 1.0;
    }

    public static boolean validFactor(double f) {
        return !Double.isNaN(f) && f >= MIN_FACTOR && f <= MAX_FACTOR;
    }

    /** Changes the factor; refused while measuring so each file has one factor. */
    public boolean setCalibrationFactor(double f) {
        if (measuring || !validFactor(f)) return false;
        prefs.edit().putLong("calibration", Double.doubleToLongBits(f)).apply();
        changed();
        return true;
    }

    public boolean recordEnabled() { return prefs.getBoolean("record", true); }

    public void setRecordEnabled(boolean on) {
        if (measuring) return;
        prefs.edit().putBoolean("record", on).apply();
        changed();
    }

    public Uri storageTree() {
        String s = prefs.getString("tree_uri", null);
        return s == null ? null : Uri.parse(s);
    }

    public String storageLabel() {
        return storageTree() == null ? RecordingStore.DEFAULT_LABEL
                : prefs.getString("tree_label", "Chosen folder") + "/";
    }

    public void setStorageTree(Uri tree, String label) {
        if (measuring) return;
        SharedPreferences.Editor e = prefs.edit();
        if (tree == null) e.remove("tree_uri").remove("tree_label");
        else e.putString("tree_uri", tree.toString()).putString("tree_label", label);
        e.apply();
        changed();
    }

    // ---------- instruments ----------

    public boolean hasSensor() { return !instruments.isEmpty(); }
    public int sensorCount() { return instruments.size(); }
    public int selectedSensor() { return selected; }

    public InstrumentInfo sensorInfo(int i) { return instruments.get(i).info(); }

    public InstrumentInfo currentInfo() { return hasSensor() ? sensorInfo(selected) : null; }

    public void selectSensor(int i) {
        if (measuring || i < 0 || i >= instruments.size() || i == selected) return;
        selected = i;
        prefs.edit().putInt("sensor_index", i).apply();
        resetData(SystemClock.elapsedRealtimeNanos());
        changed();
    }

    // ---------- control ----------

    public boolean isMeasuring() { return measuring; }

    /**
     * Starts or resumes measuring. With recording on, a new CSV file is
     * created every time; if it cannot be created nothing starts.
     *
     * @return null on success, otherwise a message for the user
     */
    public String start() {
        if (measuring) return null;
        if (!hasSensor()) return app.getString(R.string.msg_no_sensor_short);
        long now = SystemClock.elapsedRealtimeNanos();
        long wall = System.currentTimeMillis();
        Recording rec = null;
        if (recordEnabled()) {
            try {
                rec = RecordingStore.create(app, storageTree(), prefs.getString("tree_label", null), wall);
                rec.write(CsvFormat.metadata(metadata(wall)));
                rec.write(CsvFormat.HEADER + "\n");
            } catch (IOException | SecurityException e) {
                if (rec != null) rec.close();
                message = app.getString(R.string.msg_file_failed, e.getMessage());
                changed();
                return message;
            }
        }
        LightInstrument inst = instruments.get(selected);
        int periodUs = intervalMs() <= 500 ? SensorManager.SENSOR_DELAY_UI : SensorManager.SENSOR_DELAY_NORMAL;
        stats.start(now);
        if (!inst.start(this, periodUs)) {
            stats.stop(now);
            if (rec != null) {
                try { rec.write(CsvFormat.comment("sensor could not be started")); } catch (IOException ignored) {}
                rec.close();
            }
            message = app.getString(R.string.msg_sensor_refused);
            changed();
            return message;
        }
        measuring = true;
        if (sessionStartNanos < 0) sessionStartNanos = now;
        recording = rec;
        fileStartNanos = now;
        readingsSinceRow = 0;
        if (rec != null) {
            lastFilePath = rec.displayPath;
            lastFileUri = rec.uri;
        }
        message = null;
        nextTickAt = SystemClock.uptimeMillis() + intervalMs();
        handler.postAtTime(tick, nextTickAt);
        changed();
        return null;
    }

    /**
     * Stops measuring and closes the file.
     *
     * @param reason written into the CSV and shown, or null for a normal Stop
     */
    public void stop(String reason) {
        if (!measuring) return;
        long now = SystemClock.elapsedRealtimeNanos();
        handler.removeCallbacks(tick);
        instruments.get(selected).stop();
        stats.stop(now);
        graph.markBreak();
        measuring = false;
        if (recording != null) {
            try {
                recording.write(CsvFormat.comment("stopped: "
                        + CsvFormat.isoLocal(System.currentTimeMillis(), TimeZone.getDefault())
                        + (reason == null ? "" : " (" + reason + ")")));
            } catch (IOException ignored) {
            }
            recording.close();
            recording = null;
        }
        if (reason != null) message = reason;
        changed();
    }

    /** Clears min, max, average, exposure and the graph. Measuring continues if running. */
    public void reset() {
        long now = SystemClock.elapsedRealtimeNanos();
        resetData(now);
        if (recording != null) {
            try {
                recording.write(CsvFormat.comment("statistics reset: "
                        + CsvFormat.isoLocal(System.currentTimeMillis(), TimeZone.getDefault())));
            } catch (IOException ignored) {
            }
        }
        message = null;
        changed();
    }

    private void resetData(long now) {
        stats.reset(now);
        graph.clear();
        sessionStartNanos = measuring ? now : -1;
        if (measuring && stats.hasValue()) graph.add(0, (float) stats.lastValue());
    }

    // ---------- readings ----------

    @Override
    public void onReading(long elapsedNanos, float value) {
        if (!measuring) return;
        stats.onReading(elapsedNanos, value);
        readingsSinceRow++;
        changed();
    }

    @Override
    public void onAccuracyChanged(int a) {
        accuracy = a;
        changed();
    }

    private void onTick() {
        if (!measuring) return;
        long now = SystemClock.elapsedRealtimeNanos();
        if (stats.hasValue()) {
            graph.add((now - sessionStartNanos) / 1e9, (float) stats.lastValue());
            if (recording != null) {
                try {
                    recording.writeRow(CsvFormat.row(System.currentTimeMillis(), TimeZone.getDefault(),
                            (now - fileStartNanos) / 1e9, stats.lastValue(), calibrationFactor(),
                            stats.valueHours(now) * calibrationFactor(), readingsSinceRow));
                } catch (IOException e) {
                    String m = app.getString(R.string.msg_write_failed, e.getMessage());
                    stop(m);
                    return;
                }
            }
            readingsSinceRow = 0;
        }
        // Fixed schedule: no drift, and no burst of ticks after a pause.
        long interval = intervalMs();
        long up = SystemClock.uptimeMillis();
        nextTickAt += interval;
        if (nextTickAt <= up) nextTickAt = up + interval;
        handler.postAtTime(tick, nextTickAt);
        changed();
    }

    private List<String[]> metadata(long wall) {
        InstrumentInfo i = currentInfo();
        List<String[]> m = new ArrayList<>();
        m.add(new String[]{"app", "Pocket Lux Meter " + BuildConfigValues.VERSION_NAME});
        m.add(new String[]{"started", CsvFormat.isoLocal(wall, TimeZone.getDefault())});
        m.add(new String[]{"device", Build.MANUFACTURER + " " + Build.MODEL});
        m.add(new String[]{"android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"});
        if (i != null) {
            m.add(new String[]{"sensor_name", i.name});
            m.add(new String[]{"sensor_vendor", i.vendor});
            m.add(new String[]{"sensor_version", String.valueOf(i.version)});
            m.add(new String[]{"sensor_resolution_lx", String.valueOf(i.resolution)});
            m.add(new String[]{"sensor_max_range_lx", String.valueOf(i.maximumRange)});
            m.add(new String[]{"sensor_reporting_mode", i.reportingMode});
        }
        m.add(new String[]{"recording_interval_s", String.valueOf(intervalMs() / 1000.0)});
        m.add(new String[]{"calibration_factor", String.valueOf(calibrationFactor())});
        m.add(new String[]{"note", calibrationFactor() == 1.0
                ? "uncalibrated sensor output; not a certified measurement"
                : "lux_corrected = lux_raw x user calibration factor; accuracy depends on that calibration"});
        m.add(new String[]{"method", "each row is the latest sensor value at that moment; the sensor reports on change, so a value holds until the next reading. cumulative_lux_hours is the time integral of corrected lux since the last Reset"});
        return m;
    }

    // ---------- read-out for the screen ----------

    public long now() { return SystemClock.elapsedRealtimeNanos(); }
    public boolean hasValue() { return stats.hasValue(); }
    public double luxRaw() { return stats.lastValue(); }
    public double lux() { return stats.lastValue() * calibrationFactor(); }
    public double minLux() { return stats.min() * calibrationFactor(); }
    public double maxLux() { return stats.max() * calibrationFactor(); }
    public double averageLux() { return stats.timeWeightedAverage(now()) * calibrationFactor(); }
    public double luxHours() { return stats.valueHours(now()) * calibrationFactor(); }
    public double coveredSeconds() { return stats.coveredSeconds(now()); }
    public long readingCount() { return stats.readingCount(); }
    public int accuracy() { return accuracy; }
    public SampleBuffer graph() { return graph; }
    /** Right edge of the graph: now while measuring, the last point when stopped. */
    public double graphNowSeconds() {
        if (measuring && sessionStartNanos >= 0) return (now() - sessionStartNanos) / 1e9;
        return graph.size() > 0 ? graph.time(graph.size() - 1) : 0;
    }
    public boolean isRecording() { return recording != null; }
    public String recordingPath() { return recording != null ? recording.displayPath : null; }
    public long recordingRows() { return recording != null ? recording.rows() : 0; }
    public String lastFilePath() { return lastFilePath; }
    public Uri lastFileUri() { return lastFileUri; }
    public String message() { return message; }
    public void setMessage(String m) { message = m; changed(); }
}
