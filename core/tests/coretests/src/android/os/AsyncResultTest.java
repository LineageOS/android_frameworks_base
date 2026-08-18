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

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class AsyncResultTest {

    @Test
    public void testConstructor() {
        Object userObj = new Object();
        Object result = "result";
        Throwable exception = new RuntimeException("err");

        AsyncResult ar = new AsyncResult(userObj, result, exception);
        assertSame(userObj, ar.userObj);
        assertSame(result, ar.result);
        assertSame(exception, ar.exception);
    }

    @Test
    public void testForMessage_withResultAndException() {
        Message msg = Message.obtain();
        Object userObj = "userObject";
        msg.obj = userObj;

        Object result = "testResult";
        Throwable exception = new Exception("testEx");

        AsyncResult ar = AsyncResult.forMessage(msg, result, exception);
        assertSame(ar, msg.obj);
        assertSame(userObj, ar.userObj);
        assertSame(result, ar.result);
        assertSame(exception, ar.exception);
        msg.recycle();
    }

    @Test
    public void testForMessage_singleArg() {
        Message msg = Message.obtain();
        Object userObj = "userObjOnly";
        msg.obj = userObj;

        AsyncResult ar = AsyncResult.forMessage(msg);
        assertSame(ar, msg.obj);
        assertSame(userObj, ar.userObj);
        assertNull(ar.result);
        assertNull(ar.exception);
        msg.recycle();
    }
}
