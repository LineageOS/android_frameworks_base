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

package android.app.customization.clock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.DeadSystemException;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Constructor;
import java.util.HashMap;
import java.util.Map;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ClockManagerTest {

    private static final int USER_ID = 10;

    @Mock private Context mContext;
    @Mock private IClockManagerService mMockService;
    @Mock private ClockInstance mMockClockInstance;
    @Mock private ClockDescription mMockClockDescription;
    @Mock private IClockManagerCallback mMockCallback;

    private ClockManager mClockManager;
    private AutoCloseable mCloseable;
    private Constructor<ClockManager> mClockManagerConstructor;

    @Before
    public void setUp() throws Exception {
        mCloseable = MockitoAnnotations.openMocks(this);

        // Reset static sGlobals variable to avoid interference between test executions
        clearGlobals();

        when(mContext.getUserId()).thenReturn(USER_ID);
        // Bypass ClassLoader security for initGlobals using Reflection
        Method initGlobalsMethod =
                ClockManager.class.getDeclaredMethod("initGlobals", IClockManagerService.class);
        initGlobalsMethod.setAccessible(true);
        initGlobalsMethod.invoke(null, mMockService);
        mClockManagerConstructor =
                ClockManager.class.getDeclaredConstructor(
                        IClockManagerService.class, Context.class);
        mClockManagerConstructor.setAccessible(true);
        mClockManager = mClockManagerConstructor.newInstance(mMockService, mContext);
    }

    @After
    public void tearDown() throws Exception {
        clearGlobals();
        if (mCloseable != null) {
            mCloseable.close();
        }
    }

    @Test
    public void testGetInstance() {
        when(mContext.getSystemService(ClockManager.class)).thenReturn(mClockManager);

        assertEquals(mClockManager, ClockManager.getInstance(mContext));
    }

    @Test
    public void testGetClockInstance_success() throws Exception {
        when(mMockService.getClockInstance(USER_ID)).thenReturn(mMockClockInstance);

        ClockInstance result = mClockManager.getClockInstance();

        assertEquals(mMockClockInstance, result);
        verify(mMockService).getClockInstance(USER_ID);
    }

    @Test
    public void testGetClockInstance_serviceNotRunning() throws Exception {
        clearGlobals();
        ClockManager manager = mClockManagerConstructor.newInstance(null, mContext);

        RuntimeException ex = assertThrows(RuntimeException.class, manager::getClockInstance);

        assertTrue(ex.getCause() instanceof DeadSystemException);
    }

    @Test
    public void testGetClockInstance_remoteException() throws Exception {
        RemoteException remoteException = new RemoteException("Test Exception");
        when(mMockService.getClockInstance(USER_ID)).thenThrow(remoteException);

        assertThrows(RuntimeException.class, () -> mClockManager.getClockInstance());
    }

    @Test
    public void testSetClock_noAssets_success() throws Exception {
        when(mMockService.setClockWithAssets(
                        eq(mMockClockDescription),
                        any(Bundle.class),
                        eq(mMockCallback),
                        eq(USER_ID)))
                .thenReturn(null);

        mClockManager.setClock(mMockClockDescription, new HashMap<>(), mMockCallback);

        verify(mMockService)
                .setClockWithAssets(
                        eq(mMockClockDescription),
                        any(Bundle.class),
                        eq(mMockCallback),
                        eq(USER_ID));
    }

    @Test
    public void testSetClock_emptyAssets_success() throws Exception {
        when(mMockService.setClockWithAssets(
                        eq(mMockClockDescription),
                        any(Bundle.class),
                        eq(mMockCallback),
                        eq(USER_ID)))
                .thenReturn(new HashMap<>());

        mClockManager.setClock(mMockClockDescription, new HashMap<>(), mMockCallback);

        verify(mMockService)
                .setClockWithAssets(
                        eq(mMockClockDescription),
                        any(Bundle.class),
                        eq(mMockCallback),
                        eq(USER_ID));
    }

    @Test
    public void testSetClock_withAssets_success() throws Exception {
        Map<String, ParcelFileDescriptor> assetPipes = new HashMap<>();
        ParcelFileDescriptor[] pipes = ParcelFileDescriptor.createPipe();
        assetPipes.put("asset1", pipes[1]);
        when(mMockService.setClockWithAssets(
                        eq(mMockClockDescription),
                        any(Bundle.class),
                        eq(mMockCallback),
                        eq(USER_ID)))
                .thenReturn(assetPipes);
        Map<String, Bitmap> assets = new HashMap<>();
        Bitmap mockBitmap = mock(Bitmap.class);
        when(mockBitmap.compress(eq(Bitmap.CompressFormat.PNG), eq(100), any())).thenReturn(true);
        assets.put("asset1", mockBitmap);

        mClockManager.setClock(mMockClockDescription, assets, mMockCallback);

        verify(mockBitmap).compress(eq(Bitmap.CompressFormat.PNG), eq(100), any());
        pipes[0].close();
    }

    @Test
    public void testSetClock_missingBitmap_throwIllegalArgumentException() throws Exception {
        Map<String, ParcelFileDescriptor> assetPipes = new HashMap<>();
        ParcelFileDescriptor[] pipes = ParcelFileDescriptor.createPipe();
        assetPipes.put("asset1", pipes[1]);
        when(mMockService.setClockWithAssets(
                        eq(mMockClockDescription),
                        any(Bundle.class),
                        eq(mMockCallback),
                        eq(USER_ID)))
                .thenReturn(assetPipes);
        Map<String, Bitmap> assets = new HashMap<>();

        IllegalArgumentException ex =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> {
                            mClockManager.setClock(mMockClockDescription, assets, mMockCallback);
                        });
        assertEquals("Missing bitmap in assets map for: asset1", ex.getMessage());
        pipes[0].close();
    }

    @Test
    public void testSetClock_withAssets_compressFails_throwIOException() throws Exception {
        Map<String, ParcelFileDescriptor> assetPipes = new HashMap<>();
        ParcelFileDescriptor[] pipes = ParcelFileDescriptor.createPipe();
        assetPipes.put("asset1", pipes[1]);
        when(mMockService.setClockWithAssets(
                        eq(mMockClockDescription),
                        any(Bundle.class),
                        eq(mMockCallback),
                        eq(USER_ID)))
                .thenReturn(assetPipes);
        Map<String, Bitmap> assets = new HashMap<>();
        Bitmap mockBitmap = mock(Bitmap.class);
        when(mockBitmap.compress(eq(Bitmap.CompressFormat.PNG), eq(100), any())).thenReturn(false);
        assets.put("asset1", mockBitmap);

        IOException ex =
                assertThrows(
                        IOException.class,
                        () -> {
                            mClockManager.setClock(mMockClockDescription, assets, mMockCallback);
                        });
        assertEquals("Failed to compress bitmap for asset: asset1", ex.getMessage());
        pipes[0].close();
    }

    @Test
    public void testSetClock_remoteException() throws Exception {
        RemoteException remoteException = new RemoteException("Test Exception");
        when(mMockService.setClockWithAssets(
                        eq(mMockClockDescription),
                        any(Bundle.class),
                        eq(mMockCallback),
                        eq(USER_ID)))
                .thenThrow(remoteException);

        assertThrows(
                RuntimeException.class,
                () -> {
                    mClockManager.setClock(mMockClockDescription, new HashMap<>(), mMockCallback);
                });
    }

    // Test the case that the pipes contains an asset but the bitmap is not provided.
    // IllegalArgumentException should be thrown, and the pipe should be closed without throwing
    // IOException.
    @Test
    public void testSetClock_missingBitmap_throwIllegalArgumentExceptionAndCloseQuietly()
            throws Exception {
        Map<String, ParcelFileDescriptor> assetPipes = new HashMap<>();
        ParcelFileDescriptor mockPfd = mock(ParcelFileDescriptor.class);
        doThrow(new IOException()).when(mockPfd).close();
        assetPipes.put("asset1", mockPfd);
        when(mMockService.setClockWithAssets(
                        eq(mMockClockDescription),
                        any(Bundle.class),
                        eq(mMockCallback),
                        eq(USER_ID)))
                .thenReturn(assetPipes);

        Map<String, Bitmap> assets = new HashMap<>();

        assertThrows(
                IllegalArgumentException.class,
                () -> mClockManager.setClock(mMockClockDescription, assets, mMockCallback));
        verify(mockPfd).close();
    }

    @Test
    public void testInitGlobals_multipleCalls() throws Exception {
        clearGlobals();
        ClockManager.initGlobals(mMockService);
        Field globalsField = ClockManager.class.getDeclaredField("sGlobals");
        globalsField.setAccessible(true);
        Object firstGlobals = globalsField.get(null);
        ClockManager.initGlobals(mMockService);
        Object secondGlobals = globalsField.get(null);

        // Instance initialization is skipped on subsequent calls, so they should be identical
        assertEquals(firstGlobals, secondGlobals);
    }

    @Test
    public void testGlobals_onClockChangedIsCallable() throws Exception {
        clearGlobals();
        ClockManager.initGlobals(mMockService);
        Field globalsField = ClockManager.class.getDeclaredField("sGlobals");
        globalsField.setAccessible(true);
        Object globals = globalsField.get(null);

        assertNotNull(globals);
        ((IClockManagerCallback) globals).onClockChanged();
    }

    private void clearGlobals() throws Exception {
        Field globalsField = ClockManager.class.getDeclaredField("sGlobals");
        globalsField.setAccessible(true);
        globalsField.set(null, null);
    }
}
