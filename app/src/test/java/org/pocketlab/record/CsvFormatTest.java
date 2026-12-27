package org.pocketlab.record;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.TimeZone;

public class CsvFormatTest {
    static final TimeZone NY = TimeZone.getTimeZone("America/New_York");
    static final long T = 1798337730123L; // 2026-12-27T02:15:30.123Z

    @Test public void rowUsesDotDecimalsEvenInCommaLocales() {
        Locale old = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            String r = CsvFormat.row(T, NY, 12.5, 1234.5678, 1.25, 0.1234567, 3);
            assertEquals("2026-12-26T21:15:30.123-05:00,1798337730123,12.500,1234.5678,1.25,1543.2098,0.123457,3\n", r);
        } finally {
            Locale.setDefault(old);
        }
    }

    @Test public void headerHasEightColumnsLikeRows() {
        String r = CsvFormat.row(T, NY, 0, 1, 1, 0, 1);
        assertEquals(CsvFormat.HEADER.split(",").length, r.trim().split(",").length);
    }

    @Test public void numbersHaveNoExponentAndNoTrailingZeros() {
        assertEquals("0", CsvFormat.number(0));
        assertEquals("120000", CsvFormat.number(120000));
        assertEquals("0.0001", CsvFormat.number(0.0001));
        assertEquals("3.5", CsvFormat.number(3.5));
        assertEquals("", CsvFormat.number(Double.NaN));
    }

    @Test public void fileNamesAreTimestampedAndSuffixedWhenTaken() throws Exception {
        assertEquals("LuxMeter_20261226_211530.csv", CsvFormat.fileName(T, NY, 1));
        assertEquals("LuxMeter_20261226_211530_2.csv", CsvFormat.fileName(T, NY, 2));
        String free = RecordingStore.freeName(T, NY, new HashSet<>(Arrays.asList(
                "LuxMeter_20261226_211530.csv", "LuxMeter_20261226_211530_2.csv")));
        assertEquals("LuxMeter_20261226_211530_3.csv", free);
    }

    @Test public void metadataLinesAreCommentsAndSingleLine() {
        String m = CsvFormat.metadata(Arrays.asList(new String[][]{{"sensor_name", "TMD\nevil"}}));
        assertEquals("# sensor_name: TMD evil\n", m);
    }
}
