package org.pocketlab.luxmeter;

import android.content.ContentProvider;
import android.content.ContentUris;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Stand-in for Android's MediaStore provider (Robolectric has none). It
 * stores rows in memory and files in a temp folder, and renames a duplicate
 * display name the way MediaStore does. It checks how the app CALLS
 * MediaStore; it does not prove how a real phone's MediaStore behaves.
 */
public class FakeMediaStore extends ContentProvider {
    static final List<Row> rows = new ArrayList<>();
    static File dir;

    static final class Row {
        long id; String name; String relPath; String mime; File file;
    }

    static void clear() {
        rows.clear();
        try {
            dir = File.createTempFile("media", "");
            dir.delete();
            dir.mkdirs();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    static Row find(String name) {
        for (Row r : rows) if (r.name.equals(name)) return r;
        return null;
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public Uri insert(Uri uri, ContentValues v) {
        Row r = new Row();
        r.id = rows.size() + 1;
        r.name = v.getAsString(MediaStore.MediaColumns.DISPLAY_NAME);
        r.relPath = v.getAsString(MediaStore.MediaColumns.RELATIVE_PATH);
        r.mime = v.getAsString(MediaStore.MediaColumns.MIME_TYPE);
        String base = r.name;
        int k = 1;
        while (exists(r.relPath, r.name)) r.name = base.replace(".csv", " (" + (k++) + ").csv");
        r.file = new File(dir, r.id + "_" + r.name);
        rows.add(r);
        return ContentUris.withAppendedId(uri, r.id);
    }

    private static boolean exists(String rel, String name) {
        for (Row x : rows) if (x.relPath.equals(rel) && x.name.equals(name)) return true;
        return false;
    }

    private static Row byUri(Uri uri) {
        try {
            long id = ContentUris.parseId(uri);
            for (Row r : rows) if (r.id == id) return r;
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    @Override
    public Cursor query(Uri uri, String[] proj, String sel, String[] args, String sort) {
        MatrixCursor c = new MatrixCursor(new String[]{MediaStore.MediaColumns.DISPLAY_NAME});
        Row one = byUri(uri);
        if (one != null) {
            c.addRow(new Object[]{one.name});
            return c;
        }
        for (Row r : rows) {
            if (args == null || args.length == 0 || r.relPath.equals(args[0])) c.addRow(new Object[]{r.name});
        }
        return c;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Row r = byUri(uri);
        if (r == null) throw new FileNotFoundException(uri.toString());
        return ParcelFileDescriptor.open(r.file,
                ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_READ_WRITE
                        | (mode.contains("t") || mode.equals("w") ? ParcelFileDescriptor.MODE_TRUNCATE : 0));
    }

    @Override public String getType(Uri uri) { return "text/csv"; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
