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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.audiopolicy.AudioAttributesMatchHelper;
import android.os.ParcelFileDescriptor;
import android.os.SharedMemory;
import android.system.ErrnoException;
import android.system.OsConstants;
import android.util.Log;

import com.android.internal.annotations.VisibleForTesting;

import java.io.PrintWriter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Java wrapper for the shared memory routing cache.
 * Maps the memory and provides local AudioAttributes to device routing resolution.
 */
public class AudioRoutingCache implements AutoCloseable {
    private static final String TAG = "AudioRoutingCache";

    private static final boolean DEBUG = false;

    private static final int MAGIC = 0x41524348;  // "ARCH"
    // Size of a single AudioRoutingStateQueue structure.
    // NOTE: This value is derived from sizeof(AudioRoutingStateQueue) in native
    // (AudioRoutingCache.h: kMaxDevicesPerAttribute = 4, kMaxDevicesAddressLen = 32,
    // kMaxCachedAttributes = 64). If any limits or structures in AudioRoutingCache.h change,
    // QUEUE_BYTE_SIZE, MIN_LAYOUT_SIZE, and related tests (AudioRoutingCacheTest,
    // AudioServiceTest) MUST also be updated.
    @VisibleForTesting
    static final int QUEUE_BYTE_SIZE = 53808;

    // Minimum expected size of AudioRoutingStateQueueLayout structure
    // (2 * QUEUE_BYTE_SIZE = 107616 bytes).
    // Serves as an early defensive check in Java; definitive layout bounds check is enforced
    // dynamically via sizeof(AudioRoutingStateQueueLayout) in JNI.
    private static final int MIN_LAYOUT_SIZE = 2 * QUEUE_BYTE_SIZE;

    // Maximum length in bytes for a device address in native shared memory
    // (including null terminator). Matches AUDIO_DEVICE_MAX_ADDRESS_LEN in <system/audio.h>
    // and kMaxDevicesAddressLen in AudioRoutingCache.h.
    @VisibleForTesting
    static final int MAX_DEVICE_ADDRESS_LEN = 32;

    // Maximum string character length for a device address excluding null terminator.
    @VisibleForTesting
    static final int MAX_DEVICE_ADDRESS_STRING_LEN = MAX_DEVICE_ADDRESS_LEN - 1;

    private SharedMemory mSharedMemory;
    /** Direct map buffer backed by SharedMemory */
    private ByteBuffer mBuffer;

    private Map<AudioAttributes, List<AudioDeviceAttributes>> mAttributeDeviceMapping = null;
    private Map<AudioAttributes, List<AudioDeviceAttributes>> mAttributeDeviceMappingForVolume =
            null;
    private long mLastSequenceNumber = -1;
    private long mLastSequenceNumberForVolume = -1;

    @VisibleForTesting
    AudioRoutingCache(@NonNull ParcelFileDescriptor pfd) throws ErrnoException {
        try {
            mSharedMemory = SharedMemory.fromFileDescriptor(pfd);
            if (mSharedMemory == null || mSharedMemory.getSize() < MIN_LAYOUT_SIZE) {
                int size = mSharedMemory != null ? mSharedMemory.getSize() : -1;
                Log.e(TAG, "AudioRoutingCache: SharedMemory size too small or null: " + size
                        + ", required: " + MIN_LAYOUT_SIZE);
                if (mSharedMemory != null) {
                    mSharedMemory.close();
                    mSharedMemory = null;
                }
                throw new ErrnoException("AudioRoutingCache: SharedMemory size too small or null",
                        OsConstants.EINVAL);
            }
            try {
                mBuffer = mSharedMemory.mapReadOnly();
            } catch (ErrnoException e) {
                mSharedMemory.close();
                mSharedMemory = null;
                throw e;
            }
            mBuffer.order(ByteOrder.nativeOrder());

            if (mBuffer.getInt(0) != MAGIC) {
                Log.e(TAG, "AudioRoutingCache: Invalid Magic 0x"
                        + Integer.toHexString(mBuffer.getInt(0)));
                SharedMemory.unmap(mBuffer);
                mBuffer = null;
                mSharedMemory.close();
                mSharedMemory = null;
                throw new ErrnoException("AudioRoutingCache: Invalid Magic", OsConstants.EINVAL);
            }
        } catch (Exception e) {
            if (mBuffer != null) {
                SharedMemory.unmap(mBuffer);
                mBuffer = null;
            }
            if (mSharedMemory != null) {
                mSharedMemory.close();
                mSharedMemory = null;
            }
            throw e;
        } finally {
            try {
                pfd.close();
            } catch (Exception closeEx) {
                Log.w(TAG, "Failed to close ParcelFileDescriptor in finally", closeEx);
            }
        }
    }

    /**
     * Creates an AudioRoutingCache from the given file descriptor.
     * @return a valid AudioRoutingCache instance, or null if initialization fails.
     */
    @Nullable
    public static AudioRoutingCache create(@NonNull ParcelFileDescriptor pfd) {
        try {
            return new AudioRoutingCache(pfd);
        } catch (Exception e) {
            Log.e(TAG, "Failed to create AudioRoutingCache", e);
            return null;
        }
    }

    @Override
    public void close() {
        if (mBuffer != null) {
            SharedMemory.unmap(mBuffer);
            mBuffer = null;
        }
        if (mSharedMemory != null) {
            mSharedMemory.close();
            mSharedMemory = null;
        }
    }

    private Map<AudioAttributes, List<AudioDeviceAttributes>> updateAudioAttributeDeviceMapping(
            boolean forVolume) {
        long currentSeq = getSequenceNumber(mBuffer, forVolume);
        Map<AudioAttributes, List<AudioDeviceAttributes>> mapping = forVolume
                ? mAttributeDeviceMappingForVolume : mAttributeDeviceMapping;
        long lastSeq = forVolume ? mLastSequenceNumberForVolume : mLastSequenceNumber;

        if (mapping == null || currentSeq != lastSeq) {
            // nativeGetAttributeDeviceMapping updates the passed Map directly
            Map<AudioAttributes, List<AudioDeviceAttributes>> destMap =
                    new HashMap<>();
            long seq = getAttributeDeviceMapping(mBuffer, forVolume, destMap);
            if (seq != -1) {
                if (forVolume) {
                    mLastSequenceNumberForVolume = seq;
                    mAttributeDeviceMappingForVolume = destMap;
                } else {
                    mLastSequenceNumber = seq;
                    mAttributeDeviceMapping = destMap;
                }
                mapping = destMap;
            }
        }
        return mapping;
    }

    /**
     * Resolves routed devices for the given attributes by matching them against cached attributes.
     */
    @Nullable
    public List<AudioDeviceAttributes> getDevicesForAttributes(@NonNull AudioAttributes attr,
                                                               boolean forVolume) {
        if (DEBUG) {
            Log.d(TAG, "getDevicesForAttributes(" + attr + ", forVolume=" + forVolume + ")");
        }
        try {
            Map<AudioAttributes, List<AudioDeviceAttributes>> mapping =
                    updateAudioAttributeDeviceMapping(forVolume);

            if (mapping == null) {
                return null;
            }

            AudioAttributes bestMatch = null;
            int bestScore = AudioAttributesMatchHelper.NO_MATCH;

            for (AudioAttributes cachedAttr : mapping.keySet()) {
                int score = AudioAttributesMatchHelper.attributesMatchesScore(cachedAttr, attr);
                if (score > bestScore) {
                    bestScore = score;
                    bestMatch = cachedAttr;
                    if (score == AudioAttributesMatchHelper.MATCH_ATTRIBUTES_EQUALS) {
                        break; // Perfect match
                    }
                }
            }

            return bestMatch != null ? mapping.get(bestMatch) : null;
        } catch (Exception e) {
            Log.e(TAG, "Error reading from routing cache", e);
            return null;
        }
    }

    /**
     * Dumps the state of the routing cache.
     */
    public void dump(PrintWriter pw) {
        pw.println("\nAudioRoutingCache:");
        dumpMapping(pw, /*forVolume=*/true);
        if (DEBUG) {
            pw.println("\n");
            dumpMapping(pw, /*forVolume=*/false);
        }
    }

    private void dumpMapping(PrintWriter pw, boolean forVolume) {
        long seq = getSequenceNumber(mBuffer, forVolume);
        long lastSeq = forVolume ? mLastSequenceNumberForVolume : mLastSequenceNumber;
        Map<AudioAttributes, List<AudioDeviceAttributes>> mapping = forVolume
                ? mAttributeDeviceMappingForVolume : mAttributeDeviceMapping;
        String label = forVolume ? "true" : "false";

        pw.println("  native sequenceNumber (forVolume " + label + "): " + seq);
        pw.println("  last pulled sequenceNumber (forVolume " + label + "): " + lastSeq);
        if (mapping != null) {
            pw.println("  local cache size (forVolume " + label + "): " + mapping.size());
            for (Map.Entry<AudioAttributes, List<AudioDeviceAttributes>> entry :
                    mapping.entrySet()) {
                pw.println("  - " + entry.getKey() + " -> " + entry.getValue());
            }
        } else {
            pw.println("  local cache (forVolume " + label + ") is empty");
        }
    }

    // Visible for testing
    protected long getSequenceNumber(ByteBuffer buffer, boolean forVolume) {
        return nativeGetSequenceNumber(buffer, forVolume);
    }

    // Visible for testing
    protected long getAttributeDeviceMapping(ByteBuffer buffer, boolean forVolume,
            Map<AudioAttributes, List<AudioDeviceAttributes>> destMap) {
        return nativeGetAttributeDeviceMapping(buffer, forVolume, destMap);
    }

    private static native long nativeGetSequenceNumber(ByteBuffer buffer, boolean forVolume);

    /**
     * Pulls the routing cache from native shared memory and updates mAttributeDeviceMapping.
     * @return the sequence number on success, or -1 on failure.
     */
    private native long nativeGetAttributeDeviceMapping(ByteBuffer buffer, boolean forVolume,
            Map<AudioAttributes, List<AudioDeviceAttributes>> destMap);
}
