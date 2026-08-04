/*
 * Copyright (C) 2025 The Android Open Source Project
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

package android.aiseal.tests.odim;

import android.aiseal.AiSealManager;
import android.aiseal.DonateMemoryBufferRequest;
import android.aiseal.DonatedMemoryBuffer;
import android.app.Service;
import android.content.Intent;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.text.format.DateUtils;
import android.util.Log;
import androidx.annotation.GuardedBy;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;

public class AiSealOdimTestService extends Service {
    static {
        System.loadLibrary("test_aiseal_odim_jni");
    }

    private static native boolean writeHardwareBuffer(HardwareBuffer buffer, ByteBuffer data);

    private static native ParcelFileDescriptor extractHardwareBufferFd(HardwareBuffer buffer);

    private static final String TAG = AiSealOdimTestService.class.getSimpleName();
    private final AiSealOdimTestServiceImpl mService = new AiSealOdimTestServiceImpl();

    @Override
    public void onCreate() {
        super.onCreate();
        mService.onCreate();
    }

    @Override
    public void onDestroy() {
        mService.onDestroy();
        super.onDestroy();
    }

    public class AiSealOdimTestServiceImpl extends IAiSealOdimTestService.Stub {
        private final HandlerThread mHandlerThread =
                new HandlerThread("AiSealOdimTestServiceThread");
        private Handler mHandler;

        // Synchronizes AiSeal service connection.
        private static final Object sLock = new Object();

        @GuardedBy("sLock")
        private IAiSealOdimPayloadService mGuestService;

        public void onCreate() {
            mHandlerThread.start();
            mHandler = new Handler(mHandlerThread.getLooper());
            mHandler.post(
                    () -> {
                        connectGuestService();
                    });
        }

        public void onDestroy() {
            mHandlerThread.quitSafely();
        }

        private void connectGuestService() {
            synchronized (sLock) {
                connectGuestServiceLocked();
            }
        }

        @GuardedBy("sLock")
        private void connectGuestServiceLocked() {
            // Reset the service to null if we are currently connected to it.
            mGuestService = null;
            sLock.notifyAll();

            IBinder binder = null;
            try {
                AiSealManager mAiSeal =
                        getApplicationContext().getSystemService(AiSealManager.class);
                binder = mAiSeal.connectService(IAiSealOdimPayloadService.SERVICE_NAME);
                binder.linkToDeath(
                        () -> {
                            Log.w(TAG, "Guest service died");
                            connectGuestService();
                        },
                        0);
            } catch (Exception e) {
                Log.e(TAG, "Failed to connect to guest service", e);
            }
            if (binder != null) {
                mGuestService = IAiSealOdimPayloadService.Stub.asInterface(binder);
                sLock.notifyAll();
            } else {
                Log.i(TAG, "Guest service not yet available; trying again");
                mHandler.postDelayed(
                        () -> {
                            connectGuestService();
                        },
                        DateUtils.SECOND_IN_MILLIS);
            }
        }

        private IAiSealOdimPayloadService waitForGuestService() throws InterruptedException {
            synchronized (sLock) {
                while (mGuestService == null) {
                    Log.i(TAG, "Waiting for guest service...");
                    sLock.wait();
                }
                return mGuestService;
            }
        }

        @Override
        public String joinStringsWithSpace(String a, String b) {
            Log.d(TAG, "joinStringsWithSpace()");
            try {
                var guest = waitForGuestService();
                return guest.joinStringsWithSpace(a, b);
            } catch (Exception e) {
                Log.e(TAG, "Failed to call guest service", e);
                throw new IllegalStateException("Failed to call guest service", e);
            }
        }

        @Override
        public void exit(int status) {
            Log.d(TAG, "exit()");
            try {
                var guest = waitForGuestService();
                guest.exit(status);
                synchronized (sLock) {
                    while (mGuestService != null) {
                        Log.i(TAG, "Waiting for guest service to stop...");
                        sLock.wait();
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to stop guest service", e);
                throw new IllegalStateException("Failed to stop guest service", e);
            }
        }

        @Override
        public void donateAndTestMemory() {
            Log.d(TAG, "donateAndTestMemory()");
            try {
                int sharedMemorySize = 4096;
                HardwareBuffer buffer =
                        HardwareBuffer.create(
                                /* width= */ sharedMemorySize,
                                /* height= */ 1,
                                /* format= */ HardwareBuffer.BLOB,
                                /* layers= */ 1,
                                /* usage= */ HardwareBuffer.USAGE_CPU_WRITE_RARELY
                                        | HardwareBuffer.USAGE_CPU_WRITE_OFTEN
                                        | HardwareBuffer.USAGE_CPU_READ_OFTEN
                                        | HardwareBuffer.USAGE_GPU_DATA_BUFFER);
                long testDataPattern = 0x0021_6B4F_206C_6C41L;
                ByteBuffer bytes = ByteBuffer.allocateDirect(sharedMemorySize);
                LongBuffer longs = bytes.asLongBuffer();
                while (longs.hasRemaining()) {
                    longs.put(testDataPattern);
                }
                writeHardwareBuffer(buffer, bytes);
                try (ParcelFileDescriptor pfd = extractHardwareBufferFd(buffer)) {
                    if (pfd == null) {
                        throw new IllegalStateException(
                                "Failed to extract ParcelFileDescriptor from HardwareBuffer");
                    }
                    AiSealManager mAiSeal =
                            getApplicationContext().getSystemService(AiSealManager.class);
                    DonateMemoryBufferRequest request =
                            new DonateMemoryBufferRequest.Builder("test_key")
                                    .setBufferFileDescriptor(pfd)
                                    .build();
                    DonatedMemoryBuffer donatedMemory = mAiSeal.donateMemoryBuffer(request);
                    String key = donatedMemory.getKey();
                    Log.d(TAG, "Memory donated, key: " + key);
                    var guest = waitForGuestService();
                    guest.testMemory(key, sharedMemorySize, testDataPattern);
                    mAiSeal.relinquishMemoryBuffer(donatedMemory);
                }
                // TODO: test that memory is not accessible anymore from guest
            } catch (Exception e) {
                Log.e(TAG, "Failed to donate and test memory", e);
                throw new IllegalStateException("Failed to donate and test memory", e);
            }
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        Log.d(TAG, "onBind()");
        return mService;
    }
}
