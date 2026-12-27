package org.pocketlab.record;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * CSV text for recordings. Always uses a dot as decimal separator and comma
 * as field separator, whatever the phone's language. Lines starting with '#'
 * are metadata (pandas: comment='#').
 */
public final class CsvFormat {

    public static final String HEADER =
            "timestamp_local,unix_time_ms,elapsed_s,lux_raw,calibration_factor,lux_corrected,"
                    + "cumulative_lux_hours,readings_in_interval";

    private CsvFormat() {}

    /** File name like LuxMeter_20261227_021530.csv (local time). */
    public static String fileName(long unixMs, TimeZone tz, int attempt) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US);
        f.setTimeZone(tz);
        String base = "LuxMeter_" + f.format(new Date(unixMs));
        return attempt <= 1 ? base + ".csv" : base + "_" + attempt + ".csv";
    }

    /** ISO 8601 local time with UTC offset, milliseconds. */
    public static String isoLocal(long unixMs, TimeZone tz) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US);
        f.setTimeZone(tz);
        return f.format(new Date(unixMs));
    }

    /** Metadata block: each entry becomes a "# key: value" line. */
    public static String metadata(List<String[]> entries) {
        StringBuilder b = new StringBuilder();
        for (String[] e : entries) {
            b.append("# ").append(clean(e[0])).append(": ").append(clean(e[1])).append('\n');
        }
        return b.toString();
    }

    public static String comment(String text) {
        return "# " + clean(text) + "\n";
    }

    public static String row(long unixMs, TimeZone tz, double elapsedS, double luxRaw,
                             double factor, double cumulativeLuxHours, long readingsInInterval) {
        return String.format(Locale.US, "%s,%d,%.3f,%s,%s,%s,%.6f,%d\n",
                isoLocal(unixMs, tz), unixMs, elapsedS,
                number(luxRaw), number(factor), number(luxRaw * factor),
                cumulativeLuxHours, readingsInInterval);
    }

    /** Plain decimal with up to 4 decimals, no exponent, dot separator. */
    static String number(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "";
        String s = String.format(Locale.US, "%.4f", v);
        if (s.indexOf('.') >= 0) {
            int end = s.length();
            while (end > 0 && s.charAt(end - 1) == '0') end--;
            if (end > 0 && s.charAt(end - 1) == '.') end--;
            s = s.substring(0, end);
        }
        if (s.equals("-0")) s = "0";
        return s;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\n', ' ').replace('\r', ' ');
    }
}
