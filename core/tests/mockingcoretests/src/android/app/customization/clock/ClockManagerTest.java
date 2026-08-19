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
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;

import android.app.customization.clock.ClockManager.OnClockChangedListener;
import android.content.ComponentName;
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
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ClockManagerTest {

    private static final int USER_ID = 10;
    private static final int OTHER_USER_ID = 11;

    @Mock private Context mContext;
    @Mock private IClockManagerService mMockService;

    private ClockManager mClockManager;
    private AutoCloseable mCloseable;
    private Constructor<ClockManager> mClockManagerConstructor;
    private ClockDescription mClockDescription;
    private ClockInstance mClockInstance;
    private IClockManagerCallback mCallback;

    @Before
    public void setUp() throws Exception {
        mCloseable = MockitoAnnotations.openMocks(this);

        // Reset static sGlobals variable to avoid interference between test executions
        clearGlobals();

        when(mContext.getUserId()).thenReturn(USER_ID);
        // Bypass ClassLoader security for initGlobals using Reflection
        invokeInitGlobals();
        mClockManagerConstructor =
                ClockManager.class.getDeclaredConstructor(
                        IClockManagerService.class, Context.class);
        mClockManagerConstructor.setAccessible(true);
        mClockManager = mClockManagerConstructor.newInstance(mMockService, mContext);

        mClockDescription =
                new ClockDescription(
                        /* componentName= */ new ComponentName("test.package", "test.Clock"),
                        /* id= */ "clock1",
                        /* title= */ "Test Clock",
                        /* description= */ "A test clock",
                        /* seedColor= */ null,
                        /* assetNames= */ List.of("asset1"),
                        /* content= */ null);
        mClockInstance = new ClockInstance(mClockDescription, /* assets= */ null);
        mCallback =
                new IClockManagerCallback.Stub() {
                    @Override
                    public void onClockChanged() {}
                };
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
        when(mMockService.getClockInstance(USER_ID)).thenReturn(mClockInstance);

        ClockInstance result = mClockManager.getClockInstance();

        assertEquals(mClockInstance, result);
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
    public void testGetClockDescriptionFile_success() throws Exception {
        ParcelFileDescriptor mockPfd = mock(ParcelFileDescriptor.class);
        when(mMockService.getClockDescriptionFile(USER_ID)).thenReturn(mockPfd);

        ParcelFileDescriptor result = mClockManager.getClockDescriptionFile();

        assertEquals(mockPfd, result);
        verify(mMockService).getClockDescriptionFile(USER_ID);
    }

    @Test
    public void testGetClockDescriptionFile_serviceNotRunning() throws Exception {
        clearGlobals();
        ClockManager manager = mClockManagerConstructor.newInstance(null, mContext);

        RuntimeException ex =
                assertThrows(RuntimeException.class, manager::getClockDescriptionFile);

        assertTrue(ex.getCause() instanceof DeadSystemException);
    }

    @Test
    public void testGetClockDescriptionFile_remoteException() throws Exception {
        RemoteException remoteException = new RemoteException("Test Exception");
        when(mMockService.getClockDescriptionFile(USER_ID)).thenThrow(remoteException);

        assertThrows(RuntimeException.class, () -> mClockManager.getClockDescriptionFile());
    }

    @Test
    public void testGetClockDescription_success() throws Exception {
        when(mMockService.getClockDescription(USER_ID)).thenReturn(mClockDescription);

        ClockDescription result = mClockManager.getClockDescription();

        assertEquals(mClockDescription, result);
        verify(mMockService).getClockDescription(USER_ID);
    }

    @Test
    public void testGetClockDescription_serviceNotRunning() throws Exception {
        clearGlobals();
        ClockManager manager = mClockManagerConstructor.newInstance(null, mContext);

        RuntimeException ex = assertThrows(RuntimeException.class, manager::getClockDescription);

        assertTrue(ex.getCause() instanceof DeadSystemException);
    }

    @Test
    public void testGetClockDescription_remoteException() throws Exception {
        RemoteException remoteException = new RemoteException("Test Exception");
        when(mMockService.getClockDescription(USER_ID)).thenThrow(remoteException);

        assertThrows(RuntimeException.class, () -> mClockManager.getClockDescription());
    }

    @Test
    public void testSetClock_noAssets_success() throws Exception {
        when(mMockService.setClockWithAssets(
                        eq(mClockDescription), any(Bundle.class), eq(mCallback), eq(USER_ID)))
                .thenReturn(null);

        mClockManager.setClock(mClockDescription, new HashMap<>(), mCallback);

        verify(mMockService)
                .setClockWithAssets(
                        eq(mClockDescription), any(Bundle.class), eq(mCallback), eq(USER_ID));
    }

    @Test
    public void testSetClock_emptyAssets_success() throws Exception {
        when(mMockService.setClockWithAssets(
                        eq(mClockDescription), any(Bundle.class), eq(mCallback), eq(USER_ID)))
                .thenReturn(new HashMap<>());

        mClockManager.setClock(mClockDescription, new HashMap<>(), mCallback);

        verify(mMockService)
                .setClockWithAssets(
                        eq(mClockDescription), any(Bundle.class), eq(mCallback), eq(USER_ID));
    }

    @Test
    public void testSetClock_withAssets_success() throws Exception {
        Map<String, ParcelFileDescriptor> assetPipes = new HashMap<>();
        ParcelFileDescriptor[] pipes = ParcelFileDescriptor.createPipe();
        assetPipes.put("asset1", pipes[1]);
        when(mMockService.setClockWithAssets(
                        eq(mClockDescription), any(Bundle.class), eq(mCallback), eq(USER_ID)))
                .thenReturn(assetPipes);
        Map<String, Bitmap> assets = new HashMap<>();
        Bitmap mockBitmap = mock(Bitmap.class);
        when(mockBitmap.compress(eq(Bitmap.CompressFormat.PNG), eq(100), any())).thenReturn(true);
        assets.put("asset1", mockBitmap);

        mClockManager.setClock(mClockDescription, assets, mCallback);

        verify(mockBitmap).compress(eq(Bitmap.CompressFormat.PNG), eq(100), any());
        pipes[0].close();
    }

    @Test
    public void testSetClock_missingBitmap_throwIllegalArgumentException() throws Exception {
        Map<String, ParcelFileDescriptor> assetPipes = new HashMap<>();
        ParcelFileDescriptor[] pipes = ParcelFileDescriptor.createPipe();
        assetPipes.put("asset1", pipes[1]);
        when(mMockService.setClockWithAssets(
                        eq(mClockDescription), any(Bundle.class), eq(mCallback), eq(USER_ID)))
                .thenReturn(assetPipes);
        Map<String, Bitmap> assets = new HashMap<>();

        IllegalArgumentException ex =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> {
                            mClockManager.setClock(mClockDescription, assets, mCallback);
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
                        eq(mClockDescription), any(Bundle.class), eq(mCallback), eq(USER_ID)))
                .thenReturn(assetPipes);
        Map<String, Bitmap> assets = new HashMap<>();
        Bitmap mockBitmap = mock(Bitmap.class);
        when(mockBitmap.compress(eq(Bitmap.CompressFormat.PNG), eq(100), any())).thenReturn(false);
        assets.put("asset1", mockBitmap);

        IOException ex =
                assertThrows(
                        IOException.class,
                        () -> {
                            mClockManager.setClock(mClockDescription, assets, mCallback);
                        });
        assertEquals("Failed to compress bitmap for asset: asset1", ex.getMessage());
        pipes[0].close();
    }

    @Test
    public void testSetClock_remoteException() throws Exception {
        RemoteException remoteException = new RemoteException("Test Exception");
        when(mMockService.setClockWithAssets(
                        eq(mClockDescription), any(Bundle.class), eq(mCallback), eq(USER_ID)))
                .thenThrow(remoteException);

        assertThrows(
                RuntimeException.class,
                () -> {
                    mClockManager.setClock(mClockDescription, new HashMap<>(), mCallback);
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
                        eq(mClockDescription), any(Bundle.class), eq(mCallback), eq(USER_ID)))
                .thenReturn(assetPipes);

        Map<String, Bitmap> assets = new HashMap<>();

        assertThrows(
                IllegalArgumentException.class,
                () -> mClockManager.setClock(mClockDescription, assets, mCallback));
        verify(mockPfd).close();
    }

    @Test
    public void testInitGlobals_multipleCalls() throws Exception {
        clearGlobals();
        invokeInitGlobals();
        Field globalsField = ClockManager.class.getDeclaredField("sGlobals");
        globalsField.setAccessible(true);
        Object firstGlobals = globalsField.get(null);
        invokeInitGlobals();
        Object secondGlobals = globalsField.get(null);

        // Instance initialization is skipped on subsequent calls, so they should be identical
        assertEquals(firstGlobals, secondGlobals);
    }

    @Test
    public void testAddOnClockChangedListener_registersWithServiceOnce() throws Exception {
        TestClockChangedListener listener1 = new TestClockChangedListener();
        TestClockChangedListener listener2 = new TestClockChangedListener();

        mClockManager.addOnClockChangedListener(listener1);
        verify(mMockService, times(1))
                .registerClockChangedListener(any(IClockManagerCallback.class), eq(USER_ID));

        mClockManager.addOnClockChangedListener(listener2);
        // Ensure adding a second listener does not trigger a new IPC call to the system server
        verify(mMockService, times(1))
                .registerClockChangedListener(any(IClockManagerCallback.class), eq(USER_ID));
    }

    @Test
    public void testRemoveOnClockChangedListener_unregistersWithServiceWhenEmpty()
            throws Exception {
        TestClockChangedListener listener1 = new TestClockChangedListener();
        mClockManager.addOnClockChangedListener(listener1);
        mClockManager.removeOnClockChangedListener(listener1);

        verify(mMockService, times(1))
                .unregisterClockChangedListener(any(IClockManagerCallback.class), eq(USER_ID));
    }

    @Test
    public void testGlobals_onClockChanged_dispatchesToListeners() throws Exception {
        TestClockChangedListener listener1 = new TestClockChangedListener();
        TestClockChangedListener listener2 = new TestClockChangedListener();

        mClockManager.addOnClockChangedListener(listener1);
        mClockManager.addOnClockChangedListener(listener2);

        Field globalsField = ClockManager.class.getDeclaredField("sGlobals");
        globalsField.setAccessible(true);
        Object globals = globalsField.get(null);
        assertNotNull(globals);

        // Simulate IPC callback arriving from the System Server
        IClockManagerCallback callback = (IClockManagerCallback) globals;
        callback.onClockChanged();

        assertEquals(1, listener1.callCount);
        assertEquals(1, listener2.callCount);
    }

    @Test
    public void testGetClockInstanceAsUser_usesProvidedUserId() throws Exception {
        when(mMockService.getClockInstance(OTHER_USER_ID)).thenReturn(mClockInstance);

        ClockInstance result = mClockManager.getClockInstanceAsUser(OTHER_USER_ID);

        assertEquals(mClockInstance, result);
        verify(mMockService).getClockInstance(OTHER_USER_ID);
        verify(mMockService, never()).getClockInstance(USER_ID); // Ensure default isn't used
    }

    @Test
    public void testGetClockDescriptionAsUser_usesProvidedUserId() throws Exception {
        when(mMockService.getClockDescription(OTHER_USER_ID)).thenReturn(mClockDescription);

        ClockDescription result = mClockManager.getClockDescriptionAsUser(OTHER_USER_ID);

        assertEquals(mClockDescription, result);
        verify(mMockService).getClockDescription(OTHER_USER_ID);
        verify(mMockService, never()).getClockDescription(USER_ID);
    }

    @Test
    public void testSetClockAsUser_usesProvidedUserId() throws Exception {
        when(mMockService.setClockWithAssets(
                        eq(mClockDescription), any(Bundle.class), eq(mCallback), eq(OTHER_USER_ID)))
                .thenReturn(null);

        mClockManager.setClockAsUser(mClockDescription, new HashMap<>(), mCallback, OTHER_USER_ID);

        verify(mMockService)
                .setClockWithAssets(
                        eq(mClockDescription), any(Bundle.class), eq(mCallback), eq(OTHER_USER_ID));
        verify(mMockService, never()).setClockWithAssets(any(), any(), any(), eq(USER_ID));
    }

    @Test
    public void testAddOnClockChangedListenerAsUser_registersForEachUserIndependently()
            throws Exception {
        TestClockChangedListener listenerUser10 = new TestClockChangedListener();
        TestClockChangedListener listenerUser11 = new TestClockChangedListener();

        mClockManager.addOnClockChangedListenerAsUser(listenerUser10, USER_ID);
        mClockManager.addOnClockChangedListenerAsUser(listenerUser11, OTHER_USER_ID);

        verify(mMockService, times(1)).registerClockChangedListener(any(), eq(USER_ID));
        verify(mMockService, times(1)).registerClockChangedListener(any(), eq(OTHER_USER_ID));
    }

    @Test
    public void testRemoveOnClockChangedListenerAsUser_unregistersTargetUserOnly()
            throws Exception {
        TestClockChangedListener listenerUser10 = new TestClockChangedListener();
        TestClockChangedListener listenerUser11 = new TestClockChangedListener();

        mClockManager.addOnClockChangedListenerAsUser(listenerUser10, USER_ID);
        mClockManager.addOnClockChangedListenerAsUser(listenerUser11, OTHER_USER_ID);

        // Remove listener for User 10 only
        mClockManager.removeOnClockChangedListenerAsUser(listenerUser10, USER_ID);

        // Ensure User 10 was unregistered and User 11 was not.
        verify(mMockService, times(1)).unregisterClockChangedListener(any(), eq(USER_ID));
        verify(mMockService, never()).unregisterClockChangedListener(any(), eq(OTHER_USER_ID));
    }

    @Test
    public void testAddOnClockChangedListener_duplicateListenerIgnored() throws Exception {
        TestClockChangedListener listener = new TestClockChangedListener();

        // Add the exact same listener twice
        mClockManager.addOnClockChangedListener(listener);
        mClockManager.addOnClockChangedListener(listener);

        // Service should only be called once to register
        verify(mMockService, times(1)).registerClockChangedListener(any(), eq(USER_ID));
        // If duplicates were improperly added, removing it once would leave 1 in the list
        // and skip the unregister IPC. We want to ensure it unregisters properly.
        mClockManager.removeOnClockChangedListener(listener);
        verify(mMockService, times(1)).unregisterClockChangedListener(any(), eq(USER_ID));
    }

    @Test
    public void testRemoveOnClockChangedListener_notAdded_doesNothing() throws Exception {
        TestClockChangedListener listener = new TestClockChangedListener();

        // Attempt to remove a listener that was never added
        mClockManager.removeOnClockChangedListener(listener);

        // It should silently ignore the request and NOT make an IPC call
        verify(mMockService, never()).unregisterClockChangedListener(any(), anyInt());
    }

    private void clearGlobals() throws Exception {
        Field globalsField = ClockManager.class.getDeclaredField("sGlobals");
        globalsField.setAccessible(true);
        globalsField.set(null, null);
    }

    private void invokeInitGlobals() throws Exception {
        Method initGlobalsMethod =
                ClockManager.class.getDeclaredMethod("initGlobals", IClockManagerService.class);
        initGlobalsMethod.setAccessible(true);
        initGlobalsMethod.invoke(null, mMockService);
    }

    private static class TestClockChangedListener implements OnClockChangedListener {
        int callCount = 0;

        @Override
        public void onClockChanged() {
            callCount++;
        }
    }
}
