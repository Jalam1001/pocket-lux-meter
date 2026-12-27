package org.pocketlab.luxmeter;

import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorManager;

import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.SensorEventBuilder;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.util.ReflectionHelpers;

/**
 * Test helpers. Robolectric has no light hardware: these build a sensor
 * description and inject readings exactly as Android's SensorManager would
 * deliver them to the app.
 */
final class TestSensors {
    private TestSensors() {}

    static SensorManager manager() {
        return (SensorManager) RuntimeEnvironment.getApplication().getSystemService(Context.SENSOR_SERVICE);
    }

    static Sensor addLightSensor(String name, String vendor, float resolution, float maxRange) {
        Sensor s = ShadowSensor.newInstance(Sensor.TYPE_LIGHT);
        ReflectionHelpers.setField(s, "mName", name);
        ReflectionHelpers.setField(s, "mVendor", vendor);
        ReflectionHelpers.setField(s, "mVersion", 3);
        ReflectionHelpers.setField(s, "mResolution", resolution);
        ReflectionHelpers.setField(s, "mMaxRange", maxRange);
        ReflectionHelpers.setField(s, "mPower", 0.175f);
        ReflectionHelpers.setField(s, "mMinDelay", 0);
        // REPORTING_MODE_ON_CHANGE (1) << REPORTING_MODE_SHIFT (1), as real light sensors report
        ReflectionHelpers.setField(s, "mFlags", 2);
        shadowOf(manager()).addSensor(s);
        return s;
    }

    static void send(Sensor s, float lux) {
        SensorEvent e = SensorEventBuilder.newBuilder()
                .setSensor(s)
                .setValues(new float[]{lux})
                .setTimestamp(System.nanoTime())
                .build();
        shadowOf(manager()).sendSensorEventToListeners(e);
    }

}
