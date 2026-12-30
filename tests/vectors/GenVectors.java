package org.pocketlab.record;

import org.pocketlab.measure.ExposureStats;
import org.pocketlab.measure.SampleBuffer;

import java.util.*;

/** Writes test vectors from the Android app's own Java classes, so the web
 *  app's WebAssembly core and JavaScript ports are checked against them. */
public class GenVectors {
    static StringBuilder o = new StringBuilder();
    static String d(double v) { return Double.isNaN(v) ? "null" : Double.toString(v); }

    public static void main(String[] a) {
        Random r = new Random(20261230L);
        o.append("{\"stats\":[");
        for (int c = 0; c < 40; c++) {
            if (c > 0) o.append(',');
            ExposureStats s = new ExposureStats();
            o.append("{\"ops\":[");
            long tMs = 0; boolean first = true;
            int n = 20 + r.nextInt(200);
            for (int i = 0; i < n; i++) {
                tMs += r.nextInt(5000);
                long ns = tMs * 1_000_000L;
                int k = r.nextInt(100);
                String op; double v = 0;
                if (k < 80) { op = "reading"; v = Math.round(r.nextDouble() * 2000 * 100) / 100.0; s.onReading(ns, v); }
                else if (k < 88) { op = "start"; s.start(ns); }
                else if (k < 95) { op = "stop"; s.stop(ns); }
                else { op = "reset"; s.reset(ns); }
                if (i == 0) { op = "start"; s = new ExposureStats(); s.start(ns); }
                long q = ns + r.nextInt(3000) * 1_000_000L;
                if (!first) o.append(',');
                first = false;
                o.append("{\"op\":\"").append(op).append("\",\"t\":").append(tMs).append(",\"v\":").append(d(v))
                 .append(",\"q\":").append(q / 1_000_000L)
                 .append(",\"running\":").append(s.isRunning()).append(",\"hasValue\":").append(s.hasValue())
                 .append(",\"min\":").append(d(s.min())).append(",\"max\":").append(d(s.max()))
                 .append(",\"count\":").append(s.readingCount())
                 .append(",\"covered\":").append(d(s.coveredSeconds(q)))
                 .append(",\"avg\":").append(d(s.timeWeightedAverage(q)))
                 .append(",\"hours\":").append(d(s.valueHours(q))).append('}');
            }
            o.append("]}");
        }
        o.append("],\"numbers\":[");
        double[] fixedNums = {0, 1, -1, 0.5, 1.005, 2.675, 468.4, 0.00004, 0.00005, -0.00001, 1234.56789, 65535, 1e-7, 99.99995, 0.12345, 0.33333333, 1e6, 123456.0001};
        List<Double> nums = new ArrayList<>();
        for (double x : fixedNums) nums.add(x);
        for (int i = 0; i < 300; i++) nums.add((r.nextDouble() * 20000 - 100) / Math.pow(10, r.nextInt(5)));
        for (int i = 0; i < nums.size(); i++) {
            double x = nums.get(i);
            if (i > 0) o.append(',');
            o.append("{\"x\":").append(Double.toString(x))
             .append(",\"number\":\"").append(CsvFormat.number(x)).append('"')
             .append(",\"f3\":\"").append(String.format(Locale.US, "%.3f", x)).append('"')
             .append(",\"f6\":\"").append(String.format(Locale.US, "%.6f", x)).append("\"}");
        }
        o.append("],\"buffer\":");
        SampleBuffer b = new SampleBuffer(16);
        o.append("{\"capacity\":16,\"ops\":[");
        for (int i = 0; i < 200; i++) {
            if (i > 0) o.append(',');
            if (r.nextInt(10) == 0) { b.markBreak(); o.append("{\"op\":\"break\"}"); }
            else { float v = r.nextInt(1000); b.add(i, v); o.append("{\"op\":\"add\",\"t\":").append(i).append(",\"v\":").append(v).append('}'); }
        }
        o.append("],\"end\":{\"stride\":").append(b.stride()).append(",\"points\":[");
        for (int i = 0; i < b.size(); i++) {
            if (i > 0) o.append(',');
            o.append('[').append(b.time(i)).append(',').append(b.value(i)).append(',').append(b.breakBefore(i)).append(']');
        }
        o.append("]}}}");
        System.out.println(o);
    }
}
