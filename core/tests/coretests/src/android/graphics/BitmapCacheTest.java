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

package android.graphics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;

import android.os.Parcel;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.util.LruCache;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.graphics.flags.Flags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;

@RunWith(AndroidJUnit4.class)
public class BitmapCacheTest {
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    private LruCache<?,?> sharedBitmapCache;

    @Before
    public void setUp() throws Exception {
        sharedBitmapCache = BitmapCache.getSharedBitmapCache();
    }

    @DisabledOnRavenwood(reason = "Ashmem unsupported")
    @RequiresFlagsEnabled(Flags.FLAG_CACHE_ASHMEM_BITMAPS)
    @Test
    public void testBasicShared() {
        Bitmap src = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888);

        Bitmap bm1 = BitmapCache.getShared(src);
        assertNotNull(bm1);
        assertTrue("sharability", bm1.isShared());
        assertFalse("immutability", bm1.isMutable());
        assertEquals("width", 100, bm1.getWidth());
        assertEquals("height", 200, bm1.getHeight());

        Bitmap bm2 = BitmapCache.getShared(src);
        assertNotNull(bm2);
        assertEquals("reference equality", bm1, bm2);
    }

    @DisabledOnRavenwood(reason = "Ashmem unsupported")
    @RequiresFlagsEnabled(Flags.FLAG_CACHE_ASHMEM_BITMAPS)
    @Test
    public void testBasicScale() {
        Bitmap src = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888);

        Bitmap bm1 = BitmapCache.getShared(src, 480, 640);
        assertNotNull(bm1);
        assertTrue("sharability", bm1.isShared());
        assertFalse("immutability", bm1.isMutable());
        assertEquals("scaled width", 480, bm1.getWidth());
        assertEquals("scaled height", 640, bm1.getHeight());

        Bitmap bm2 = BitmapCache.getShared(src, 480, 640);
        assertNotNull(bm2);
        assertEquals("reference equality", bm1, bm2);

        Bitmap bm3 = BitmapCache.getShared(src, 720, 1280);
        assertNotNull(bm3);
        assertNotEquals("inequality by different max dimension", bm2, bm3);
    }

    @DisabledOnRavenwood(reason = "Ashmem unsupported")
    @RequiresFlagsEnabled(Flags.FLAG_CACHE_ASHMEM_BITMAPS)
    @Test
    public void testGC() {
        Bitmap src = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888);

        // fill the cache to maximum
        for (int i = 0; i < sharedBitmapCache.maxSize(); i++) {
            BitmapCache.getShared(src, 10 + i, 20 + i);
        }

        int size = sharedBitmapCache.size();
        assertEquals(sharedBitmapCache.maxSize(), size);

        // After GC, those created and cached ashmem bitmaps are expected to be
        // released as they are weakly referenced. The next call to getShared()
        // will have those previous entries removed.
        System.gc();
        BitmapCache.getShared(src);

        size = sharedBitmapCache.size();
        assertEquals(1, size);
    }
}
