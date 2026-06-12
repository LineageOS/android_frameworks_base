/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.test.ipcrendering.comparison;

import android.graphics.Bitmap;
import android.util.Log;

import androidx.media3.test.utils.MssimCalculator;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.Until;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

@RunWith(JUnit4.class)
public class OOPRComparisonTest {
    private static final String TAG = "OOPRComparisonTest";
    private static final String PACKAGE = "com.android.test.ipcrendering";
    private static final String ACTIVITY = ".IPCVriActivity";
    private static final String PROP = "viewroot.ipc_rendering_packages";
    private static final double MSSIM_THRESHOLD = 0.98;

    private UiDevice mDevice;

    @Before
    public void setup() throws Exception {
        mDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        mDevice.wakeUp();
        mDevice.executeShellCommand("wm dismiss-keyguard");
    }

    @Test
    public void compareOoprAndNonOopr() throws Exception {
        // 1. Capture Non-OOPR
        Bitmap nonOopr = captureScreenshot(false);
        saveBitmap(nonOopr, "non_oopr.png");

        // 2. Capture OOPR
        Bitmap oopr = captureScreenshot(true);
        saveBitmap(oopr, "oopr.png");

        // 3. Compare using SSIM
        Assert.assertNotNull("Non-OOPR screenshot is null", nonOopr);
        Assert.assertNotNull("OOPR screenshot is null", oopr);

        assertColorMssim(nonOopr, oopr, MSSIM_THRESHOLD);
        Log.i(TAG, "Comparison passed with SSIM threshold: " + MSSIM_THRESHOLD);

        // Final cleanup: clear the prop
        mDevice.executeShellCommand("setprop " + PROP + " \"\"");
        mDevice.executeShellCommand("am force-stop " + PACKAGE);
    }

    private Bitmap captureScreenshot(boolean useOopr) throws Exception {
        String propValue = useOopr ? PACKAGE : "\"\"";
        Log.i(TAG, "Setting " + PROP + " to " + propValue);

        mDevice.executeShellCommand("setprop " + PROP + " " + propValue);
        mDevice.executeShellCommand("am force-stop " + PACKAGE);

        // Start activity with a fixed frame to ensure deterministic rendering
        mDevice.executeShellCommand("am start -n " + PACKAGE + "/" + ACTIVITY + " --ei frame 100");

        // Wait for the package to be visible
        mDevice.wait(Until.hasObject(By.pkg(PACKAGE).depth(0)), 10000);

        // Wait for the UI to settle
        mDevice.waitForIdle();

        // Wait for the frame counter text to be visible and have expected OOPR state description
        String expectedDesc = useOopr ? "RENDERED_OOPR" : "RENDERED_NON_OOPR";
        Assert.assertNotNull("Frame not rendered with expected OOPR state: " + useOopr,
                mDevice.wait(Until.hasObject(By.textStartsWith("Frame: 100").desc(expectedDesc)), 10000));

        verifyBitmapsExist();

        return mDevice.takeScreenshot();
    }

    private void verifyBitmapsExist() {
        Assert.assertNotNull("HardwareBitmap not found",
                mDevice.wait(Until.hasObject(By.desc("HardwareBitmap")), 5000));
        Assert.assertNotNull("AshmemBitmap not found",
                mDevice.wait(Until.hasObject(By.desc("AshmemBitmap")), 5000));
        Assert.assertNotNull(
                "HeapBitmap not found", mDevice.wait(Until.hasObject(By.desc("HeapBitmap")), 5000));
    }

    private void assertColorMssim(Bitmap b1, Bitmap b2, double threshold) {
        int w = b1.getWidth(), h = b1.getHeight();
        Assert.assertEquals("Width mismatch", w, b2.getWidth());
        Assert.assertEquals("Height mismatch", h, b2.getHeight());
        Assert.assertTrue("Bitmap width must be > 0", w > 0);
        Assert.assertTrue("Bitmap height must be > 0", h > 0);

        BitmapChannelExtractor.Channels ch1 = BitmapChannelExtractor.extractRGB(b1);
        BitmapChannelExtractor.Channels ch2 = BitmapChannelExtractor.extractRGB(b2);

        double mssimR = MssimCalculator.calculate(ch1.r, ch2.r, w, h);
        Log.i(TAG, "MSSIM R: " + mssimR);
        Assert.assertTrue("MSSIM R (" + mssimR + ") below threshold (" + threshold + ")",
                mssimR >= threshold);

        double mssimG = MssimCalculator.calculate(ch1.g, ch2.g, w, h);
        Log.i(TAG, "MSSIM G: " + mssimG);
        Assert.assertTrue("MSSIM G (" + mssimG + ") below threshold (" + threshold + ")",
                mssimG >= threshold);

        double mssimB = MssimCalculator.calculate(ch1.b, ch2.b, w, h);
        Log.i(TAG, "MSSIM B: " + mssimB);
        Assert.assertTrue("MSSIM B (" + mssimB + ") below threshold (" + threshold + ")",
                mssimB >= threshold);
    }

    private File saveBitmap(Bitmap bitmap, String filename) throws IOException {
        File dir = InstrumentationRegistry.getInstrumentation().getContext().getExternalFilesDir(
                "screenshots");
        if (dir == null || (!dir.exists() && !dir.mkdirs())) {
            throw new IOException("Failed to create screenshot directory");
        }
        File file = new File(dir, filename);
        try (FileOutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        Log.i(TAG, "Saved: " + file.getAbsolutePath());
        return file;
    }

    private static class BitmapChannelExtractor {
        static class Channels {
            final byte[] r, g, b;
            Channels(int size) {
                this.r = new byte[size];
                this.g = new byte[size];
                this.b = new byte[size];
            }
        }

        static Channels extractRGB(Bitmap bitmap) {
            Assert.assertNotNull(bitmap);
            int w = bitmap.getWidth(), h = bitmap.getHeight();
            int numPixels = w * h;
            int[] pixels = new int[numPixels];
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
            Channels ch = new Channels(numPixels);
            for (int i = 0; i < numPixels; i++) {
                int p = pixels[i];
                ch.r[i] = (byte) ((p >> 16) & 0xFF);
                ch.g[i] = (byte) ((p >> 8) & 0xFF);
                ch.b[i] = (byte) (p & 0xFF);
            }
            return ch;
        }
    }
}
