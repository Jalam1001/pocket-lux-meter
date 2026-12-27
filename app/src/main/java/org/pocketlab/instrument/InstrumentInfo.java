package org.pocketlab.instrument;

/** Hardware details reported by the operating system for one sensor. */
public final class InstrumentInfo {
    public final String name;
    public final String vendor;
    public final int version;
    public final float resolution;
    public final float maximumRange;
    public final float powerMilliAmps;
    public final int minDelayMicros;
    public final String reportingMode;
    public final boolean wakeUp;
    public final String unit;

    public InstrumentInfo(String name, String vendor, int version, float resolution,
                          float maximumRange, float powerMilliAmps, int minDelayMicros,
                          String reportingMode, boolean wakeUp, String unit) {
        this.name = name == null ? "" : name;
        this.vendor = vendor == null ? "" : vendor;
        this.version = version;
        this.resolution = resolution;
        this.maximumRange = maximumRange;
        this.powerMilliAmps = powerMilliAmps;
        this.minDelayMicros = minDelayMicros;
        this.reportingMode = reportingMode == null ? "" : reportingMode;
        this.wakeUp = wakeUp;
        this.unit = unit;
    }
}
