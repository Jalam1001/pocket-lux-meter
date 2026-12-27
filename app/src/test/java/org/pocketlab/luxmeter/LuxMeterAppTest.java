package org.pocketlab.luxmeter;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.content.Intent;
import android.hardware.Sensor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.pocketlab.record.RecordingStore;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Runs the real app (activity, session, recorder) on Android framework
 * builds for API 26 (Android 8.0) to 36 (Android 16). API 34 is left out:
 * Robolectric 4.18.1 cannot start its own Android 14 build (a class its
 * shadows need is missing from that build), which is a test-tool defect. Light readings are
 * injected through SensorManager because the JVM has no light sensor.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 28, 29, 30, 33, 35, 36})
public class LuxMeterAppTest {

    private Application app;
    private ActivityController<MainActivity> controller;
    private MainActivity act;

    @Before
    public void setUp() {
        Locale.setDefault(Locale.US);
        LuxSession.clearForTests();
        app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("settings", 0).edit().clear().commit();
        FakeMediaStore.clear();
        Robolectric.setupContentProvider(FakeMediaStore.class, MediaStore.AUTHORITY);
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE);
    }

    @After
    public void tearDown() {
        LuxSession.clearForTests();
    }

    private MainActivity launch() {
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        act = controller.get();
        return act;
    }

    private Sensor defaultSensor() {
        return TestSensors.addLightSensor("TMD3725 Ambient Light", "AMS", 0.01f, 65535f);
    }

    private TextView tv(int id) { return act.findViewById(id); }
    private Button btn(int id) { return act.findViewById(id); }
    private String text(int id) { return tv(id).getText().toString(); }

    /** Picks a drop-down entry the way a tap does (selection, then the listener). */
    private static void select(Spinner sp, int pos) {
        sp.setSelection(pos);
        sp.getOnItemSelectedListener().onItemSelected(sp, null, pos, pos);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void idle(long ms) {
        ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private String recordingText() throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            assertEquals(1, FakeMediaStore.rows.size());
            FakeMediaStore.Row r = FakeMediaStore.rows.get(0);
            assertEquals("Download/LuxMeter/", r.relPath);
            assertEquals("text/csv", r.mime);
            return new String(Files.readAllBytes(r.file.toPath()), StandardCharsets.UTF_8);
        }
        File[] files = RecordingStore.legacyDir().listFiles();
        assertNotNull(files);
        assertEquals(1, files.length);
        return new String(Files.readAllBytes(files[0].toPath()), StandardCharsets.UTF_8);
    }

    private static List<String> dataRows(String csv) {
        List<String> out = new ArrayList<>();
        for (String line : csv.split("\n")) {
            if (line.startsWith("#") || line.startsWith("timestamp_local") || line.isEmpty()) continue;
            out.add(line);
        }
        return out;
    }

    // ---------- sensor detection ----------

    @Test
    public void missingSensorIsShownAndNothingCanStart() {
        launch();
        assertEquals(View.VISIBLE, act.findViewById(R.id.card_no_sensor).getVisibility());
        assertFalse(btn(R.id.btn_start).isEnabled());
        assertFalse(btn(R.id.btn_stop).isEnabled());
        assertEquals("—", text(R.id.tv_lux));
        assertEquals(act.getString(R.string.no_sensor_title), text(R.id.tv_state));
        // Even a direct start request refuses and creates no file
        assertNotNull(LuxSession.get(act).start());
        assertFalse(LuxSession.get(act).isMeasuring());
        assertEquals(0, FakeMediaStore.rows.size());
    }

    @Test
    public void sensorDetailsAreShown() {
        defaultSensor();
        launch();
        assertEquals(View.GONE, act.findViewById(R.id.card_no_sensor).getVisibility());
        assertEquals("TMD3725 Ambient Light", text(R.id.tv_sensor_name));
        assertEquals("AMS", text(R.id.tv_sensor_vendor));
        assertEquals("0.01 lx", text(R.id.tv_sensor_resolution));
        assertEquals("0 to 65535 lx", text(R.id.tv_sensor_range));
        assertEquals("3", text(R.id.tv_sensor_version));
        assertEquals("on change", text(R.id.tv_sensor_mode));
        assertEquals(View.GONE, act.findViewById(R.id.row_sensor_choice).getVisibility());
        assertTrue(btn(R.id.btn_start).isEnabled());
        assertEquals(act.getString(R.string.state_idle), text(R.id.tv_state));
        assertEquals(act.getString(R.string.badge_uncalibrated), text(R.id.tv_cal_badge));
    }

    @Test
    public void secondLightSensorCanBeChosen() {
        defaultSensor();
        Sensor rear = TestSensors.addLightSensor("Rear ALS", "Sensortek", 1f, 10000f);
        launch();
        assertEquals(View.VISIBLE, act.findViewById(R.id.row_sensor_choice).getVisibility());
        Spinner sp = act.findViewById(R.id.sp_sensor);
        assertEquals(2, sp.getCount());
        int rearIndex = String.valueOf(sp.getItemAtPosition(0)).contains("Rear ALS") ? 0 : 1;
        if (rearIndex == sp.getSelectedItemPosition()) select(sp, 1 - rearIndex);
        select(sp, rearIndex);
        assertEquals("Rear ALS", text(R.id.tv_sensor_name));
        btn(R.id.btn_start).performClick();
        TestSensors.send(rear, 42f);
        assertEquals("42.0", text(R.id.tv_lux));
    }

    // ---------- live measurement ----------

    @Test
    public void startShowsLiveLuxAndStatsFromSensorEvents() {
        Sensor s = defaultSensor();
        launch();
        btn(R.id.btn_start).performClick();
        assertTrue(LuxSession.get(act).isMeasuring());
        assertEquals(act.getString(R.string.state_waiting), text(R.id.tv_state));
        assertEquals("—", text(R.id.tv_lux));
        assertFalse(btn(R.id.btn_start).isEnabled());
        assertTrue(btn(R.id.btn_stop).isEnabled());
        assertNotEquals(0, act.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        TestSensors.send(s, 320f);
        assertEquals("320.0", text(R.id.tv_lux));
        assertEquals(act.getString(R.string.state_recording), text(R.id.tv_state));
        idle(10_000);
        TestSensors.send(s, 80f);
        idle(10_000);
        // 10 s at 320 and 10 s at 80: time-weighted average 200
        assertEquals("80.0", text(R.id.tv_lux));
        assertEquals("80.0 lx", text(R.id.tv_min));
        assertEquals("320.0 lx", text(R.id.tv_max));
        assertEquals("200.0 lx", text(R.id.tv_avg));
        // (320*10 + 80*10)/3600 = 1.111 lx·h
        assertEquals("1.11 lx·h", text(R.id.tv_exposure));
        assertEquals("0:20", text(R.id.tv_duration));
        assertEquals("2", text(R.id.tv_readings));
        assertTrue(LuxSession.get(act).graph().size() >= 19);
    }

    @Test
    public void stopFreezesStatsAndReleasesSensorAndScreen() {
        Sensor s = defaultSensor();
        launch();
        btn(R.id.btn_start).performClick();
        TestSensors.send(s, 100f);
        idle(5_000);
        btn(R.id.btn_stop).performClick();
        assertFalse(LuxSession.get(act).isMeasuring());
        assertTrue(shadowOf(TestSensors.manager()).getListeners().isEmpty());
        assertEquals(0, act.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        String exposure = text(R.id.tv_exposure);
        idle(60_000);
        TestSensors.send(s, 5000f); // ignored: not measuring
        assertEquals(exposure, text(R.id.tv_exposure));
        assertEquals("100.0 lx", text(R.id.tv_max));
        assertEquals(act.getString(R.string.state_idle), text(R.id.tv_state));
    }

    @Test
    public void resetClearsStatsAndGraph() {
        Sensor s = defaultSensor();
        launch();
        btn(R.id.btn_start).performClick();
        TestSensors.send(s, 100f);
        idle(5_000);
        btn(R.id.btn_stop).performClick();
        assertTrue(btn(R.id.btn_reset).isEnabled());
        btn(R.id.btn_reset).performClick();
        assertEquals("—", text(R.id.tv_min));
        assertEquals("—", text(R.id.tv_exposure));
        assertEquals(0, LuxSession.get(act).graph().size());
    }

    @Test
    public void recordingIntervalControlsGraphAndCsvRate() throws Exception {
        Sensor s = defaultSensor();
        launch();
        Spinner sp = act.findViewById(R.id.sp_interval);
        select(sp, 4); // 5 s
        assertEquals(5000, LuxSession.get(act).intervalMs());
        btn(R.id.btn_start).performClick();
        TestSensors.send(s, 10f);
        idle(60_000);
        btn(R.id.btn_stop).performClick();
        List<String> rows = dataRows(recordingText());
        assertEquals(12, rows.size());
        // Interval cannot change while measuring
        btn(R.id.btn_start).performClick();
        assertFalse(sp.isEnabled());
        LuxSession.get(act).setIntervalMs(1000);
        assertEquals(5000, LuxSession.get(act).intervalMs());
    }

    // ---------- calibration ----------

    @Test
    public void calibrationFactorScalesDisplayAndIsValidated() {
        Sensor s = defaultSensor();
        launch();
        EditText et = act.findViewById(R.id.et_cal);
        et.setText("abc");
        btn(R.id.btn_cal_apply).performClick();
        assertEquals(act.getString(R.string.msg_bad_factor), text(R.id.tv_message));
        et.setText("500");
        btn(R.id.btn_cal_apply).performClick();
        assertEquals(1.0, LuxSession.get(act).calibrationFactor(), 0);
        et.setText("1,25"); // comma decimal keyboards
        btn(R.id.btn_cal_apply).performClick();
        assertEquals(1.25, LuxSession.get(act).calibrationFactor(), 1e-12);
        btn(R.id.btn_start).performClick();
        TestSensors.send(s, 200f);
        assertEquals("250.0", text(R.id.tv_lux));
        assertTrue(text(R.id.tv_cal_badge).contains("1.25"));
        assertTrue(text(R.id.tv_cal_badge).contains("raw 200.0"));
        assertFalse(et.isEnabled());
        btn(R.id.btn_stop).performClick();
        btn(R.id.btn_cal_default).performClick();
        assertEquals(1.0, LuxSession.get(act).calibrationFactor(), 0);
        assertEquals("—", text(R.id.tv_lux)); // stopped: no live value
        assertEquals("200.0 lx", text(R.id.tv_max)); // stats rescale with the factor
    }

    // ---------- CSV ----------

    @Test
    public void csvHasMetadataHeaderAndRealReadings() throws Exception {
        Sensor s = defaultSensor();
        launch();
        LuxSession.get(act).setCalibrationFactor(2.0);
        btn(R.id.btn_start).performClick();
        idle(3_000); // no reading yet: no rows may be invented
        TestSensors.send(s, 150f);
        idle(3_000);
        TestSensors.send(s, 50f);
        idle(2_000);
        btn(R.id.btn_stop).performClick();
        String csv = recordingText();
        assertTrue(csv.startsWith("# app: Pocket Lux Meter 0.1\n"));
        assertTrue(csv.contains("# sensor_name: TMD3725 Ambient Light\n"));
        assertTrue(csv.contains("# sensor_vendor: AMS\n"));
        assertTrue(csv.contains("# sensor_max_range_lx: 65535.0\n"));
        assertTrue(csv.contains("# calibration_factor: 2.0\n"));
        assertTrue(csv.contains("\ntimestamp_local,unix_time_ms,elapsed_s,lux_raw,calibration_factor,lux_corrected,cumulative_lux_hours,readings_in_interval\n"));
        assertTrue(csv.contains("\n# stopped: "));
        List<String> rows = dataRows(csv);
        assertEquals(5, rows.size());
        String[] first = rows.get(0).split(",");
        assertEquals(8, first.length);
        assertEquals("150", first[3]);
        assertEquals("2", first[4]);
        assertEquals("300", first[5]);
        String[] last = rows.get(rows.size() - 1).split(",");
        assertEquals("50", last[3]);
        assertEquals("100", last[5]);
        // corrected lux-hours: 300 lx for 3 s + 100 lx for 2 s = 1100 lx·s
        assertEquals(1100 / 3600.0, Double.parseDouble(last[6]), 3 / 3600.0); // few-ms timing tolerance
        assertEquals(String.valueOf(1), first[7]);
        for (int i = 1; i < rows.size(); i++) { // one row per second of measuring time
            double a = Double.parseDouble(rows.get(i - 1).split(",")[2]);
            double b = Double.parseDouble(rows.get(i).split(",")[2]);
            assertEquals(1.0, b - a, 0.01);
        }
        String path = act.getString(R.string.last_file, LuxSession.get(act).lastFilePath());
        assertEquals(path, text(R.id.tv_last_file));
        assertTrue(text(R.id.tv_last_file).contains("Download/LuxMeter/LuxMeter_"));
    }

    @Test
    public void everyStartMakesANewFileAndNothingIsOverwritten() throws Exception {
        Sensor s = defaultSensor();
        launch();
        for (int i = 0; i < 3; i++) { // same second: names must still differ
            btn(R.id.btn_start).performClick();
            TestSensors.send(s, 10f + i);
            idle(1_000);
            btn(R.id.btn_stop).performClick();
        }
        List<String> names = new ArrayList<>();
        List<String> contents = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 29) {
            for (FakeMediaStore.Row r : FakeMediaStore.rows) {
                names.add(r.name);
                contents.add(new String(Files.readAllBytes(r.file.toPath()), StandardCharsets.UTF_8));
            }
        } else {
            for (File f : RecordingStore.legacyDir().listFiles()) {
                names.add(f.getName());
                contents.add(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            }
        }
        assertEquals(3, names.size());
        assertEquals(3, new java.util.HashSet<>(names).size());
        for (String n : names) assertTrue(n, n.matches("LuxMeter_\\d{8}_\\d{6}(_\\d+)?\\.csv"));
        int found = 0;
        for (String c : contents) {
            for (int i = 0; i < 3; i++) if (dataRows(c).get(0).split(",")[3].equals(String.valueOf(10 + i))) found |= 1 << i;
        }
        assertEquals(7, found);
    }

    @Test
    public void recordingCanBeTurnedOff() {
        Sensor s = defaultSensor();
        launch();
        ((Switch) act.findViewById(R.id.sw_record)).setChecked(false);
        btn(R.id.btn_start).performClick();
        TestSensors.send(s, 10f);
        idle(3_000);
        btn(R.id.btn_stop).performClick();
        assertEquals(0, FakeMediaStore.rows.size());
        if (Build.VERSION.SDK_INT < 29) {
            File[] f = RecordingStore.legacyDir().listFiles();
            assertTrue(f == null || f.length == 0);
        }
        assertEquals(act.getString(R.string.last_file_none), text(R.id.tv_last_file));
        assertFalse(btn(R.id.btn_export).isEnabled());
    }

    @Test
    public void exportSharesTheLastCsvWithReadPermission() {
        Sensor s = defaultSensor();
        launch();
        btn(R.id.btn_start).performClick();
        TestSensors.send(s, 10f);
        idle(2_000);
        btn(R.id.btn_stop).performClick();
        assertTrue(btn(R.id.btn_export).isEnabled());
        btn(R.id.btn_export).performClick();
        Intent chooser = shadowOf(act).getNextStartedActivity();
        assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
        Intent send = chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertEquals(Intent.ACTION_SEND, send.getAction());
        assertEquals("text/csv", send.getType());
        Uri uri = send.getParcelableExtra(Intent.EXTRA_STREAM);
        assertEquals(LuxSession.get(act).lastFileUri(), uri);
        assertEquals("content", uri.getScheme());
        assertNotEquals(0, send.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (Build.VERSION.SDK_INT < 29) {
            assertEquals("org.pocketlab.luxmeter.files", uri.getAuthority());
        }
    }

    // ---------- lifecycle ----------

    @Test
    public void rotationKeepsMeasuring() {
        Sensor s = defaultSensor();
        launch();
        btn(R.id.btn_start).performClick();
        TestSensors.send(s, 77f);
        idle(2_000);
        controller.configurationChange(withOrientation(android.content.res.Configuration.ORIENTATION_LANDSCAPE));
        act = controller.get();
        assertTrue(LuxSession.get(act).isMeasuring());
        assertEquals("77.0", text(R.id.tv_lux));
    }

    @Test
    public void recreatedActivityContinuesTheSameSession() {
        Sensor s = defaultSensor();
        launch();
        btn(R.id.btn_start).performClick();
        TestSensors.send(s, 33f);
        idle(1_000);
        controller.recreate(); // what Android does on rotation
        act = controller.get();
        assertTrue(LuxSession.get(act).isMeasuring());
        assertEquals("33.0", text(R.id.tv_lux));
        TestSensors.send(s, 44f);
        assertEquals("44.0", text(R.id.tv_lux));
    }

    @Test
    public void leavingTheAppStopsMeasuringHonestly() throws Exception {
        Sensor s = defaultSensor();
        launch();
        btn(R.id.btn_start).performClick();
        TestSensors.send(s, 10f);
        idle(2_000);
        controller.pause().stop();
        assertFalse(LuxSession.get(act).isMeasuring());
        assertTrue(recordingText().contains("(Measuring stopped because the app left the screen.)"));
        controller.start().resume();
        assertEquals(act.getString(R.string.msg_paused_background), text(R.id.tv_message));
    }

    // ---------- storage ----------

    @Test
    @Config(sdk = {26, 28})
    public void androidEightAndNineAskForStoragePermissionFirst() {
        shadowOf(app).denyPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        Sensor s = defaultSensor();
        launch();
        btn(R.id.btn_start).performClick();
        assertFalse(LuxSession.get(act).isMeasuring());
        ShadowActivity.PermissionsRequest req = shadowOf(act).getLastRequestedPermission();
        assertNotNull(req);
        assertEquals(Manifest.permission.WRITE_EXTERNAL_STORAGE, req.requestedPermissions[0]);
        // denied
        act.onRequestPermissionsResult(MainActivity.REQ_PERMISSION,
                new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, new int[]{-1});
        assertEquals(act.getString(R.string.msg_permission_needed), text(R.id.tv_message));
        assertFalse(LuxSession.get(act).isMeasuring());
        // granted
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        btn(R.id.btn_start).performClick();
        assertTrue(LuxSession.get(act).isMeasuring());
        TestSensors.send(s, 1f);
        idle(1_000);
        btn(R.id.btn_stop).performClick();
        File dir = RecordingStore.legacyDir();
        assertEquals(new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "LuxMeter"), dir);
        assertEquals(1, dir.listFiles().length);
    }

    @Test
    @Config(sdk = {29, 30, 33, 35, 36})
    public void androidTenAndLaterNeedNoPermission() {
        shadowOf(app).denyPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        defaultSensor();
        launch();
        btn(R.id.btn_start).performClick();
        assertTrue(LuxSession.get(act).isMeasuring());
        assertNull(shadowOf(act).getLastRequestedPermission());
        assertEquals(1, FakeMediaStore.rows.size());
    }

    @Test
    public void choosingAFolderOpensTheSystemPicker() {
        defaultSensor();
        launch();
        btn(R.id.btn_choose_folder).performClick();
        Intent i = shadowOf(act).getNextStartedActivity();
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, i.getAction());
        assertEquals("Documents/Lux", MainActivity.folderLabel(
                Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FLux")));
        assertFalse(btn(R.id.btn_default_folder).isEnabled());
    }

    @Test
    public void fileCreationFailureStopsStartWithAMessage() {
        defaultSensor();
        launch();
        // A chosen folder that no longer exists
        LuxSession.get(act).setStorageTree(
                Uri.parse("content://com.example.gone/tree/primary%3AGone"), "Gone");
        btn(R.id.btn_start).performClick();
        assertFalse(LuxSession.get(act).isMeasuring());
        assertTrue(text(R.id.tv_message).startsWith("Could not create the CSV file"));
        assertTrue(shadowOf(TestSensors.manager()).getListeners().isEmpty());
        assertTrue(btn(R.id.btn_default_folder).isEnabled());
        btn(R.id.btn_default_folder).performClick();
        assertEquals("Download/LuxMeter/", text(R.id.tv_storage));
    }

    // ---------- layouts ----------

    @Test
    @Config(qualifiers = "land")
    public void landscapeLayoutHasEveryControl() {
        defaultSensor();
        launch();
        assertNotNull(act.findViewById(R.id.scroll_right));
        everyControlPresent();
    }

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1280dp-port-xhdpi")
    public void tabletPortraitHasEveryControl() {
        defaultSensor();
        launch();
        everyControlPresent();
        float readout = tv(R.id.tv_lux).getTextSize() / act.getResources().getDisplayMetrics().scaledDensity;
        assertTrue("tablet read-out is larger", readout > 100);
    }

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h800dp-land-xhdpi")
    public void tabletLandscapeHasEveryControl() {
        defaultSensor();
        launch();
        assertNotNull(act.findViewById(R.id.scroll_right));
        everyControlPresent();
    }

    @Test
    @Config(qualifiers = "night")
    public void darkThemeUsesHighContrastColours() {
        defaultSensor();
        launch();
        assertEquals(0xFFFFFFFF, tv(R.id.tv_lux).getCurrentTextColor());
        everyControlPresent();
    }

    private void everyControlPresent() {
        int[] ids = {R.id.tv_lux, R.id.tv_state, R.id.tv_min, R.id.tv_max, R.id.tv_avg, R.id.tv_exposure,
                R.id.btn_start, R.id.btn_stop, R.id.btn_reset, R.id.graph, R.id.sp_interval, R.id.sw_record,
                R.id.et_cal, R.id.btn_cal_apply, R.id.btn_export, R.id.btn_choose_folder,
                R.id.tv_sensor_name, R.id.tv_sensor_vendor, R.id.tv_sensor_resolution, R.id.tv_sensor_range};
        for (int id : ids) {
            View v = act.findViewById(id);
            assertNotNull(act.getResources().getResourceEntryName(id), v);
            assertEquals(act.getResources().getResourceEntryName(id), View.VISIBLE, v.getVisibility());
        }
        assertTrue(btn(R.id.btn_start).getMinimumHeight() >= 0);
        float minTouch = 48 * act.getResources().getDisplayMetrics().density;
        for (int id : new int[]{R.id.btn_start, R.id.btn_stop, R.id.btn_reset}) {
            View v = act.findViewById(id);
            assertTrue("touch target 48dp", v.getLayoutParams().height >= minTouch);
        }
    }

    private static android.content.res.Configuration withOrientation(int o) {
        android.content.res.Configuration c = new android.content.res.Configuration(
                RuntimeEnvironment.getApplication().getResources().getConfiguration());
        c.orientation = o;
        return c;
    }
}
