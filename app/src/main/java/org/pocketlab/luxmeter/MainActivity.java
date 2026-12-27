package org.pocketlab.luxmeter;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import org.pocketlab.instrument.InstrumentInfo;
import org.pocketlab.measure.SampleBuffer;
import org.pocketlab.record.RecordingStore;
import org.pocketlab.ui.GraphView;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The instrument dashboard. Holds no measurement state itself; see {@link LuxSession}. */
public class MainActivity extends Activity implements LuxSession.Listener, GraphView.Source {

    static final int REQ_PERMISSION = 1;
    static final int REQ_FOLDER = 2;

    private LuxSession session;
    private boolean startAfterPermission;
    private boolean binding;

    private TextView tvState, tvLux, tvBadge, tvMin, tvMax, tvAvg, tvExposure, tvDuration,
            tvReadings, tvStorage, tvLastFile, tvMessage, tvLocked;
    private Button btnStart, btnStop, btnReset, btnChoose, btnDefaultFolder, btnApply,
            btnCalDefault, btnExport;
    private Spinner spInterval, spSensor;
    private Switch swRecord;
    private EditText etCal;
    private GraphView graph;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        session = LuxSession.get(this);
        setContentView(R.layout.activity_main);
        bindViews();
        fillSensorCard();
    }

    private void bindViews() {
        tvState = findViewById(R.id.tv_state);
        tvLux = findViewById(R.id.tv_lux);
        tvBadge = findViewById(R.id.tv_cal_badge);
        tvMin = findViewById(R.id.tv_min);
        tvMax = findViewById(R.id.tv_max);
        tvAvg = findViewById(R.id.tv_avg);
        tvExposure = findViewById(R.id.tv_exposure);
        tvDuration = findViewById(R.id.tv_duration);
        tvReadings = findViewById(R.id.tv_readings);
        tvStorage = findViewById(R.id.tv_storage);
        tvLastFile = findViewById(R.id.tv_last_file);
        tvMessage = findViewById(R.id.tv_message);
        tvLocked = findViewById(R.id.tv_locked);
        btnStart = findViewById(R.id.btn_start);
        btnStop = findViewById(R.id.btn_stop);
        btnReset = findViewById(R.id.btn_reset);
        btnChoose = findViewById(R.id.btn_choose_folder);
        btnDefaultFolder = findViewById(R.id.btn_default_folder);
        btnApply = findViewById(R.id.btn_cal_apply);
        btnCalDefault = findViewById(R.id.btn_cal_default);
        btnExport = findViewById(R.id.btn_export);
        spInterval = findViewById(R.id.sp_interval);
        spSensor = findViewById(R.id.sp_sensor);
        swRecord = findViewById(R.id.sw_record);
        etCal = findViewById(R.id.et_cal);
        graph = findViewById(R.id.graph);
        graph.setSource(this);

        btnStart.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onStartPressed(); }
        });
        btnStop.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { session.stop(null); }
        });
        btnReset.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { session.reset(); }
        });
        btnChoose.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { chooseFolder(); }
        });
        btnDefaultFolder.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                session.setStorageTree(null, null);
                session.setMessage(getString(R.string.msg_folder_set, RecordingStore.DEFAULT_LABEL));
            }
        });
        btnApply.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { applyFactor(); }
        });
        btnCalDefault.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                etCal.setText("1.0");
                applyFactor();
            }
        });
        btnExport.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { export(); }
        });
        etCal.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int id, KeyEvent e) {
                if (id == EditorInfo.IME_ACTION_DONE) {
                    applyFactor();
                    return true;
                }
                return false;
            }
        });

        ArrayAdapter<CharSequence> ia = ArrayAdapter.createFromResource(this, R.array.intervals,
                R.layout.item_spinner);
        ia.setDropDownViewResource(R.layout.item_spinner_drop);
        spInterval.setAdapter(ia);
        spInterval.setSelection(intervalIndex(session.intervalMs()), false);
        spInterval.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (!binding) session.setIntervalMs(LuxSession.INTERVALS_MS[pos]);
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });

        swRecord.setChecked(session.recordEnabled());
        swRecord.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) {
                if (!binding) session.setRecordEnabled(on);
            }
        });
        etCal.setText(formatFactor(session.calibrationFactor()));
    }

    static int intervalIndex(long ms) {
        for (int i = 0; i < LuxSession.INTERVALS_MS.length; i++) {
            if (LuxSession.INTERVALS_MS[i] == ms) return i;
        }
        return 2;
    }

    @Override
    protected void onStart() {
        super.onStart();
        session.addListener(this);
        render();
    }

    @Override
    protected void onStop() {
        session.removeListener(this);
        // Android stops sensor events for apps that are not on screen. Holding
        // the last value would fake data, so measuring stops honestly instead.
        if (!isChangingConfigurations() && session.isMeasuring()) {
            session.stop(getString(R.string.msg_paused_background));
        }
        super.onStop();
    }

    // ---------- actions ----------

    private void onStartPressed() {
        if (session.recordEnabled() && session.storageTree() == null
                && RecordingStore.defaultNeedsPermission(this)) {
            startAfterPermission = true;
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    REQ_PERMISSION);
            return;
        }
        session.start();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req != REQ_PERMISSION) return;
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (granted && startAfterPermission) session.start();
        else if (!granted) session.setMessage(getString(R.string.msg_permission_needed));
        startAfterPermission = false;
    }

    private void chooseFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_FOLDER);
        } catch (ActivityNotFoundException e) {
            session.setMessage(getString(R.string.msg_no_share_app));
        }
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_FOLDER || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri tree = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // Some pickers do not offer persistable access; it still works until restart.
        }
        String label = folderLabel(tree);
        session.setStorageTree(tree, label);
        session.setMessage(getString(R.string.msg_folder_set, label + "/"));
    }

    /** "primary:Documents/Lux" becomes "Documents/Lux". */
    static String folderLabel(Uri tree) {
        String id;
        try {
            id = DocumentsContract.getTreeDocumentId(tree);
        } catch (RuntimeException e) {
            return "Chosen folder";
        }
        if (id == null || id.isEmpty()) return "Chosen folder";
        int colon = id.indexOf(':');
        String path = colon >= 0 ? id.substring(colon + 1) : id;
        if (path.isEmpty()) path = colon >= 0 ? id.substring(0, colon) : id;
        return path.isEmpty() ? "Chosen folder" : path;
    }

    private void applyFactor() {
        String s = etCal.getText().toString().trim().replace(',', '.');
        double f;
        try {
            f = Double.parseDouble(s);
        } catch (NumberFormatException e) {
            f = Double.NaN;
        }
        if (!LuxSession.validFactor(f)) {
            session.setMessage(getString(R.string.msg_bad_factor));
            return;
        }
        if (session.setCalibrationFactor(f)) {
            etCal.setText(formatFactor(f));
            session.setMessage(getString(R.string.msg_factor_set, formatFactor(f)));
        }
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(etCal.getWindowToken(), 0);
        etCal.clearFocus();
    }

    private void export() {
        Uri uri = session.lastFileUri();
        if (uri == null) {
            session.setMessage(getString(R.string.msg_no_export));
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/csv");
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.putExtra(Intent.EXTRA_SUBJECT, uri.getLastPathSegment());
        send.setClipData(ClipData.newRawUri("", uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(send, getString(R.string.export_chooser)));
        } catch (ActivityNotFoundException e) {
            session.setMessage(getString(R.string.msg_no_share_app));
        }
    }

    // ---------- rendering ----------

    @Override
    public void onSessionChanged() {
        render();
    }

    void render() {
        binding = true;
        boolean has = session.hasSensor();
        boolean on = session.isMeasuring();
        findViewById(R.id.card_no_sensor).setVisibility(has ? View.GONE : View.VISIBLE);

        if (!has) tvState.setText(R.string.no_sensor_title);
        else if (!on) tvState.setText(R.string.state_idle);
        else if (!session.hasValue()) tvState.setText(R.string.state_waiting);
        else tvState.setText(session.isRecording() ? R.string.state_recording : R.string.state_measuring);

        boolean value = session.hasValue();
        tvLux.setText(value ? formatLux(session.lux()) : getString(R.string.no_value));
        double f = session.calibrationFactor();
        if (f == 1.0) {
            tvBadge.setText(R.string.badge_uncalibrated);
        } else {
            tvBadge.setText(getString(R.string.badge_calibrated, formatFactor(f),
                    value ? formatLux(session.luxRaw()) : getString(R.string.no_value)));
        }
        boolean stats = session.readingCount() > 0;
        tvMin.setText(stats ? formatLux(session.minLux()) + " lx" : getString(R.string.no_value));
        tvMax.setText(stats ? formatLux(session.maxLux()) + " lx" : getString(R.string.no_value));
        double avg = session.averageLux();
        tvAvg.setText(stats && !Double.isNaN(avg) ? formatLux(avg) + " lx" : getString(R.string.no_value));
        tvExposure.setText(stats ? formatLuxHours(session.luxHours()) + " lx·h" : getString(R.string.no_value));
        tvDuration.setText(stats || on ? GraphView.timeLabel(session.coveredSeconds()) : getString(R.string.no_value));
        tvReadings.setText(stats ? NumberFormat.getIntegerInstance().format(session.readingCount())
                : getString(R.string.no_value));

        btnStart.setEnabled(has && !on);
        btnStop.setEnabled(on);
        btnReset.setEnabled(has && (on || stats || session.graph().size() > 0));

        spInterval.setEnabled(!on);
        swRecord.setEnabled(!on);
        etCal.setEnabled(!on);
        btnApply.setEnabled(!on);
        btnCalDefault.setEnabled(!on);
        btnChoose.setEnabled(!on);
        btnDefaultFolder.setEnabled(!on && session.storageTree() != null);
        tvLocked.setVisibility(on ? View.VISIBLE : View.GONE);
        int idx = intervalIndex(session.intervalMs());
        if (spInterval.getSelectedItemPosition() != idx) spInterval.setSelection(idx, false);
        if (swRecord.isChecked() != session.recordEnabled()) swRecord.setChecked(session.recordEnabled());
        tvStorage.setText(session.storageLabel());

        if (session.isRecording()) {
            tvLastFile.setText(getString(R.string.recording_now, session.recordingPath(), session.recordingRows()));
        } else if (session.lastFilePath() != null) {
            tvLastFile.setText(getString(R.string.last_file, session.lastFilePath()));
        } else {
            tvLastFile.setText(R.string.last_file_none);
        }
        btnExport.setEnabled(session.lastFileUri() != null);

        String m = session.message();
        tvMessage.setVisibility(m == null ? View.GONE : View.VISIBLE);
        tvMessage.setText(m == null ? "" : m);

        TextView acc = findViewById(R.id.tv_sensor_accuracy);
        acc.setText(has ? accuracyName(session.accuracy()) : getString(R.string.no_value));
        if (spSensor != null && spSensor.getAdapter() != null) {
            spSensor.setEnabled(!on);
            if (spSensor.getSelectedItemPosition() != session.selectedSensor()) {
                spSensor.setSelection(session.selectedSensor(), false);
            }
        }

        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        graph.invalidate();
        binding = false;
    }

    private void fillSensorCard() {
        if (!session.hasSensor()) return;
        if (session.sensorCount() > 1) {
            findViewById(R.id.row_sensor_choice).setVisibility(View.VISIBLE);
            ((TextView) findViewById(R.id.tv_sensor_count))
                    .setText(getString(R.string.sensor_count, session.sensorCount()));
            List<String> names = new ArrayList<>();
            for (int i = 0; i < session.sensorCount(); i++) {
                InstrumentInfo inf = session.sensorInfo(i);
                names.add((i + 1) + ". " + inf.name);
            }
            ArrayAdapter<String> a = new ArrayAdapter<>(this, R.layout.item_spinner, names);
            a.setDropDownViewResource(R.layout.item_spinner_drop);
            spSensor.setAdapter(a);
            spSensor.setSelection(session.selectedSensor(), false);
            spSensor.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    if (!binding && pos != session.selectedSensor()) {
                        session.selectSensor(pos);
                        showSensorInfo();
                    }
                }
                @Override public void onNothingSelected(AdapterView<?> p) {}
            });
        }
        showSensorInfo();
    }

    private void showSensorInfo() {
        InstrumentInfo i = session.currentInfo();
        if (i == null) return;
        set(R.id.tv_sensor_name, i.name);
        set(R.id.tv_sensor_vendor, i.vendor);
        set(R.id.tv_sensor_resolution, getString(R.string.sensor_resolution_value, plain(i.resolution)));
        set(R.id.tv_sensor_range, getString(R.string.sensor_range_value, plain(i.maximumRange)));
        set(R.id.tv_sensor_version, String.valueOf(i.version));
        set(R.id.tv_sensor_power, getString(R.string.sensor_power_value, plain(i.powerMilliAmps)));
        set(R.id.tv_sensor_delay, i.minDelayMicros > 0
                ? getString(R.string.sensor_delay_value, plain(i.minDelayMicros / 1000f))
                : getString(R.string.sensor_delay_on_change));
        set(R.id.tv_sensor_mode, i.reportingMode + (i.wakeUp ? ", wake-up" : ""));
    }

    private void set(int id, String text) {
        ((TextView) findViewById(id)).setText(text == null || text.isEmpty() ? getString(R.string.no_value) : text);
    }

    private String accuracyName(int a) {
        switch (a) {
            case SensorManager.SENSOR_STATUS_ACCURACY_HIGH: return getString(R.string.accuracy_high);
            case SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM: return getString(R.string.accuracy_medium);
            case SensorManager.SENSOR_STATUS_ACCURACY_LOW: return getString(R.string.accuracy_low);
            case SensorManager.SENSOR_STATUS_NO_CONTACT: return getString(R.string.accuracy_none);
            default: return getString(R.string.accuracy_unreliable);
        }
    }

    // ---------- number formatting (screen) ----------

    static String formatLux(double v) {
        if (Double.isNaN(v)) return "—";
        double a = Math.abs(v);
        NumberFormat f = NumberFormat.getNumberInstance(Locale.getDefault());
        int d = a < 10 ? 2 : a < 1000 ? 1 : 0;
        f.setMinimumFractionDigits(d);
        f.setMaximumFractionDigits(d);
        return f.format(v);
    }

    static String formatLuxHours(double v) {
        double a = Math.abs(v);
        NumberFormat f = NumberFormat.getNumberInstance(Locale.getDefault());
        int d = a < 1 ? 4 : a < 100 ? 2 : 1;
        f.setMinimumFractionDigits(d);
        f.setMaximumFractionDigits(d);
        return f.format(v);
    }

    static String formatFactor(double v) {
        String s = String.format(Locale.US, "%.4f", v);
        while (s.endsWith("0") && !s.endsWith(".0")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static String plain(float v) {
        String s = String.format(Locale.US, "%.4f", v);
        while (s.contains(".") && (s.endsWith("0") || s.endsWith("."))) s = s.substring(0, s.length() - 1);
        return s;
    }

    // ---------- GraphView.Source ----------

    @Override public SampleBuffer graph() { return session.graph(); }
    @Override public double graphFactor() { return session.calibrationFactor(); }
    @Override public double graphNowSeconds() { return session.graphNowSeconds(); }
}
