package org.pocketlab.luxmeter;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.hardware.Sensor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.pocketlab.record.LegacyFileProvider;
import org.pocketlab.record.RecordingStore;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 29, 33, 36})
public class StorageAndLongRunTest {

    @Before public void setUp() {
        Locale.setDefault(Locale.US);
        LuxSession.clearForTests();
        RuntimeEnvironment.getApplication().getSharedPreferences("settings", 0).edit().clear().commit();
        FakeMediaStore.clear();
        Robolectric.setupContentProvider(FakeMediaStore.class, MediaStore.AUTHORITY);
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        FakeFolder.files.clear();
    }

    @After public void tearDown() { LuxSession.clearForTests(); }

    /**
     * Minimal stand-in for a folder picked in the system file picker. It
     * answers the same calls a documents provider gets from DocumentsContract
     * (list children, create document, open document).
     */
    public static class FakeFolder extends android.content.ContentProvider {
        static final String AUTH = "org.pocketlab.test.folder";
        static final Map<String, File> files = new LinkedHashMap<>();
        static File dir;

        @Override public boolean onCreate() {
            try {
                dir = Files.createTempDirectory("folder").toFile();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            return true;
        }

        @Override public Cursor query(Uri uri, String[] p, String sel, String[] args, String sort) {
            MatrixCursor c = new MatrixCursor(new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME});
            if (uri.getPathSegments().contains("children")) {
                for (String n : files.keySet()) c.addRow(new Object[]{n});
            } else {
                String id = DocumentsContract.getDocumentId(uri);
                c.addRow(new Object[]{id.substring(id.indexOf('/') + 1)});
            }
            return c;
        }

        @Override public android.os.Bundle call(String method, String arg, android.os.Bundle extras) {
            assertEquals("android:createDocument", method);
            Uri parent = extras.getParcelable("uri");
            String name = extras.getString(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
            assertEquals("text/csv", extras.getString(DocumentsContract.Document.COLUMN_MIME_TYPE));
            if (files.containsKey(name)) throw new IllegalStateException("app asked for a name that exists: " + name);
            files.put(name, new File(dir, name));
            String parentId = DocumentsContract.getDocumentId(parent);
            Uri doc = DocumentsContract.buildDocumentUriUsingTree(parent, parentId + "/" + name);
            android.os.Bundle out = new android.os.Bundle();
            out.putParcelable("uri", doc);
            return out;
        }

        @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            String id = DocumentsContract.getDocumentId(uri);
            File f = files.get(id.substring(id.indexOf('/') + 1));
            if (f == null) throw new FileNotFoundException(id);
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_READ_WRITE);
        }

        @Override public String getType(Uri uri) { return "text/csv"; }
        @Override public Uri insert(Uri uri, android.content.ContentValues v) { return null; }
        @Override public int delete(Uri uri, String s, String[] a) { return 0; }
        @Override public int update(Uri uri, android.content.ContentValues v, String s, String[] a) { return 0; }
    }

    @Test public void chosenFolderReceivesNewFilesWithFreeNames() throws Exception {
        Robolectric.setupContentProvider(FakeFolder.class, FakeFolder.AUTH);
        Uri tree = DocumentsContract.buildTreeDocumentUri(FakeFolder.AUTH, "primary:Lux");
        Sensor s = TestSensors.addLightSensor("ALS", "Vendor", 1, 10000);
        LuxSession ss = LuxSession.get(RuntimeEnvironment.getApplication());
        ss.setStorageTree(tree, "Lux");
        assertEquals("Lux/", ss.storageLabel());

        for (int i = 0; i < 2; i++) {
            assertNull(ss.start());
            TestSensors.send(s, 5);
            ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
            ss.stop(null);
        }
        assertEquals(2, FakeFolder.files.size());
        for (File f : FakeFolder.files.values()) {
            String csv = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            assertTrue(csv.contains("\ntimestamp_local,"));
            assertTrue(csv.contains(",5,1,5,"));
        }
        assertTrue(ss.lastFilePath().startsWith("Lux/LuxMeter_"));
        assertEquals(0, FakeMediaStore.rows.size());
    }

    @Test @Config(sdk = 26)
    public void androidEightSharesFilesThroughTheAppsOwnReadOnlyProvider() throws Exception {
        Robolectric.setupContentProvider(LegacyFileProvider.class, LegacyFileProvider.AUTHORITY);
        Sensor s = TestSensors.addLightSensor("ALS", "Vendor", 1, 10000);
        LuxSession ss = LuxSession.get(RuntimeEnvironment.getApplication());
        assertNull(ss.start());
        TestSensors.send(s, 12);
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
        ss.stop(null);
        Uri uri = ss.lastFileUri();
        assertEquals(LegacyFileProvider.AUTHORITY, uri.getAuthority());
        android.content.ContentResolver r = RuntimeEnvironment.getApplication().getContentResolver();
        try (Cursor c = r.query(uri, null, null, null, null)) {
            assertTrue(c.moveToFirst());
            assertEquals(uri.getLastPathSegment(), c.getString(c.getColumnIndex(OpenableColumns.DISPLAY_NAME)));
            assertTrue(c.getLong(c.getColumnIndex(OpenableColumns.SIZE)) > 100);
        }
        ParcelFileDescriptor pfd = r.openFileDescriptor(uri, "r");
        byte[] all = Files.readAllBytes(RecordingStore.legacyDir().toPath().resolve(uri.getLastPathSegment()));
        assertTrue(new String(all, StandardCharsets.UTF_8).contains(",12,1,12,"));
        pfd.close();
        // Only recordings in Download/LuxMeter are served, read-only
        try {
            r.openFileDescriptor(Uri.parse("content://" + LegacyFileProvider.AUTHORITY + "/..%2F..%2Fetc%2Fpasswd"), "r");
            fail("path outside the folder was served");
        } catch (FileNotFoundException expected) {
        }
        try {
            r.openFileDescriptor(uri, "w");
            fail("write access was granted");
        } catch (FileNotFoundException expected) {
        }
    }

    @Test public void eightHourSessionAtFastestIntervalStaysBoundedAndExact() throws Exception {
        Sensor s = TestSensors.addLightSensor("ALS", "Vendor", 1, 10000);
        LuxSession ss = LuxSession.get(RuntimeEnvironment.getApplication());
        ss.setIntervalMs(250);
        assertNull(ss.start());
        // 8 h: light alternates 100 lx / 300 lx every 10 minutes
        for (int block = 0; block < 48; block++) {
            TestSensors.send(s, block % 2 == 0 ? 100 : 300);
            ShadowLooper.idleMainLooper(10, TimeUnit.MINUTES);
        }
        assertEquals(200, ss.averageLux(), 0.01);
        assertEquals(1600, ss.luxHours(), 0.1);           // 200 lx x 8 h
        assertEquals(8 * 3600, ss.coveredSeconds(), 0.5);
        assertTrue(ss.graph().size() <= LuxSession.GRAPH_CAPACITY);
        assertTrue(ss.graph().time(0) < 60);              // session start still on the graph
        long rows = ss.recordingRows();
        ss.stop(null);
        assertEquals(8 * 3600 * 4, rows, 2);              // one row every 0.25 s
    }

    @Test @Config(sdk = 33)
    public void allTextColoursMeetWcagAaa() throws Exception {
        for (String dir : new String[]{"values", "values-night"}) {
            Map<String, String> c = colours(new File("app/src/main/res/" + dir + "/colors.xml"));
            String[][] pairs = {
                    {"text_primary", "bg"}, {"text_primary", "surface"}, {"text_secondary", "surface"},
                    {"text_secondary", "bg"}, {"accent", "surface"}, {"warning", "surface"},
                    {"graph_line", "surface"}, {"btn_text", "btn_start"}, {"btn_text", "btn_stop"},
                    {"btn_text", "btn_neutral"}, {"text_primary", "surface"}};
            for (String[] p : pairs) {
                double r = contrast(c.get(p[0]), c.get(p[1]));
                assertTrue(dir + " " + p[0] + " on " + p[1] + " = " + r, r >= 7.0);
            }
            assertTrue(dir + " grid lines", contrast(c.get("graph_grid"), c.get("surface")) >= 3.0);
        }
    }

    private static Map<String, String> colours(File f) throws IOException {
        if (!f.exists()) f = new File(System.getProperty("plm.root", "/root/plm"), f.getPath());
        String xml = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        Map<String, String> m = new LinkedHashMap<>();
        Matcher x = Pattern.compile("<color name=\"([a-z_]+)\">#([0-9A-Fa-f]{6})</color>").matcher(xml);
        while (x.find()) m.put(x.group(1), x.group(2));
        return m;
    }

    private static double lum(String hex) {
        double[] c = new double[3];
        for (int i = 0; i < 3; i++) {
            double v = Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16) / 255.0;
            c[i] = v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    static double contrast(String a, String b) {
        double x = lum(a), y = lum(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }
}
