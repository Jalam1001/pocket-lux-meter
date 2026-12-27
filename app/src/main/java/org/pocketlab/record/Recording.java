package org.pocketlab.record;

import android.net.Uri;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.Charset;

/** One open CSV file. Every line is flushed so a crash loses at most one row. */
public final class Recording {

    public final Uri uri;            // content:// URI used for sharing
    public final String displayPath; // shown to the user
    public final String fileName;
    private final Writer writer;
    private boolean closed;
    private long rows;

    Recording(Uri uri, String displayPath, String fileName, OutputStream out) {
        this.uri = uri;
        this.displayPath = displayPath;
        this.fileName = fileName;
        this.writer = new OutputStreamWriter(out, Charset.forName("UTF-8"));
    }

    public void write(String text) throws IOException {
        if (closed) return;
        writer.write(text);
        writer.flush();
    }

    public void writeRow(String row) throws IOException {
        write(row);
        rows++;
    }

    public long rows() { return rows; }

    public void close() {
        if (closed) return;
        closed = true;
        try {
            writer.close();
        } catch (IOException ignored) {
        }
    }

    public boolean isClosed() { return closed; }
}
