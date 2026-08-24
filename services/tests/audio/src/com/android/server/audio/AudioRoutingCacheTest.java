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

package com.android.server.audio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.AudioSystem;
import android.os.ParcelFileDescriptor;
import android.os.SharedMemory;
import android.system.ErrnoException;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@MediumTest
@RunWith(AndroidJUnit4.class)
public class AudioRoutingCacheTest {
    private static final String TAG = "AudioRoutingCacheTest";
    private static boolean sNativeLibLoaded = false;

    static {
        try {
            System.loadLibrary("audioservicestestjni");
            sNativeLibLoaded = true;
        } catch (UnsatisfiedLinkError e) {
            Log.w(TAG, "Could not load audioservicestestjni", e);
        }
    }

    private static final int MAGIC = 0x41524348;

    private SharedMemory mSharedMemory;
    private ByteBuffer mBuffer;

    private static class TestAudioRoutingCache extends AudioRoutingCache {
        long mSeqNum = 0;
        long mSeqNumForVolume = 0;
        Map<AudioAttributes, List<AudioDeviceAttributes>> mFakeMap = new HashMap<>();
        Map<AudioAttributes, List<AudioDeviceAttributes>> mFakeMapForVolume = new HashMap<>();
        int mGetMapCallCount = 0;

        TestAudioRoutingCache(ParcelFileDescriptor pfd) throws ErrnoException {
            super(pfd);
        }

        @Override
        protected long getSequenceNumber(ByteBuffer buffer, boolean forVolume) {
            return forVolume ? mSeqNumForVolume : mSeqNum;
        }

        @Override
        protected long getAttributeDeviceMapping(ByteBuffer buffer, boolean forVolume,
                Map<AudioAttributes, List<AudioDeviceAttributes>> destMap) {
            mGetMapCallCount++;
            if (forVolume) {
                destMap.putAll(mFakeMapForVolume);
                return mSeqNumForVolume;
            } else {
                destMap.putAll(mFakeMap);
                return mSeqNum;
            }
        }
    }

    @Before
    public void setUp() throws Exception {
        mSharedMemory = SharedMemory.create("AudioRoutingCacheTest", 2 * 1024 * 1024);
        mBuffer = mSharedMemory.mapReadWrite();
        mBuffer.order(ByteOrder.nativeOrder());
    }

    @After
    public void tearDown() {
        if (mBuffer != null) {
            SharedMemory.unmap(mBuffer);
            mBuffer = null;
        }
        if (mSharedMemory != null) {
            mSharedMemory.close();
            mSharedMemory = null;
        }
    }

    @Test
    public void testInvalidMagic() throws Exception {
        mBuffer.putInt(0, 0xBADBEEFF);
        try (ParcelFileDescriptor pfd = mSharedMemory.getFdDup()) {
            assertNull(AudioRoutingCache.create(pfd));
        }
    }

    @Test
    public void testValidInit() throws Exception {
        mBuffer.putInt(0, MAGIC);
        try (ParcelFileDescriptor pfd = mSharedMemory.getFdDup();
                TestAudioRoutingCache cache = new TestAudioRoutingCache(pfd)) {
            assertNotNull(cache);
        }
    }

    @Test
    public void testGetDevices() throws Exception {
        mBuffer.putInt(0, MAGIC);
        AudioAttributes attr = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        List<AudioDeviceAttributes> devices = new ArrayList<>();
        devices.add(new AudioDeviceAttributes(
                AudioSystem.DEVICE_OUT_SPEAKER, "speaker_addr"));

        List<AudioDeviceAttributes> devicesForVolume = new ArrayList<>();
        devicesForVolume.add(new AudioDeviceAttributes(
                AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP, "bt_addr"));

        try (ParcelFileDescriptor pfd = mSharedMemory.getFdDup();
                TestAudioRoutingCache cache = new TestAudioRoutingCache(pfd)) {

            cache.mFakeMap.put(attr, devices);
            cache.mSeqNum = 1;
            cache.mFakeMapForVolume.put(attr, devicesForVolume);
            cache.mSeqNumForVolume = 2;

            List<AudioDeviceAttributes> result = cache.getDevicesForAttributes(attr, /*forVolume=*/
                    false);
            assertNotNull(result);
            assertEquals(1, result.size());
            assertEquals(AudioSystem.DEVICE_OUT_SPEAKER, result.get(0).getInternalType());
            assertEquals("speaker_addr", result.get(0).getAddress());

            List<AudioDeviceAttributes> resultForVolume = cache.getDevicesForAttributes(
                    attr, /*forVolume=*/true);
            assertNotNull(resultForVolume);
            assertEquals(1, resultForVolume.size());
            assertEquals(AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP,
                    resultForVolume.get(0).getInternalType());
            assertEquals("bt_addr", resultForVolume.get(0).getAddress());
        }
    }

    @Test
    public void testCacheHit() throws Exception {
        mBuffer.putInt(0, MAGIC);
        try (ParcelFileDescriptor pfd = mSharedMemory.getFdDup();
                TestAudioRoutingCache cache = new TestAudioRoutingCache(pfd)) {

            AudioAttributes attr = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build();
            List<AudioDeviceAttributes> devices = new ArrayList<>();
            devices.add(new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_SPEAKER, "speaker"));

            cache.mFakeMap.put(attr, devices);
            cache.mSeqNum = 1;

            // First call should populate cache
            List<AudioDeviceAttributes> res1 = cache.getDevicesForAttributes(attr, false);
            assertNotNull(res1);
            assertEquals(1, cache.mGetMapCallCount);

            // Clear fake map to ensure we are not reading from it again
            cache.mFakeMap.clear();

            // Second call should hit cache
            List<AudioDeviceAttributes> res2 = cache.getDevicesForAttributes(attr, false);
            assertNotNull(res2);
            assertEquals(res1, res2);
            assertEquals(1, cache.mGetMapCallCount); // Call count should still be 1
        }
    }

    @Test
    public void testCacheUpdate() throws Exception {
        mBuffer.putInt(0, MAGIC);
        try (ParcelFileDescriptor pfd = mSharedMemory.getFdDup();
                TestAudioRoutingCache cache = new TestAudioRoutingCache(pfd)) {

            AudioAttributes attr = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build();
            List<AudioDeviceAttributes> devices1 = new ArrayList<>();
            devices1.add(new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_SPEAKER, "speaker"));
            List<AudioDeviceAttributes> devices2 = new ArrayList<>();
            devices2.add(new AudioDeviceAttributes(
                    AudioSystem.DEVICE_OUT_WIRED_HEADPHONE, "headphone"));

            cache.mFakeMap.put(attr, devices1);
            cache.mSeqNum = 1;

            // First call
            List<AudioDeviceAttributes> res1 = cache.getDevicesForAttributes(attr, false);
            assertEquals(1, cache.mGetMapCallCount);
            assertEquals(devices1, res1);

            // Change data and seq num
            cache.mFakeMap.put(attr, devices2);
            cache.mSeqNum = 2;

            // Second call should update cache
            List<AudioDeviceAttributes> res2 = cache.getDevicesForAttributes(attr, false);
            assertEquals(2, cache.mGetMapCallCount);
            assertEquals(devices2, res2);
        }
    }

    @Test
    public void testGetDevicesNoMatch() throws Exception {
        mBuffer.putInt(0, MAGIC);
        try (ParcelFileDescriptor pfd = mSharedMemory.getFdDup();
                TestAudioRoutingCache cache = new TestAudioRoutingCache(pfd)) {

            AudioAttributes attrMedia = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build();
            AudioAttributes attrAlarm = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .build();
            List<AudioDeviceAttributes> devices = new ArrayList<>();
            devices.add(new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_SPEAKER, "speaker"));

            cache.mFakeMap.put(attrMedia, devices);
            cache.mSeqNum = 1;

            // Query for USAGE_ALARM which is not in cache
            List<AudioDeviceAttributes> res = cache.getDevicesForAttributes(attrAlarm, false);
            assertNull(res);
        }
    }

    @Test
    public void testGetDevicesBestMatch() throws Exception {
        mBuffer.putInt(0, MAGIC);
        try (ParcelFileDescriptor pfd = mSharedMemory.getFdDup();
                TestAudioRoutingCache cache = new TestAudioRoutingCache(pfd)) {

            AudioAttributes attrGeneric = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build();
            AudioAttributes attrSpecific = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            AudioAttributes attrMovie = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build();

            List<AudioDeviceAttributes> devicesGeneric = new ArrayList<>();
            devicesGeneric.add(new AudioDeviceAttributes(
                    AudioSystem.DEVICE_OUT_SPEAKER, "speaker"));

            List<AudioDeviceAttributes> devicesSpecific = new ArrayList<>();
            devicesSpecific.add(new AudioDeviceAttributes(
                    AudioSystem.DEVICE_OUT_WIRED_HEADPHONE, "headphone"));

            cache.mFakeMap.put(attrGeneric, devicesGeneric);
            cache.mFakeMap.put(attrSpecific, devicesSpecific);
            cache.mSeqNum = 1;

            // Query with specific attributes (music) -> should match attrSpecific
            List<AudioDeviceAttributes> res1 = cache.getDevicesForAttributes(attrSpecific, false);
            assertEquals(devicesSpecific, res1);

            // Query with movie attributes -> should fallback to attrGeneric
            List<AudioDeviceAttributes> res2 = cache.getDevicesForAttributes(attrMovie, false);
            assertEquals(devicesGeneric, res2);
        }
    }

    private void writeSampleLayoutData(ByteBuffer buf, boolean forVolume,
            int usage, int contentType, int deviceType, String deviceAddress) {
        int queueOffset = forVolume ? AudioRoutingCache.QUEUE_BYTE_SIZE : 0;
        buf.putInt(queueOffset + 0, MAGIC);
        buf.putInt(queueOffset + 4, 1);
        buf.putInt(queueOffset + 8, 0);

        int dataOffset = queueOffset + 16;
        buf.putLong(dataOffset + 0, 2); // even sequence lock
        buf.putInt(dataOffset + 8, 1);  // numCachedAttributes = 1

        int attrOffset = dataOffset + 12;
        buf.putInt(attrOffset + 0, contentType);
        buf.putInt(attrOffset + 4, usage);
        buf.putInt(attrOffset + 8, 0);
        buf.putInt(attrOffset + 12, 0);

        int numDevicesOffset = attrOffset + 272;
        buf.putInt(numDevicesOffset, 1);

        int deviceTypesOffset = numDevicesOffset + 4;
        buf.putInt(deviceTypesOffset, deviceType);

        int deviceAddressesOffset = deviceTypesOffset + (4 * Integer.BYTES);
        if (deviceAddress != null && !deviceAddress.isEmpty()) {
            byte[] addrBytes = deviceAddress.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            for (int i = 0; i < addrBytes.length
                    && i < AudioRoutingCache.MAX_DEVICE_ADDRESS_STRING_LEN; i++) {
                buf.put(deviceAddressesOffset + i, addrBytes[i]);
            }
            buf.put(deviceAddressesOffset + Math.min(addrBytes.length,
                    AudioRoutingCache.MAX_DEVICE_ADDRESS_STRING_LEN), (byte) 0);
        }
    }

    @Test
    public void testDump() throws Exception {
        mBuffer.putInt(0, MAGIC);
        try (ParcelFileDescriptor pfd = mSharedMemory.getFdDup();
                TestAudioRoutingCache cache = new TestAudioRoutingCache(pfd)) {

            AudioAttributes attr = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build();
            List<AudioDeviceAttributes> devices = new ArrayList<>();
            devices.add(new AudioDeviceAttributes(AudioSystem.DEVICE_OUT_SPEAKER, "speaker"));

            cache.mFakeMap.put(attr, devices);
            cache.mSeqNum = 1;
            cache.getDevicesForAttributes(attr, false);

            java.io.StringWriter sw = new java.io.StringWriter();
            java.io.PrintWriter pw = new java.io.PrintWriter(sw);
            cache.dump(pw);
            pw.flush();
            String dumpOutput = sw.toString();
            assertNotNull(dumpOutput);
            assertTrue(dumpOutput.contains("AudioRoutingCache"));
        }
    }

    @Test
    public void testRealJniAndDump() throws Exception {
        assumeTrue("audioservicestestjni must be loaded", sNativeLibLoaded);

        writeSampleLayoutData(mBuffer, /*forVolume=*/false,
                AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MUSIC,
                AudioSystem.DEVICE_OUT_SPEAKER, "speaker_jni_addr");
        writeSampleLayoutData(mBuffer, /*forVolume=*/true,
                AudioAttributes.USAGE_ALARM, AudioAttributes.CONTENT_TYPE_UNKNOWN,
                AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP, "bt_jni_addr");

        try (ParcelFileDescriptor pfd = mSharedMemory.getFdDup()) {
            AudioRoutingCache cache = AudioRoutingCache.create(pfd);
            assertNotNull(cache);

            AudioAttributes attrMedia = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();

            List<AudioDeviceAttributes> devices =
                    cache.getDevicesForAttributes(attrMedia, false);
            assertNotNull(devices);
            assertEquals(1, devices.size());
            assertEquals(AudioSystem.DEVICE_OUT_SPEAKER, devices.get(0).getInternalType());
            assertEquals("speaker_jni_addr", devices.get(0).getAddress());

            cache.close();
        }
    }

    @Test
    public void testNullPfdCreate() {
        assertNull(AudioRoutingCache.create(null));
    }

    @Test
    public void testJniSequenceLockReadFailure() throws Exception {
        assumeTrue("audioservicestestjni must be loaded", sNativeLibLoaded);

        writeSampleLayoutData(mBuffer, /*forVolume=*/false,
                AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MUSIC,
                AudioSystem.DEVICE_OUT_SPEAKER, "speaker_addr");

        // Make sequence lock odd (1), indicating a write in progress
        mBuffer.putLong(16, 1);

        try (ParcelFileDescriptor pfd = mSharedMemory.getFdDup();
                AudioRoutingCache cache = AudioRoutingCache.create(pfd)) {
            AudioAttributes attr = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build();

            List<AudioDeviceAttributes> result = cache.getDevicesForAttributes(attr, false);
            assertNull(result);
        }
    }
}
