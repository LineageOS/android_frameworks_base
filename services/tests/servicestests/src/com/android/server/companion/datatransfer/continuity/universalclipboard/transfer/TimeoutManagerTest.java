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

package com.android.server.companion.datatransfer.continuity.universalclipboard.transfer;

import static com.android.server.testutils.TestUtils.flushLoopers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.TestLooperManager;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockitoAnnotations;

@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class TimeoutManagerTest {
    private TestLooperManager mTestLooperManager;
    private Handler mHandler;
    private TimeoutManager mTimeoutManager;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mTestLooperManager =
                InstrumentationRegistry.getInstrumentation()
                        .acquireLooperManager(Looper.getMainLooper());
        mHandler = new Handler(Looper.getMainLooper());
        mTimeoutManager = new TimeoutManager(mHandler);
    }

    @org.junit.After
    public void tearDown() {
        flushLoopers(mTestLooperManager);
        mTestLooperManager.release();
    }

    @Test
    public void testResetTimer_schedulesTimeout() {
        String transferId = "transfer_id";

        mTimeoutManager.resetTimer(transferId, () -> {});

        Message msg = mTestLooperManager.poll();
        assertNotNull("Message should be scheduled", msg);
        assertEquals(transferId, msg.obj);
        assertNull("Should only be one message", mTestLooperManager.poll());
    }

    @Test
    public void testResetTimer_cancelsExistingTimeout() {
        String transferId = "transfer_id";

        mTimeoutManager.resetTimer(transferId, () -> {});

        // Reset again.
        mTimeoutManager.resetTimer(transferId, () -> {});

        Message msg = mTestLooperManager.poll();
        assertNotNull("Message should be scheduled", msg);
        assertEquals(transferId, msg.obj);
        assertNull("Old message should have been cancelled", mTestLooperManager.poll());
    }

    @Test
    public void testCancelTimer_cancelsTimeout() {
        String transferId = "transfer_id";

        mTimeoutManager.resetTimer(transferId, () -> {});
        mTimeoutManager.cancelTimer(transferId);

        assertNull("Timeout should be cancelled", mTestLooperManager.poll());
    }

    @Test
    public void testTimeoutRunnable_executesAction() {
        String transferId = "transfer_id";
        boolean[] executed = new boolean[1];

        mTimeoutManager.resetTimer(transferId, () -> executed[0] = true);

        Message msg = mTestLooperManager.poll();
        assertNotNull("Message should be scheduled", msg);
        mTestLooperManager.execute(msg);

        assertTrue("Timeout action should have been executed", executed[0]);
    }
}
