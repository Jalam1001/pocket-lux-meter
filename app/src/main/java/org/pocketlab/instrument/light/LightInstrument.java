package org.pocketlab.instrument.light;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorManager;

import org.pocketlab.instrument.SensorInstrument;

import java.util.ArrayList;
import java.util.List;

/** Ambient light sensor (Sensor.TYPE_LIGHT), reported in lux. */
public final class LightInstrument extends SensorInstrument {

    public LightInstrument(SensorManager manager, Sensor sensor) {
        super(manager, sensor, "light", "Illuminance", "lx");
    }

    /**
     * Finds every light sensor the OS reports. The system default comes
     * first; an empty list means the device has no light sensor.
     */
    public static List<LightInstrument> discover(Context context) {
        List<LightInstrument> out = new ArrayList<>();
        SensorManager sm = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) return out;
        Sensor def = sm.getDefaultSensor(Sensor.TYPE_LIGHT);
        if (def != null) out.add(new LightInstrument(sm, def));
        List<Sensor> all = sm.getSensorList(Sensor.TYPE_LIGHT);
        if (all != null) {
            for (Sensor s : all) {
                if (s == null || s.equals(def)) continue;
                out.add(new LightInstrument(sm, s));
            }
        }
        return out;
    }
}
