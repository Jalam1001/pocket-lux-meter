package org.pocketlab.ui;

import static org.junit.Assert.*;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class GraphViewMathTest {
    @Test public void niceSteps() {
        assertEquals(20, GraphView.niceStep(73, 4), 1e-9);
        assertEquals(0.5, GraphView.niceStep(1.7, 4), 1e-9);
        assertEquals(20000, GraphView.niceStep(65000, 4), 1e-9);
        assertEquals(1, GraphView.niceStep(0, 4), 0);
    }

    @Test public void timeStepsAndLabels() {
        assertEquals(5, GraphView.timeStep(15, 4), 0);
        assertEquals(900, GraphView.timeStep(3600, 4), 0);
        assertEquals("1:05", GraphView.timeLabel(65));
        assertEquals("1:00:00", GraphView.timeLabel(3600));
        assertEquals("12k", GraphView.luxLabel(12000));
        assertEquals("2.5k", GraphView.luxLabel(2500));
        assertEquals("2k", GraphView.luxLabel(2000));
        assertEquals("0.25", GraphView.luxLabel(0.25));
    }
}
