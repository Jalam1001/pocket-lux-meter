package org.pocketlab.measure;

import static org.junit.Assert.*;

import org.junit.Test;

public class SampleBufferTest {
    @Test public void memoryStaysBoundedAndWholeSessionStaysVisible() {
        SampleBuffer b = new SampleBuffer(64);
        for (int i = 0; i < 100_000; i++) b.add(i, i % 7);
        assertTrue(b.size() <= 64);
        assertTrue(b.size() >= 16);
        assertTrue("oldest point near the start", b.time(0) < 100_000 / 16.0);
        assertTrue("newest point near the end", b.time(b.size() - 1) > 100_000 - 100_000 / 16.0);
        for (int i = 1; i < b.size(); i++) assertTrue(b.time(i) > b.time(i - 1));
    }

    @Test public void breakAfterStopIsKeptThroughCompaction() {
        SampleBuffer b = new SampleBuffer(8);
        for (int i = 0; i < 5; i++) b.add(i, 1);
        b.markBreak();
        for (int i = 10; i < 40; i++) b.add(i, 2);
        int breaks = 0;
        for (int i = 0; i < b.size(); i++) if (b.breakBefore(i)) breaks++;
        assertEquals(1, breaks);
        assertFalse(b.breakBefore(0));
    }

    @Test public void clearEmpties() {
        SampleBuffer b = new SampleBuffer(8);
        b.add(1, 1);
        b.clear();
        assertEquals(0, b.size());
        assertEquals(1, b.stride());
    }

    @Test(expected = IllegalArgumentException.class) public void oddCapacityRejected() {
        new SampleBuffer(7);
    }
}
