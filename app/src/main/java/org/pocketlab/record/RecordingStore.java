package org.pocketlab.record;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.TimeZone;

/**
 * Creates new CSV files. Default location is Download/LuxMeter/; the user
 * can pick another folder (Storage Access Framework). A file that already
 * exists is never opened for writing: a free name is chosen instead.
 */
public final class RecordingStore {

    public static final String FOLDER = "LuxMeter";
    public static final String DEFAULT_LABEL = "Download/" + FOLDER + "/";
    static final int MAX_ATTEMPTS = 99;

    private RecordingStore() {}

    /** True when the default location needs the storage permission first (Android 8 and 9). */
    public static boolean defaultNeedsPermission(Context c) {
        return Build.VERSION.SDK_INT < 29
                && c.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED;
    }

    /**
     * @param treeUri folder chosen by the user, or null for Download/LuxMeter/
     * @param treeLabel readable name of that folder
     */
    public static Recording create(Context c, Uri treeUri, String treeLabel, long unixMs)
            throws IOException {
        TimeZone tz = TimeZone.getDefault();
        if (treeUri != null) return createInTree(c, treeUri, treeLabel, unixMs, tz);
        if (Build.VERSION.SDK_INT >= 29) return createInMediaStore(c, unixMs, tz);
        return createLegacy(c, unixMs, tz);
    }

    // Android 10+: MediaStore Downloads collection, Download/LuxMeter/.
    private static Recording createInMediaStore(Context c, long unixMs, TimeZone tz)
            throws IOException {
        ContentResolver r = c.getContentResolver();
        Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        String relPath = Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER + "/";
        Set<String> taken = new HashSet<>();
        Cursor cur = null;
        try {
            cur = r.query(collection, new String[]{MediaStore.MediaColumns.DISPLAY_NAME},
                    MediaStore.MediaColumns.RELATIVE_PATH + "=?", new String[]{relPath}, null);
            if (cur != null) while (cur.moveToNext()) taken.add(cur.getString(0));
        } catch (RuntimeException ignored) {
            // Listing is only a courtesy; MediaStore itself also refuses duplicates.
        } finally {
            if (cur != null) cur.close();
        }
        String name = freeName(unixMs, tz, taken);
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, "text/csv");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, relPath);
        Uri uri = r.insert(collection, v);
        if (uri == null) throw new IOException("Android refused to create the file in Downloads");
        String actual = name;
        try {
            cur = r.query(uri, new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null);
            if (cur != null && cur.moveToFirst() && cur.getString(0) != null) actual = cur.getString(0);
        } catch (RuntimeException ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        OutputStream out = r.openOutputStream(uri, "w");
        if (out == null) throw new IOException("Could not open the new file");
        return new Recording(uri, DEFAULT_LABEL + actual, actual, out);
    }

    // Android 8 and 9: plain file in the public Download folder.
    private static Recording createLegacy(Context c, long unixMs, TimeZone tz) throws IOException {
        if (defaultNeedsPermission(c)) throw new IOException("Storage permission not granted");
        File dir = legacyDir();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
        for (int i = 1; i <= MAX_ATTEMPTS; i++) {
            String name = CsvFormat.fileName(unixMs, tz, i);
            File f = new File(dir, name);
            if (f.createNewFile()) { // atomic: false if it already exists
                Uri uri = LegacyFileProvider.uriFor(name);
                return new Recording(uri, DEFAULT_LABEL + name, name, new FileOutputStream(f, true));
            }
        }
        throw new IOException("No free file name");
    }

    public static File legacyDir() {
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        return new File(downloads, FOLDER);
    }

    // Folder picked by the user.
    private static Recording createInTree(Context c, Uri tree, String label, long unixMs,
                                          TimeZone tz) throws IOException {
        ContentResolver r = c.getContentResolver();
        String treeDocId = DocumentsContract.getTreeDocumentId(tree);
        Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, treeDocId);
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeDocId);
        Set<String> taken = new HashSet<>();
        Cursor cur = null;
        try {
            cur = r.query(children, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                    null, null, null);
            if (cur != null) while (cur.moveToNext()) taken.add(cur.getString(0));
        } catch (RuntimeException e) {
            throw new IOException("The chosen folder is no longer available. Choose it again.");
        } finally {
            if (cur != null) cur.close();
        }
        String name = freeName(unixMs, tz, taken);
        Uri doc;
        try {
            doc = DocumentsContract.createDocument(r, parent, "text/csv", name);
        } catch (Exception e) {
            throw new IOException("Could not create a file in the chosen folder");
        }
        if (doc == null) throw new IOException("Could not create a file in the chosen folder");
        String actual = name;
        try {
            cur = r.query(doc, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                    null, null, null);
            if (cur != null && cur.moveToFirst() && cur.getString(0) != null) actual = cur.getString(0);
        } catch (RuntimeException ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        OutputStream out = r.openOutputStream(doc, "w");
        if (out == null) throw new IOException("Could not open the new file");
        String where = (label == null || label.isEmpty()) ? "Chosen folder/" : label + "/";
        return new Recording(doc, where + actual, actual, out);
    }

    static String freeName(long unixMs, TimeZone tz, Set<String> taken) throws IOException {
        for (int i = 1; i <= MAX_ATTEMPTS; i++) {
            String name = CsvFormat.fileName(unixMs, tz, i);
            if (!taken.contains(name)) return name;
        }
        throw new IOException("No free file name");
    }
}
