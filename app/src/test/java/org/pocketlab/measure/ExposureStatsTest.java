package org.pocketlab.measure;

import static org.junit.Assert.*;

import org.junit.Test;

public class ExposureStatsTest {
    static final long S = 1_000_000_000L;

    @Test public void constantLightForOneHourIsItsOwnAverageAndLuxHours() {
        ExposureStats st = new ExposureStats();
        st.start(0);
        st.onReading(0, 100);
        assertEquals(100, st.timeWeightedAverage(3600 * S), 1e-9);
        assertEquals(100, st.valueHours(3600 * S), 1e-9);
        assertEquals(3600, st.coveredSeconds(3600 * S), 1e-9);
    }

    @Test public void stepChangeIsWeightedByTimeNotByReadingCount() {
        ExposureStats st = new ExposureStats();
        st.start(0);
        st.onReading(0, 100);
        // many readings at 300 lx in the second half must not outweigh the first half
        for (int i = 0; i < 100; i++) st.onReading(1800 * S + i * S / 100, 300);
        assertEquals(200, st.timeWeightedAverage(3600 * S), 1e-6);
        assertEquals(200, st.valueHours(3600 * S), 1e-6);
        assertEquals(100, st.min(), 0);
        assertEquals(300, st.max(), 0);
        assertEquals(101, st.readingCount());
    }

    @Test public void timeBeforeFirstReadingAndWhileStoppedIsNotCounted() {
        ExposureStats st = new ExposureStats();
        st.start(0);
        assertTrue(Double.isNaN(st.timeWeightedAverage(10 * S)));
        assertEquals(0, st.valueHours(10 * S), 0);
        st.onReading(10 * S, 50);   // first reading after 10 s
        st.stop(20 * S);            // 10 s at 50 lx
        assertEquals(10, st.coveredSeconds(1000 * S), 1e-9);
        st.start(1000 * S);
        st.onReading(1000 * S, 150);
        st.stop(1010 * S);          // 10 s at 150 lx
        assertEquals(20, st.coveredSeconds(5000 * S), 1e-9);
        assertEquals(100, st.timeWeightedAverage(5000 * S), 1e-9);
        assertEquals(2000.0 / 3600, st.valueHours(5000 * S), 1e-12);
    }

    @Test public void readingsWhileStoppedAreIgnored() {
        ExposureStats st = new ExposureStats();
        st.onReading(0, 999);
        assertEquals(0, st.readingCount());
        assertTrue(Double.isNaN(st.max()));
    }

    @Test public void resetWhileRunningKeepsCurrentValueAndRestartsIntegration() {
        ExposureStats st = new ExposureStats();
        st.start(0);
        st.onReading(0, 10);
        st.onReading(5 * S, 1000);
        st.reset(10 * S);
        assertEquals(1000, st.min(), 0);
        assertEquals(1000, st.max(), 0);
        assertEquals(0, st.valueHours(10 * S), 0);
        assertEquals(1000, st.timeWeightedAverage(20 * S), 1e-9);
        assertEquals(1000 * 10 / 3600.0, st.valueHours(20 * S), 1e-9);
    }

    @Test public void resetWhenStoppedClearsEverything() {
        ExposureStats st = new ExposureStats();
        st.start(0);
        st.onReading(0, 10);
        st.stop(S);
        st.reset(2 * S);
        assertEquals(0, st.readingCount());
        assertTrue(Double.isNaN(st.min()));
        assertEquals(0, st.coveredSeconds(3 * S), 0);
    }

    @Test public void zeroLuxIsAValidReading() {
        ExposureStats st = new ExposureStats();
        st.start(0);
        st.onReading(0, 0);
        assertTrue(st.hasValue());
        assertEquals(0, st.timeWeightedAverage(S), 0);
        assertEquals(0, st.min(), 0);
    }
}
