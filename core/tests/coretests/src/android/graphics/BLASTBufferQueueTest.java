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

import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.gui.ITransactionHangCallback;
import android.view.Surface;
import android.view.SurfaceControl;
import androidx.test.filters.SmallTest;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class BLASTBufferQueueTest {
    static {
        System.loadLibrary("blastBufferQueueTest_jni");
    }

    private static native void nativeTriggerTransactionHangCallback(long ptr, String reason);

    @Test
    public void testTransactionHangCallbackEndToEnd() throws InterruptedException {
        BLASTBufferQueue bbq = new BLASTBufferQueue("TestHang", false);
        SurfaceControl sc = new SurfaceControl.Builder().setName("TestBLASTHang").build();
        bbq.update(sc, 100, 100, PixelFormat.RGBA_8888);

        CountDownLatch latch = new CountDownLatch(1);
        final String[] receivedReason = new String[1];

        ITransactionHangCallback callback = new ITransactionHangCallback.Stub() {
            @Override
            public void onTransactionHang(String reason) {
                receivedReason[0] = reason;
                latch.countDown();
            }
        };
        bbq.setTransactionHangCallback(callback);

        nativeTriggerTransactionHangCallback(bbq.mNativeObject, "Test hang reason");

        assertTrue("Transaction hang callback not invoked", latch.await(1, TimeUnit.SECONDS));
        assertEquals("Test hang reason", receivedReason[0]);

        sc.release();
        bbq.destroy();
    }
}
