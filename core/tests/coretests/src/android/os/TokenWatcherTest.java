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

package android.os;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class TokenWatcherTest {

    private static class TestTokenWatcher extends TokenWatcher {
        int mAcquiredCount = 0;
        int mReleasedCount = 0;
        CountDownLatch mAcquiredLatch;
        CountDownLatch mReleasedLatch;

        TestTokenWatcher(Handler h, String tag) {
            super(h, tag);
        }

        @Override
        public void acquired() {
            mAcquiredCount++;
            if (mAcquiredLatch != null) {
                mAcquiredLatch.countDown();
            }
        }

        @Override
        public void released() {
            mReleasedCount++;
            if (mReleasedLatch != null) {
                mReleasedLatch.countDown();
            }
        }
    }

    @Test
    public void testAcquireAndRelease() throws Exception {
        Looper looper = Looper.getMainLooper();
        Handler handler = new Handler(looper);
        TestTokenWatcher watcher = new TestTokenWatcher(handler, "testTag");

        assertFalse(watcher.isAcquired());

        IBinder token1 = new Binder();
        IBinder token2 = new Binder();

        watcher.mAcquiredLatch = new CountDownLatch(1);
        watcher.acquire(token1, "tag1");
        assertTrue(watcher.isAcquired());
        assertTrue("Timed out waiting for acquired()",
                watcher.mAcquiredLatch.await(5, TimeUnit.SECONDS));
        assertEquals(1, watcher.mAcquiredCount);

        // Second token doesn't change isAcquired state (already acquired)
        watcher.acquire(token2, "tag2");
        assertTrue(watcher.isAcquired());
        assertEquals(1, watcher.mAcquiredCount);

        watcher.release(token1);
        assertTrue(watcher.isAcquired());
        assertEquals(0, watcher.mReleasedCount);

        watcher.mReleasedLatch = new CountDownLatch(1);
        watcher.release(token2);
        assertFalse(watcher.isAcquired());
        assertTrue("Timed out waiting for released()",
                watcher.mReleasedLatch.await(5, TimeUnit.SECONDS));
        assertEquals(1, watcher.mReleasedCount);
    }

    @Test
    public void testDump() {
        Looper looper = Looper.getMainLooper();
        Handler handler = new Handler(looper);
        TestTokenWatcher watcher = new TestTokenWatcher(handler, "testTag");

        IBinder token = new Binder();
        watcher.acquire(token, "myToken");

        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        watcher.dump(pw);
        pw.flush();

        assertTrue(sw.toString().contains("myToken"));
    }
}
