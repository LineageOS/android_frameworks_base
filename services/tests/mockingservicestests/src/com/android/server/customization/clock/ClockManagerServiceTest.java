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

package com.android.server.customization.clock;

import static android.app.Flags.FLAG_CLOCK_MANAGER_SERVICE;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.nullable;

import android.app.ActivityManager;
import android.app.customization.clock.ClockDescription;
import android.app.customization.clock.ClockInstance;
import android.app.customization.clock.IClockManagerCallback;
import android.content.ComponentName;
import android.content.Context;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.PersistableBundle;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.dx.mockito.inline.extended.ExtendedMockito;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Tests for {@link ClockManagerService}.
 *
 * <p>Build/Install/Run: atest FrameworksMockingServicesTests:ClockManagerServiceTest
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ClockManagerServiceTest {

    private static final int USER_ID = 10;
    private static final long CALLBACK_TIMEOUT_MS = 5000;

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private MockitoSession mMockingSession;
    private ClockManagerService mService;
    private File mTestSystemDeDir;

    // Helper Stub to safely wait for Binder IPC callbacks during tests
    private static class TestCallback extends IClockManagerCallback.Stub {
        private final CountDownLatch mLatch = new CountDownLatch(1);

        @Override
        public void onClockChanged() {
            mLatch.countDown();
        }

        private boolean waitForCallback(long timeoutMs) throws InterruptedException {
            return mLatch.await(timeoutMs, TimeUnit.MILLISECONDS);
        }
    }

    @Before
    public void setUp() throws Exception {
        mSetFlagsRule.enableFlags(FLAG_CLOCK_MANAGER_SERVICE);

        // Prepare an isolated cache directory for the mocked file system interactions
        Context context = InstrumentationRegistry.getInstrumentation().getContext();
        mTestSystemDeDir = new File(context.getCacheDir(), "clock_manager_test_system_de");
        if (mTestSystemDeDir.exists()) {
            deleteRecursively(mTestSystemDeDir);
        }
        mTestSystemDeDir.mkdirs();

        mMockingSession =
                ExtendedMockito.mockitoSession()
                        .spyStatic(Environment.class)
                        .spyStatic(ActivityManager.class)
                        .strictness(Strictness.LENIENT)
                        .startMocking();

        ExtendedMockito.doReturn(mTestSystemDeDir)
                .when(() -> Environment.getDataSystemDeDirectory(anyInt()));

        // Mock ActivityManager IPC checks.
        ExtendedMockito.doReturn(USER_ID)
                .when(
                        () ->
                                ActivityManager.handleIncomingUser(
                                        anyInt(),
                                        anyInt(),
                                        anyInt(),
                                        anyBoolean(),
                                        anyBoolean(),
                                        nullable(String.class),
                                        nullable(String.class)));

        mService = new ClockManagerService();
    }

    @After
    public void tearDown() {
        try {
            if (mMockingSession != null) {
                mMockingSession.finishMocking();
            }
        } finally {
            if (mTestSystemDeDir != null && mTestSystemDeDir.exists()) {
                deleteRecursively(mTestSystemDeDir);
            }
        }
    }

    @Test
    public void testGetClockInstance_returnsNullOnFirstBoot() {
        ClockInstance instance = mService.getClockInstance(USER_ID);

        assertNull(instance);
    }

    @Test
    public void testGetClockInstance_returnsNullOnInvalidFile() throws Exception {
        File clockDescFile = new File(mTestSystemDeDir, "clock_description.xml");
        try (FileOutputStream out = new FileOutputStream(clockDescFile)) {
            out.write("invalid xml sequence".getBytes());
        }

        ClockInstance instance = mService.getClockInstance(USER_ID);

        assertNull(instance);
    }

    @Test
    public void testSetClockWithAssets_noAssets_successAndCallbacksFired() throws Exception {
        ComponentName componentName = new ComponentName("com.test", "com.test.Clock");
        ClockDescription description =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock1",
                        /* title= */ "Test Clock",
                        /* description= */ "A test clock",
                        /* seedColor= */ null,
                        /* assetNames= */ null,
                        /* content= */ null);

        TestCallback listenerCallback = new TestCallback();
        TestCallback completionCallback = new TestCallback();

        mService.registerClockChangedListener(listenerCallback, USER_ID);

        Map<String, ParcelFileDescriptor> pipes =
                mService.setClockWithAssets(
                        /* description= */ description,
                        /* extras= */ null,
                        /* completion= */ completionCallback,
                        /* userId= */ USER_ID);

        assertNotNull(pipes);
        assertTrue(pipes.isEmpty());

        // Verify both the observer and the direct caller are notified
        assertTrue(
                "Global observer was not notified",
                listenerCallback.waitForCallback(CALLBACK_TIMEOUT_MS));
        assertTrue(
                "Completion callback was not notified",
                completionCallback.waitForCallback(CALLBACK_TIMEOUT_MS));

        ClockInstance instance = mService.getClockInstance(USER_ID);
        assertNotNull(instance);
        assertEquals("clock1", instance.getClockDescription().getId());
        assertEquals(componentName, instance.getClockDescription().getComponentName());
        assertTrue(instance.getAssets() == null || instance.getAssets().isEmpty());
    }

    @Test
    public void testSetClockWithAssets_withAssetsAndBundle_successAndCallbacksFired()
            throws Exception {
        ComponentName componentName = new ComponentName("com.test", "com.test.Clock");
        List<String> assetNames = Arrays.asList("asset1.png", "asset2.png");
        PersistableBundle content = new PersistableBundle();
        content.putString("key", "value");
        ClockDescription description =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock2",
                        /* title= */ "Test Clock",
                        /* description= */ "A test clock",
                        /* seedColor= */ 12345,
                        /* assetNames= */ assetNames,
                        /* content= */ content);

        TestCallback listenerCallback = new TestCallback();
        TestCallback completionCallback = new TestCallback();

        mService.registerClockChangedListener(listenerCallback, USER_ID);

        Map<String, ParcelFileDescriptor> pipes =
                mService.setClockWithAssets(
                        /* description= */ description,
                        /* extras= */ null,
                        /* completion= */ completionCallback,
                        /* userId= */ USER_ID);

        assertNotNull(pipes);
        assertEquals(2, pipes.size());
        assertTrue(pipes.containsKey("asset1.png"));
        assertTrue(pipes.containsKey("asset2.png"));

        // Simulate client writing data into the reliable pipes
        byte[] data1 = "image_data1".getBytes();
        byte[] data2 = "image_data2".getBytes();

        writeToPfdAndClose(pipes.get("asset1.png"), data1);
        writeToPfdAndClose(pipes.get("asset2.png"), data2);

        // Wait for the service's asynchronous background threads to finish writing the files
        File clockDir = new File(mTestSystemDeDir, "clock");
        waitForFile(new File(clockDir, "asset1.png"), data1.length);
        waitForFile(new File(clockDir, "asset2.png"), data2.length);

        // Only after the thread finishes should the callbacks fire
        assertTrue(
                "Global observer was not notified",
                listenerCallback.waitForCallback(CALLBACK_TIMEOUT_MS));
        assertTrue(
                "Completion callback was not notified",
                completionCallback.waitForCallback(CALLBACK_TIMEOUT_MS));

        // Verify the ClockInstance details
        ClockInstance instance = mService.getClockInstance(USER_ID);
        assertNotNull(instance);
        assertEquals("clock2", instance.getClockDescription().getId());
        assertEquals(Integer.valueOf(12345), instance.getClockDescription().getSeedColor());
        assertEquals("value", instance.getClockDescription().getContent().getString("key"));

        Map<String, ParcelFileDescriptor> retrievedAssets = instance.getAssets();
        assertNotNull(retrievedAssets);
        assertEquals(2, retrievedAssets.size());

        // Verify the contents of the physical assets fetched back match perfectly
        byte[] read1 = readFromPfdAndClose(retrievedAssets.get("asset1.png"));
        byte[] read2 = readFromPfdAndClose(retrievedAssets.get("asset2.png"));

        assertArrayEquals(data1, read1);
        assertArrayEquals(data2, read2);

        closeClockInstance(instance);
    }

    @Test
    public void testUnregisterClockChangedListener_noCallback() throws Exception {
        ComponentName componentName = new ComponentName("com.test", "com.test.Clock");
        ClockDescription description =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock_unreg",
                        /* title= */ "Test Clock",
                        /* description= */ "A test clock",
                        /* seedColor= */ null,
                        /* assetNames= */ null,
                        /* content= */ null);

        TestCallback listenerCallback = new TestCallback();
        mService.registerClockChangedListener(listenerCallback, USER_ID);
        // Immediately unregister
        mService.unregisterClockChangedListener(listenerCallback, USER_ID);

        mService.setClockWithAssets(description, null, null, USER_ID);

        // Fast timeout since we expect it to fail (not be called)
        assertFalse(
                "Observer was incorrectly notified after unregistering",
                listenerCallback.waitForCallback(500));
    }

    @Test
    public void testSetClockWithAssets_updatesExistingAssetsSafely() throws Exception {
        // Setup Initial Assets
        ComponentName componentName = new ComponentName("com.test", "com.test.Clock");
        List<String> assetNames = Arrays.asList("asset1.png");
        ClockDescription description =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock3",
                        /* title= */ "Old Clock",
                        /* description= */ "An old clock",
                        /* seedColor= */ null,
                        /* assetNames= */ assetNames,
                        /* content= */ null);

        TestCallback completionCallback1 = new TestCallback();
        Map<String, ParcelFileDescriptor> pipes =
                mService.setClockWithAssets(
                        /* description= */ description,
                        /* extras= */ null,
                        /* completion= */ completionCallback1,
                        /* userId= */ USER_ID);

        assertNotNull(pipes);
        byte[] oldData = "old_data".getBytes();
        writeToPfdAndClose(pipes.get("asset1.png"), oldData);

        // Wait for background thread to finish writing first clock
        assertTrue(
                "First clock setup timed out",
                completionCallback1.waitForCallback(CALLBACK_TIMEOUT_MS));

        File clockDir = new File(mTestSystemDeDir, "clock");
        File file1 = new File(clockDir, "asset1.png");
        waitForFile(file1, oldData.length);

        // Overwrite with New Clock details with different assets
        List<String> newAssetNames = Arrays.asList("asset2.png");
        ClockDescription newDescription =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock4",
                        /* title= */ "New Clock",
                        /* description= */ "A new clock",
                        /* seedColor= */ null,
                        /* assetNames= */ newAssetNames,
                        /* content= */ null);

        TestCallback completionCallback2 = new TestCallback();
        Map<String, ParcelFileDescriptor> newPipes =
                mService.setClockWithAssets(
                        /* description= */ newDescription,
                        /* extras= */ null,
                        /* completion= */ completionCallback2,
                        /* userId= */ USER_ID);

        assertNotNull(newPipes);

        byte[] newData = "new_data".getBytes();
        writeToPfdAndClose(newPipes.get("asset2.png"), newData);

        assertTrue(
                "Second clock setup timed out",
                completionCallback2.waitForCallback(CALLBACK_TIMEOUT_MS));
        File file2 = new File(clockDir, "asset2.png");
        waitForFile(file2, newData.length);

        ClockInstance instance = mService.getClockInstance(USER_ID);
        assertNotNull(instance);
        assertEquals("clock4", instance.getClockDescription().getId());
        assertEquals(1, instance.getAssets().size());
        assertTrue(instance.getAssets().containsKey("asset2.png"));
        // Assert that the old asset file is deleted
        assertFalse("Old asset file must be deleted", file1.exists());
        closeClockInstance(instance);
    }

    @Test
    public void testSetClockWithAssets_noAssetsClearsOldAssets() throws Exception {
        ComponentName componentName = new ComponentName("com.test", "com.test.Clock");
        List<String> assetNames = Arrays.asList("asset1.png");
        ClockDescription description =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock_old",
                        /* title= */ "Old Clock",
                        /* description= */ "An old clock",
                        /* seedColor= */ null,
                        /* assetNames= */ assetNames,
                        /* content= */ null);

        TestCallback completionCallback1 = new TestCallback();
        Map<String, ParcelFileDescriptor> pipes =
                mService.setClockWithAssets(
                        /* description= */ description,
                        /* extras= */ null,
                        /* completion= */ completionCallback1,
                        /* userId= */ USER_ID);

        assertNotNull(pipes);
        byte[] oldData = "old_data".getBytes();
        writeToPfdAndClose(pipes.get("asset1.png"), oldData);
        assertTrue(
                "First clock setup timed out",
                completionCallback1.waitForCallback(CALLBACK_TIMEOUT_MS));

        File clockDir = new File(mTestSystemDeDir, "clock");
        File file1 = new File(clockDir, "asset1.png");
        waitForFile(file1, oldData.length);

        // Overwrite with empty assets list
        ClockDescription newDescription =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock_new",
                        /* title= */ "New Clock",
                        /* description= */ "A new clock",
                        /* seedColor= */ null,
                        /* assetNames= */ null,
                        /* content= */ null);

        TestCallback completionCallback2 = new TestCallback();
        Map<String, ParcelFileDescriptor> newPipes =
                mService.setClockWithAssets(
                        /* description= */ newDescription,
                        /* extras= */ null,
                        /* completion= */ completionCallback2,
                        /* userId= */ USER_ID);

        assertNotNull(newPipes);
        assertTrue(newPipes.isEmpty());
        assertTrue(
                "Empty clock setup timed out",
                completionCallback2.waitForCallback(CALLBACK_TIMEOUT_MS));
        assertFalse("Old asset file must be deleted", file1.exists());

        ClockInstance instance = mService.getClockInstance(USER_ID);
        assertNotNull(instance);
        assertEquals("clock_new", instance.getClockDescription().getId());
        assertTrue(instance.getAssets() == null || instance.getAssets().isEmpty());

        closeClockInstance(instance);
    }

    @Test
    public void testSetClockWithAssets_cleanupIgnoresActiveTempFiles() throws Exception {
        File clockDir = new File(mTestSystemDeDir, "clock");
        clockDir.mkdirs();

        // Create a fake "active download" temp file to simulate another thread
        File activeTempFile = new File(clockDir, "clock_assets_12345.tmp");
        try (FileOutputStream out = new FileOutputStream(activeTempFile)) {
            out.write("downloading...".getBytes());
        }
        assertTrue(activeTempFile.exists());

        // Set a new clock with no assets
        ComponentName componentName = new ComponentName("com.test", "com.test.Clock");
        ClockDescription description =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock_safe",
                        /* title= */ "Safe Clock",
                        /* description= */ "",
                        /* seedColor= */ null,
                        /* assetNames= */ null,
                        /* content= */ null);

        TestCallback completionCallback = new TestCallback();
        mService.setClockWithAssets(
                /* description= */ description,
                /* extras= */ null,
                /* completion= */ completionCallback,
                /* userId= */ USER_ID);

        assertTrue(completionCallback.waitForCallback(CALLBACK_TIMEOUT_MS));
        // Verify that the .tmp file was not deleted
        assertTrue("Active .tmp file was incorrectly deleted!", activeTempFile.exists());
    }

    @Test
    public void testSetClockWithAssets_rapidConsecutiveRequests_abortsOldRequest()
            throws Exception {
        ComponentName componentName = new ComponentName("com.test", "com.test.Clock");
        // Setup Clock 1
        ClockDescription clockDescription1 =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock1",
                        /* title= */ "Clock 1",
                        /* description= */ "",
                        /* seedColor= */ null,
                        /* assetNames= */ Arrays.asList("asset1.png"),
                        /* content= */ null);
        TestCallback completionCallback1 = new TestCallback();
        // Setup Clock 2
        ClockDescription clockDescription2 =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock2",
                        /* title= */ "Clock 2",
                        /* description= */ "",
                        /* seedColor= */ null,
                        /* assetNames= */ Arrays.asList("asset2.png"),
                        /* content= */ null);
        TestCallback completionCallback2 = new TestCallback();

        // Trigger Request 1
        Map<String, ParcelFileDescriptor> pipesA =
                mService.setClockWithAssets(
                        /* description= */ clockDescription1,
                        /* extras= */ null,
                        /* completion= */ completionCallback1,
                        /* userId= */ USER_ID);
        // Trigger Request 2
        Map<String, ParcelFileDescriptor> pipesB =
                mService.setClockWithAssets(
                        /* description= */ clockDescription2,
                        /* extras= */ null,
                        /* completion= */ completionCallback2,
                        /* userId= */ USER_ID);

        // Simulate Clock 2 finishing
        writeToPfdAndClose(pipesB.get("asset2.png"), "data_2".getBytes());
        // 2 committed
        assertTrue(
                "Clock 2 setup timed out",
                completionCallback2.waitForCallback(CALLBACK_TIMEOUT_MS));

        // Verify system state is Clock 2
        ClockInstance instance = mService.getClockInstance(USER_ID);
        assertEquals("clock2", instance.getClockDescription().getId());
        closeClockInstance(instance);

        // Simulate Clock 1 finishing
        writeToPfdAndClose(pipesA.get("asset1.png"), "data_1".getBytes());
        // Callback 1 should not fire because it was aborted
        assertFalse(
                "Clock 1 callback incorrectly fired! Token abort failed.",
                completionCallback1.waitForCallback(1000));
        // The final system state should be Clock 2, and asset1 should not exist
        ClockInstance finalInstance = mService.getClockInstance(USER_ID);
        assertEquals("clock2", finalInstance.getClockDescription().getId());
        File clockDir = new File(mTestSystemDeDir, "clock");
        File file1 = new File(clockDir, "asset1.png");
        assertFalse("Obsolete file 1 was incorrectly committed!", file1.exists());
        closeClockInstance(finalInstance);
    }

    @Test
    public void testGetClockDescriptionFile_noFile_returnsNull() {
        ParcelFileDescriptor pfd = mService.getClockDescriptionFile(USER_ID);

        assertNull(pfd);
    }

    @Test
    public void testGetClockDescriptionFile_returnsValidPfd() throws Exception {
        ComponentName componentName = new ComponentName("com.test", "com.test.Clock");
        ClockDescription description =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock1",
                        /* title= */ "Test Clock",
                        /* description= */ "A test clock",
                        /* seedColor= */ null,
                        /* assetNames= */ null,
                        /* content= */ null);

        TestCallback completionCallback = new TestCallback();
        Map<String, ParcelFileDescriptor> pipes =
                mService.setClockWithAssets(
                        /* description= */ description,
                        /* extras= */ null,
                        /* completion= */ completionCallback,
                        /* userId= */ USER_ID);

        assertNotNull(pipes);
        assertTrue(pipes.isEmpty());

        ParcelFileDescriptor pfd = mService.getClockDescriptionFile(USER_ID);

        assertNotNull(pfd);
        pfd.close();
    }

    @Test
    public void testGetClockDescription_noFile_returnsNull() {
        ClockDescription description = mService.getClockDescription(USER_ID);

        assertNull(description);
    }

    @Test
    public void testGetClockDescription_returnsValidDescription() throws Exception {
        ComponentName componentName = new ComponentName("com.test", "com.test.Clock");
        ClockDescription description =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock1",
                        /* title= */ "Test Clock",
                        /* description= */ "A test clock",
                        /* seedColor= */ null,
                        /* assetNames= */ null,
                        /* content= */ null);

        TestCallback completionCallback = new TestCallback();
        Map<String, ParcelFileDescriptor> pipes =
                mService.setClockWithAssets(
                        /* description= */ description,
                        /* extras= */ null,
                        /* completion= */ completionCallback,
                        /* userId= */ USER_ID);

        assertNotNull(pipes);
        assertTrue(pipes.isEmpty());

        ClockDescription result = mService.getClockDescription(USER_ID);

        assertNotNull(result);
        assertEquals("clock1", result.getId());
        assertEquals(componentName, result.getComponentName());
    }

    @Test
    public void testSetClockWithAssets_maliciousRelativePath_throwsException() {
        ComponentName componentName = new ComponentName("com.test", "com.test.Clock");
        // Malicious asset name attempting a path traversal attack
        List<String> assetNames = Arrays.asList("../shared_prefs/settings.xml");
        ClockDescription description =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock_malicious_1",
                        /* title= */ "Malicious Clock",
                        /* description= */ "A clock with a path traversal attack",
                        /* seedColor= */ null,
                        /* assetNames= */ assetNames,
                        /* content= */ null);

        // Verify that the service instantly aborts and throws an exception
        assertThrows(
                "Service must reject relative path traversal attempts",
                IllegalArgumentException.class,
                () -> {
                    mService.setClockWithAssets(
                            /* description= */ description,
                            /* extras= */ null,
                            /* completion= */ null,
                            /* userId= */ USER_ID);
                });
    }

    @Test
    public void testSetClockWithAssets_maliciousAbsolutePath_throwsException() {
        ComponentName componentName = new ComponentName("com.test", "com.test.Clock");
        // Malicious asset name attempting to overwrite an absolute system path
        List<String> assetNames = Arrays.asList("/data/system/users/0/settings.db");
        ClockDescription description =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock_malicious_2",
                        /* title= */ "Malicious Clock",
                        /* description= */ "A clock with an absolute path attack",
                        /* seedColor= */ null,
                        /* assetNames= */ assetNames,
                        /* content= */ null);

        // Verify that the service instantly aborts and throws an exception
        assertThrows(
                "Service must reject absolute path attempts",
                IllegalArgumentException.class,
                () -> {
                    mService.setClockWithAssets(
                            /* description= */ description,
                            /* extras= */ null,
                            /* completion= */ null,
                            /* userId= */ USER_ID);
                });
    }

    @Test
    public void testSetClockWithAssets_clientHangs_watchdogAbortsTransfer() throws Exception {
        ComponentName componentName = new ComponentName("com.test", "com.test.Clock");
        List<String> assetNames = Arrays.asList("asset_hang.png");
        ClockDescription description =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock_timeout",
                        /* title= */ "Timeout Clock",
                        /* description= */ "Simulates a frozen client",
                        /* seedColor= */ null,
                        /* assetNames= */ assetNames,
                        /* content= */ null);

        TestCallback completionCallback = new TestCallback();

        // Trigger the update
        Map<String, ParcelFileDescriptor> pipes =
                mService.setClockWithAssets(
                        /* description= */ description,
                        /* extras= */ null,
                        /* completion= */ completionCallback,
                        /* userId= */ USER_ID);

        assertNotNull(pipes);
        assertTrue(pipes.containsKey("asset_hang.png"));

        // Hang the client for 12 seconds
        boolean didCallbackFire =
                completionCallback.waitForCallback(Duration.ofSeconds(12).toMillis());

        // Verify the service correctly aborted the request
        assertFalse("Completion callback should NOT fire on a timed-out abort", didCallbackFire);
        // Verify the clock description was not committed
        ClockInstance instance = mService.getClockInstance(USER_ID);
        assertNull("System state should remain unchanged after an aborted transfer", instance);
        // Verify temp files deleted
        File clockDir = new File(mTestSystemDeDir, "clock");
        File finalAssetFile = new File(clockDir, "asset_hang.png");

        assertFalse("Final asset file must not exist", finalAssetFile.exists());
        if (clockDir.exists()) {
            File[] remainingFiles = clockDir.listFiles();
            if (remainingFiles != null) {
                for (File file : remainingFiles) {
                    assertFalse(
                            "Temporary file was not cleaned up by the watchdog: " + file.getName(),
                            file.getName().endsWith(".tmp"));
                }
            }
        }
        pipes.get("asset_hang.png").close();
    }

    private void deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        file.delete();
    }

    private void closeClockInstance(ClockInstance instance) {
        if (instance != null && instance.getAssets() != null) {
            for (ParcelFileDescriptor pfd : instance.getAssets().values()) {
                try {
                    if (pfd != null) {
                        pfd.close();
                    }
                } catch (IOException e) {
                    // Do nothing here
                }
            }
        }
    }

    private void writeToPfdAndClose(ParcelFileDescriptor pfd, byte[] data) throws IOException {
        assertNotNull("Failed to open pipe for writing", pfd);
        try (FileOutputStream fos = new ParcelFileDescriptor.AutoCloseOutputStream(pfd)) {
            fos.write(data);
            fos.flush();
        }
    }

    private byte[] readFromPfdAndClose(ParcelFileDescriptor pfd) throws IOException {
        assertNotNull("Failed to open pipe for reading", pfd);
        try (FileInputStream fis = new ParcelFileDescriptor.AutoCloseInputStream(pfd);
                ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int len;
            while ((len = fis.read(buffer)) != -1) {
                bos.write(buffer, 0, len);
            }
            return bos.toByteArray();
        }
    }

    private void waitForFile(File file, long expectedSize) throws InterruptedException {
        long timeoutMs = 5000;
        long endTime = System.currentTimeMillis() + timeoutMs;
        final Object lock = new Object();

        synchronized (lock) {
            while ((!file.exists() || file.length() < expectedSize)
                    && System.currentTimeMillis() < endTime) {
                lock.wait(100);
            }
        }

        assertTrue(
                "File " + file.getName() + " was not created or fully written in time.",
                file.exists() && file.length() == expectedSize);
    }

    @Test
    public void testDump_outputsStateAndAssets() throws Exception {
        ComponentName componentName = new ComponentName("com.test", "com.test.Clock");
        ClockDescription description =
                new ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ "clock1",
                        /* title= */ "Test Clock",
                        /* description= */ "A test clock",
                        /* seedColor= */ null,
                        /* assetNames= */ List.of("asset1.png"),
                        /* content= */ null);

        mService.registerClockChangedListener(new TestCallback(), USER_ID);

        Map<String, ParcelFileDescriptor> pipes =
                mService.setClockWithAssets(
                        /* description= */ description,
                        /* extras= */ null,
                        /* completion= */ new TestCallback(),
                        /* userId= */ USER_ID);

        writeToPfdAndClose(pipes.get("asset1.png"), new byte[] {1, 2, 3, 4});
        File assetFile = new File(new File(mTestSystemDeDir, "clock"), "asset1.png");
        waitForFile(assetFile, 4);

        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        mService.dump(null, pw, new String[0]);
        pw.flush();

        String dumpOutput = sw.toString();
        assertTrue(dumpOutput.contains("ClockManagerService State:"));
        assertTrue(dumpOutput.contains("Registered Listeners"));
        assertTrue(dumpOutput.contains("clock1"));
        assertTrue(dumpOutput.contains("asset1.png"));
    }
}
