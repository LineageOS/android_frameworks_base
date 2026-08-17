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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class RegistrantListTest {

    private static class TestHandler extends Handler {
        final List<Message> mHandled = new ArrayList<>();
        final CountDownLatch mLatch;

        TestHandler(Looper looper, CountDownLatch latch) {
            super(looper);
            mLatch = latch;
        }

        @Override
        public void handleMessage(Message msg) {
            Message copy = Message.obtain();
            copy.copyFrom(msg);
            mHandled.add(copy);
            if (mLatch != null) {
                mLatch.countDown();
            }
        }
    }

    @Test
    public void testAddAndRemove() {
        Looper looper = Looper.getMainLooper();
        Handler h1 = new Handler(looper);
        Handler h2 = new Handler(looper);

        RegistrantList list = new RegistrantList();
        assertEquals(0, list.size());

        list.add(h1, 1, "obj1");
        list.add(h2, 2, "obj2");
        assertEquals(2, list.size());

        assertNotNull(list.get(0));
        assertNotNull(list.get(1));

        list.remove(h1);
        assertEquals(1, list.size());

        list.removeAll();
        assertEquals(0, list.size());
    }

    @Test
    public void testAddUnique() {
        Looper looper = Looper.getMainLooper();
        Handler h1 = new Handler(looper);

        RegistrantList list = new RegistrantList();
        list.addUnique(h1, 1, "first");
        assertEquals(1, list.size());

        list.addUnique(h1, 2, "second");
        assertEquals(1, list.size());
    }

    @Test
    public void testNotifyResult() throws Exception {
        CountDownLatch latch = new CountDownLatch(2);
        TestHandler h1 = new TestHandler(Looper.getMainLooper(), latch);
        TestHandler h2 = new TestHandler(Looper.getMainLooper(), latch);

        RegistrantList list = new RegistrantList();
        list.add(h1, 42, "data1");
        list.add(h2, 43, "data2");

        list.notifyResult("payload");

        assertTrue("Timed out waiting for messages", latch.await(5, TimeUnit.SECONDS));
        assertEquals(1, h1.mHandled.size());
        assertEquals(1, h2.mHandled.size());

        Message msg1 = h1.mHandled.get(0);
        assertEquals(42, msg1.what);
        assertTrue(msg1.obj instanceof AsyncResult);
        AsyncResult ar1 = (AsyncResult) msg1.obj;
        assertSame("data1", ar1.userObj);
        assertEquals("payload", ar1.result);
        assertNull(ar1.exception);

        Message msg2 = h2.mHandled.get(0);
        assertEquals(43, msg2.what);
        assertTrue(msg2.obj instanceof AsyncResult);
        AsyncResult ar2 = (AsyncResult) msg2.obj;
        assertSame("data2", ar2.userObj);
        assertEquals("payload", ar2.result);
        assertNull(ar2.exception);
    }
}
