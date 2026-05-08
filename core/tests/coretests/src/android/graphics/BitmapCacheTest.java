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
    private LruCache<?,?> receivedBitmapCache;


    @Before
    public void setUp() throws Exception {
        sharedBitmapCache = BitmapCache.getSharedBitmapCache();
        receivedBitmapCache = BitmapCache.getReceivedBitmapCache();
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

    @DisabledOnRavenwood(reason = "Ashmem unsupported")
    @RequiresFlagsEnabled(Flags.FLAG_CACHE_ASHMEM_BITMAPS_IN_PARCELS)
    @Test
    public void testParcelAndUnparcel() {
        Bitmap source = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888);

        // only immutable ashmem bitmaps received are cached
        Bitmap received = source.asShared();
        BitmapCache.putReceived(123456, received);

        Bitmap bm = BitmapCache.getReceived(123456);
        assertEquals("reference equality", received, bm);

        // small bitmaps are parcelled and unparcelled in place and are not cached
        Bitmap smallBitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
        Parcel p = Parcel.obtain();
        smallBitmap.writeToParcel(p, 0);

        assertTrue(p.dataPosition() > 10 * 10 * 4); // should be parcelled in place

        p.setDataPosition(0);
        Bitmap bm1 = Bitmap.CREATOR.createFromParcel(p);

        p.setDataPosition(0);
        Bitmap bm2 = Bitmap.CREATOR.createFromParcel(p);

        assertNotEquals(bm1, bm2);

        // bitmaps created from the same parcel should have reference equality
        Parcel p1 = Parcel.obtain();
        source.writeToParcel(p1, 0);
        p1.setDataPosition(0);
        bm1 = Bitmap.CREATOR.createFromParcel(p1);

        p1.setDataPosition(0);
        bm2 = Bitmap.CREATOR.createFromParcel(p1);
        p1.recycle();

        assertEquals("reference equality", bm1, bm2);

        // bitmaps created from different parcels but with the same source
        // should have reference equality
        Parcel p2 = Parcel.obtain();
        source.writeToParcel(p2, 0);
        p2.setDataPosition(0);
        Bitmap bm3 = Bitmap.CREATOR.createFromParcel(p2);
        p2.recycle();

        assertEquals("reference equality", bm1, bm3);

        // bitmaps with gainmap are not cached
        Bitmap gainmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
        source.setGainmap(new Gainmap(gainmap));

        p1 = Parcel.obtain();
        source.writeToParcel(p1, 0);
        p1.setDataPosition(0);
        bm1 = Bitmap.CREATOR.createFromParcel(p1);

        p1.setDataPosition(0);
        bm2 = Bitmap.CREATOR.createFromParcel(p1);
        p1.recycle();

        assertNotEquals("reference equality", bm1, bm2);

        p2 = Parcel.obtain();
        source.writeToParcel(p2, 0);
        p2.setDataPosition(0);
        bm3 = Bitmap.CREATOR.createFromParcel(p2);
        p2.recycle();

        assertNotEquals("reference equality", bm1, bm3);
    }

    @DisabledOnRavenwood(reason = "Ashmem unsupported")
    @RequiresFlagsEnabled(Flags.FLAG_CACHE_ASHMEM_BITMAPS_IN_PARCELS)
    @Test
    public void testGC2() {
        Bitmap src = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888);

        for (int i = 0; i < receivedBitmapCache.maxSize(); i++) {
            BitmapCache.putReceived(123456 + i, BitmapCache.getShared(src, 10 + i, 20 + i));
        }

        int size = receivedBitmapCache.size();
        assertEquals(receivedBitmapCache.maxSize(), size);

        // After GC, those created and cached ashmem bitmaps are expected to be
        // released as they are weakly referenced. The next call to putReceived()
        // will have those previous entries removed.
        System.gc();
        BitmapCache.putReceived(567890, BitmapCache.getShared(src));

        size = receivedBitmapCache.size();
        assertEquals(1, size);
    }
}
