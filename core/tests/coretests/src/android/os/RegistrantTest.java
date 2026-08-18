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
public class RegistrantTest {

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
    public void testRegistrantLifecycle() {
        Looper looper = Looper.getMainLooper();
        TestHandler handler = new TestHandler(looper, null);

        Object userObj = "cookie";
        Registrant registrant = new Registrant(handler, 100, userObj);

        assertSame(handler, registrant.getHandler());

        Message msg = registrant.messageForRegistrant();
        assertNotNull(msg);
        assertEquals(100, msg.what);
        assertSame(userObj, msg.obj);

        registrant.clear();
        assertNull(registrant.getHandler());
        assertNull(registrant.messageForRegistrant());
    }

    @Test
    public void testNotifyResult() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        TestHandler handler = new TestHandler(Looper.getMainLooper(), latch);

        Object userObj = "cookie";
        Registrant registrant = new Registrant(handler, 200, userObj);

        registrant.notifyResult("resultPayload");

        assertTrue("Timed out waiting for message", latch.await(5, TimeUnit.SECONDS));
        assertEquals(1, handler.mHandled.size());
        Message msg = handler.mHandled.get(0);
        assertEquals(200, msg.what);
        assertTrue(msg.obj instanceof AsyncResult);
        AsyncResult ar = (AsyncResult) msg.obj;
        assertSame(userObj, ar.userObj);
        assertEquals("resultPayload", ar.result);
        assertNull(ar.exception);
    }

    @Test
    public void testNotifyException() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        TestHandler handler = new TestHandler(Looper.getMainLooper(), latch);

        Object userObj = "cookie";
        Registrant registrant = new Registrant(handler, 201, userObj);
        Exception testEx = new Exception("test failure");

        registrant.notifyException(testEx);

        assertTrue("Timed out waiting for message", latch.await(5, TimeUnit.SECONDS));
        assertEquals(1, handler.mHandled.size());
        Message msg = handler.mHandled.get(0);
        assertEquals(201, msg.what);
        assertTrue(msg.obj instanceof AsyncResult);
        AsyncResult ar = (AsyncResult) msg.obj;
        assertSame(userObj, ar.userObj);
        assertNull(ar.result);
        assertSame(testEx, ar.exception);
    }
}
