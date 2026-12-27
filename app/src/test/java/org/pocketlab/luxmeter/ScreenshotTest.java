package org.pocketlab.luxmeter;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.hardware.Sensor;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Renders the real layouts with Android's own graphics code (Robolectric
 * native graphics) and saves PNG pictures. Readings are injected test values.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35)
public class ScreenshotTest {

    private final File out = new File(System.getProperty("plm.out", "build/test-out"), "screens");

    @Before public void setUp() {
        Locale.setDefault(Locale.US);
        LuxSession.clearForTests();
        RuntimeEnvironment.getApplication().getSharedPreferences("settings", 0).edit().clear().commit();
        FakeMediaStore.clear();
        Robolectric.setupContentProvider(FakeMediaStore.class, MediaStore.AUTHORITY);
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        out.mkdirs();
    }

    @After public void tearDown() { LuxSession.clearForTests(); }

    private MainActivity measuringScreen(boolean stop) {
        Sensor s = TestSensors.addLightSensor("TMD3725 Ambient Light Sensor", "AMS", 0.01f, 65535f);
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        a.findViewById(R.id.btn_start).performClick();
        float[] lux = {312, 318, 305, 290, 420, 515, 498, 505, 230, 210, 640, 655, 610, 480, 452};
        for (float v : lux) {
            TestSensors.send(s, v);
            ShadowLooper.idleMainLooper(20, TimeUnit.SECONDS);
        }
        TestSensors.send(s, 468.4f);
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);
        if (stop) a.findViewById(R.id.btn_stop).performClick();
        return a;
    }

    private void save(View v, String name, boolean fullHeight) throws Exception {
        View target = v;
        int w = v.getWidth(), h = v.getHeight();
        if (fullHeight && v instanceof ScrollView) {
            target = ((ViewGroup) v).getChildAt(0);
            w = target.getWidth();
            h = target.getHeight();
        }
        assertTrue(name + " has size", w > 0 && h > 0);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(v.getContext().getColor(R.color.bg));
        target.draw(c);
        File f = new File(out, name + ".png");
        try (FileOutputStream o = new FileOutputStream(f)) {
            assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, o));
        }
        assertTrue(f.length() > 2000);
        // the picture must not be blank
        int first = b.getPixel(w / 2, h / 4), differ = 0;
        for (int y = 0; y < h; y += 17) for (int x = 0; x < w; x += 13) if (b.getPixel(x, y) != first) differ++;
        assertTrue(name + " is not blank", differ > 50);
    }

    private View root(MainActivity a) {
        return a.getWindow().getDecorView();
    }

    @Test @Config(qualifiers = "w412dp-h915dp-port-xxhdpi")
    public void phonePortraitDark() throws Exception {
        RuntimeEnvironment.setQualifiers("+night");
        MainActivity a = measuringScreen(false);
        save(root(a), "phone_portrait_dark_measuring", false);
        save(a.findViewById(R.id.scroll), "phone_portrait_dark_full", true);
    }

    @Test @Config(qualifiers = "w412dp-h915dp-port-xxhdpi")
    public void phonePortraitLight() throws Exception {
        MainActivity a = measuringScreen(true);
        save(root(a), "phone_portrait_light_stopped", false);
        save(a.findViewById(R.id.scroll), "phone_portrait_light_full", true);
    }

    @Test @Config(qualifiers = "w915dp-h412dp-land-night-xxhdpi")
    public void phoneLandscapeDark() throws Exception {
        MainActivity a = measuringScreen(false);
        save(root(a), "phone_landscape_dark", false);
    }

    @Test @Config(qualifiers = "sw800dp-w800dp-h1280dp-port-night-hdpi")
    public void tabletPortraitDark() throws Exception {
        MainActivity a = measuringScreen(false);
        save(root(a), "tablet_portrait_dark", false);
    }

    @Test @Config(qualifiers = "sw800dp-w1280dp-h800dp-land-hdpi")
    public void tabletLandscapeLight() throws Exception {
        MainActivity a = measuringScreen(false);
        save(root(a), "tablet_landscape_light", false);
    }

    @Test @Config(qualifiers = "w412dp-h915dp-port-night-xxhdpi")
    public void phoneWithoutSensor() throws Exception {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        save(root(a), "phone_no_sensor", false);
    }
}
