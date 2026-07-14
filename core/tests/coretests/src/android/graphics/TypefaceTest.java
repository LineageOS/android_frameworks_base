/*
 * Copyright (C) 2008 The Android Open Source Project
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

package android.graphics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.UiAutomation;
import android.content.Context;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.graphics.fonts.FontFamily;
import android.graphics.fonts.SystemFonts;
import android.os.ParcelFileDescriptor;
import android.os.SharedMemory;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.RequiresFlagsDisabled;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.text.FontConfig;
import android.util.ArrayMap;

import androidx.test.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.filters.MediumTest;
import androidx.test.filters.SmallTest;

import com.android.frameworks.coretests.R;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

@RunWith(AndroidJUnit4.class)
public class TypefaceTest {

    @Rule
    public CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    // create array of all std faces
    private final Typeface[] mFaces = new Typeface[] {
        Typeface.create(Typeface.SANS_SERIF, 0),
        Typeface.create(Typeface.SANS_SERIF, 1),
        Typeface.create(Typeface.SERIF, 0),
        Typeface.create(Typeface.SERIF, 1),
        Typeface.create(Typeface.SERIF, 2),
        Typeface.create(Typeface.SERIF, 3),
        Typeface.create(Typeface.MONOSPACE, 0)
    };

    private static final int[] STYLES = {
        Typeface.NORMAL, Typeface.BOLD, Typeface.ITALIC, Typeface.BOLD_ITALIC,
    };

    @SmallTest
    @Test
    public void testBasic() throws Exception {
        assertTrue("basic", Typeface.DEFAULT != null);
        assertTrue("basic", Typeface.DEFAULT_BOLD != null);
        assertTrue("basic", Typeface.SANS_SERIF != null);
        assertTrue("basic", Typeface.SERIF != null);
        assertTrue("basic", Typeface.MONOSPACE != null);
    }

    @SmallTest
    @Test
    public void testDefaults() {
        for (int style : STYLES) {
            String msg = "style = " + style;
            assertNotNull(msg, Typeface.defaultFromStyle(style));
            assertEquals(msg, style, Typeface.defaultFromStyle(style).getStyle());
        }
    }

    @SmallTest
    @Test
    public void testUnique() throws Exception {
        final int n = mFaces.length;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                assertTrue("unique", mFaces[i] != mFaces[j]);
            }
        }
    }

    @SmallTest
    @Test
    public void testStyles() throws Exception {
        assertTrue("style", mFaces[0].getStyle() == Typeface.NORMAL);
        assertTrue("style", mFaces[1].getStyle() == Typeface.BOLD);
        assertTrue("style", mFaces[2].getStyle() == Typeface.NORMAL);
        assertTrue("style", mFaces[3].getStyle() == Typeface.BOLD);
        assertTrue("style", mFaces[4].getStyle() == Typeface.ITALIC);
        assertTrue("style", mFaces[5].getStyle() == Typeface.BOLD_ITALIC);
        assertTrue("style", mFaces[6].getStyle() == Typeface.NORMAL);
    }

    @MediumTest
    @Test
    public void testUniformY() throws Exception {
        Paint p = new Paint();
        final int n = mFaces.length;
        for (int i = 1; i <= 36; i++) {
            p.setTextSize(i);
            float ascent = 0;
            float descent = 0;
            for (int j = 0; j < n; j++) {
                p.setTypeface(mFaces[j]);
                Paint.FontMetrics fm = p.getFontMetrics();
                if (j == 0) {
                    ascent = fm.ascent;
                    descent = fm.descent;
                } else {
                    assertTrue("fontMetrics", fm.ascent == ascent);
                    assertTrue("fontMetrics", fm.descent == descent);
                }
            }
        }
    }

    @LargeTest
    @Test
    public void testMultithreadCacheStressTest() {
        final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        final Resources res = context.getResources();
        final AssetManager assets = res.getAssets();
        final Typeface[] baseTypefaces = {
            null,
            Typeface.SANS_SERIF,
            Typeface.SERIF,
            Typeface.MONOSPACE,
            res.getFont(R.font.samplefont),
            res.getFont(R.font.samplefont2),
            res.getFont(R.font.samplefont3),
            res.getFont(R.font.samplefont4),
            res.getFont(R.font.samplexmlfont),
            Typeface.createFromAsset(assets, "fonts/a3em.ttf"),
            Typeface.createFromAsset(assets, "fonts/b3em.ttf"),
            Typeface.createFromAsset(assets, "fonts/c3em.ttf"),
            Typeface.createFromAsset(assets, "fonts/all2em.ttf"),
            Typeface.createFromAsset(assets, "fonts/hasGlyphTestFont.ttf"),
            Typeface.createFromAsset(assets, "fonts/samplefont1.ttf"),
            Typeface.createFromAsset(assets, "fonts/no_coverage.ttf"),
        };

        final int loopCount = 10000;

        final Runnable threadedCreater = () -> {
            final Random random = new Random();
            for (int i = 0; i < loopCount; ++i) {
                final Typeface base = baseTypefaces[random.nextInt(baseTypefaces.length)];
                if (random.nextBoolean()) {
                    final int style = random.nextInt(3);
                    final Typeface result = Typeface.create(base, style);
                    assertEquals(style, result.getStyle());
                } else {
                    final int weight = 100 * (random.nextInt(10) + 1);  // [100, 1000]
                    final boolean italic = random.nextBoolean();
                    final Typeface result = Typeface.create(base, weight, italic);
                    assertEquals(italic, result.isItalic());
                    assertEquals(weight, result.getWeight());
                }
            }
        };

        final int threadCount = 4;
        final Thread[] threads = new Thread[threadCount];
        for (int i = 0; i < threadCount; ++i) {
            threads[i] = new Thread(threadedCreater);
        }

        for (int i = 0; i < threadCount; ++i) {
            threads[i].start();
        }

        for (int i = 0; i < threadCount; ++i) {
            try {
                threads[i].join();
            } catch (InterruptedException e) {
                // ignore
            }
        }

    }

    @SmallTest
    @Test
    @DisabledOnRavenwood(blockedBy = SharedMemory.class)
    public void testSerialize() throws Exception {
        FontConfig fontConfig = SystemFonts.getSystemPreinstalledFontConfig();
        Map<String, FontFamily[]> fallbackMap = SystemFonts.buildSystemFallback(fontConfig);
        Map<String, Typeface> systemFontMap = SystemFonts.buildSystemTypefaces(fontConfig,
                fallbackMap);
        SharedMemory sharedMemory = Typeface.serializeFontMap(systemFontMap);
        Map<String, Typeface> copiedFontMap = new ArrayMap<>();
        try {
            Typeface.deserializeFontMap(sharedMemory.mapReadOnly().order(ByteOrder.BIG_ENDIAN),
                    copiedFontMap);
            assertEquals(systemFontMap.size(), copiedFontMap.size());
            for (String key : systemFontMap.keySet()) {
                assertTrue(copiedFontMap.containsKey(key));
                Typeface original = systemFontMap.get(key);
                Typeface copied = copiedFontMap.get(key);
                assertEquals(original.getStyle(), copied.getStyle());
                assertEquals(original.getWeight(), copied.getWeight());
                assertEquals(measureText(original, "hello"), measureText(copied, "hello"), 1e-6);
            }
        } finally {
            for (Typeface typeface : copiedFontMap.values()) {
                typeface.releaseNativeObjectForTest();
            }
        }
    }

    private static float measureText(Typeface typeface, String text) {
        Paint paint = new Paint();
        paint.setTypeface(typeface);
        return paint.measureText(text);
    }

    @SmallTest
    @Test
    public void testInitializePendingTypefaceLocked() throws Exception {
        // Scenario 1: The font family exists in the map.
        Map<String, Typeface> systemFontMap = new HashMap<>();
        Typeface realSansSerif = Typeface.create("sans-serif", Typeface.NORMAL);
        assertNotNull("Precondition: sans-serif should exist", realSansSerif);
        systemFontMap.put("sans-serif", realSansSerif);

        Typeface pendingSansSerif = new Typeface(Typeface.NORMAL, 400, "sans-serif");
        Typeface.initializePendingTypefaceLocked(pendingSansSerif, "sans-serif", systemFontMap);

        // Verify the pending Typeface was initialized with the real one.
        assertEquals(realSansSerif.getNativeInstance(), pendingSansSerif.getNativeInstance());
        // Verify the map was updated to point to the pending instance.
        assertEquals(pendingSansSerif, systemFontMap.get("sans-serif"));


        // Scenario 2: The font family does not exist, causing a fallback to the default.
        Map<String, Typeface> systemFontMapWithFallback = new HashMap<>();
        Typeface defaultTypeface = Typeface.create((String) null, Typeface.NORMAL);
        assertNotNull("Precondition: default typeface should exist", defaultTypeface);
        systemFontMapWithFallback.put(Typeface.DEFAULT_FAMILY, defaultTypeface);

        Typeface pendingNonExistent = new Typeface(Typeface.NORMAL, 400, "non-existent-family");
        Typeface.initializePendingTypefaceLocked(
                pendingNonExistent, "non-existent-family", systemFontMapWithFallback);

        // Verify the pending Typeface was initialized with the default typeface.
        assertEquals(defaultTypeface.getNativeInstance(), pendingNonExistent.getNativeInstance());
        // Verify the map was updated.
        assertEquals(pendingNonExistent, systemFontMapWithFallback.get("non-existent-family"));
    }

    @SmallTest
    @Test
    @DisabledOnRavenwood(blockedBy = SharedMemory.class)
    public void testSerialize_withGenericFamilyMap() throws Exception {
        FontConfig fontConfig = SystemFonts.getSystemPreinstalledFontConfig();
        Map<String, FontFamily[]> fallbackMap = SystemFonts.buildSystemFallback(fontConfig);
        Map<String, Typeface> systemFontMap = SystemFonts.buildSystemTypefaces(fontConfig,
                fallbackMap);

        // Create a generic family map with a dummy configuration.
        // During serialization, this list should be written to the shared memory.
        java.util.List<String> genericFamilyMap = new java.util.ArrayList<>();
        genericFamilyMap.add("roboto");

        SharedMemory sharedMemory = Typeface.serializeFontMap(systemFontMap, genericFamilyMap);
        Map<String, Typeface> copiedFontMap = new ArrayMap<>();
        java.util.List<String> copiedGenericFamilyMap = new java.util.ArrayList<>();
        try {
            // Deserialize and check if the generic family map is correctly restored.
            Typeface.deserializeFontMap(
                    sharedMemory.mapReadOnly().order(ByteOrder.BIG_ENDIAN),
                    copiedFontMap,
                    copiedGenericFamilyMap);

            assertEquals(systemFontMap.size(), copiedFontMap.size());
            assertEquals(genericFamilyMap.size(), copiedGenericFamilyMap.size());
            assertEquals(genericFamilyMap.get(0), copiedGenericFamilyMap.get(0));
        } finally {
            for (Typeface typeface : copiedFontMap.values()) {
                typeface.releaseNativeObjectForTest();
            }
        }
    }

    @Test
    @SmallTest
    @RequiresFlagsDisabled(com.android.text.flags.Flags.FLAG_DEFAULT_FONT_CUSTOMIZATION)
    public void testOverrideDefaultFont_FlagDisabled() {
        Typeface.overrideDefaultFontForApp("serif");

        // Since the flag is disabled, "sans-serif" should resolve to SANS_SERIF, not "serif"
        Typeface resolved = Typeface.create("sans-serif", Typeface.NORMAL);
        assertEquals(Typeface.SANS_SERIF.getNativeInstance(), resolved.getNativeInstance());
    }

    @Test
    @SmallTest
    @RequiresFlagsEnabled(com.android.text.flags.Flags.FLAG_DEFAULT_FONT_CUSTOMIZATION)
    public void testOverrideDefaultFont_InvalidInputs() {
        // Case 1: Passing "sans-serif" (no-op)
        Typeface.overrideDefaultFontForApp("sans-serif");
        assertEquals(Typeface.SANS_SERIF.getNativeInstance(),
                Typeface.create("sans-serif", Typeface.NORMAL).getNativeInstance());

        // Case 2: Passing empty string (no-op)
        Typeface.overrideDefaultFontForApp("");
        assertEquals(Typeface.SANS_SERIF.getNativeInstance(),
                Typeface.create("sans-serif", Typeface.NORMAL).getNativeInstance());

        // Case 3: Passing null (no-op)
        Typeface.overrideDefaultFontForApp(null);
        assertEquals(Typeface.SANS_SERIF.getNativeInstance(),
                Typeface.create("sans-serif", Typeface.NORMAL).getNativeInstance());

        // Case 4: Passing non-existent font family (no-op)
        Typeface.overrideDefaultFontForApp("non-existent-font-family");
        assertEquals(Typeface.SANS_SERIF.getNativeInstance(),
                Typeface.create("sans-serif", Typeface.NORMAL).getNativeInstance());
    }

    private List<String> readAll(InputStream is) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(is));
        ArrayList<String> out = new ArrayList<>();
        String line = "";
        while ((line = reader.readLine()) != null) {
            String trimmed = line.trim();
            if (!android.text.TextUtils.isEmpty(trimmed)) {
                out.add(trimmed);
            }
        }
        return out;
    }

    @Test
    @DisabledOnRavenwood(blockedBy = UiAutomation.class)
    public void testShellCommandDump() throws Exception {
        UiAutomation ui = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        ParcelFileDescriptor pfd = ui.executeShellCommand("cmd font dump");
        assertNotNull(pfd);

        List<String> output;
        try (InputStream is = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            output = readAll(is);
        }

        assertTrue(!output.isEmpty());

        boolean hasPreloadAlways = false;
        for (String line : output) {
            if (line.contains("preload=always")) {
                hasPreloadAlways = true;
                break;
            }
        }
        assertTrue(hasPreloadAlways);
    }
}
