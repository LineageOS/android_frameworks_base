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

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.TimeoutException;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class SynchronousResultReceiverTest {

    @Test
    public void testGetName() {
        SynchronousResultReceiver receiver1 = new SynchronousResultReceiver("myReceiver");
        assertEquals("myReceiver", receiver1.getName());

        SynchronousResultReceiver receiver2 = new SynchronousResultReceiver();
        assertNull(receiver2.getName());
    }

    @Test
    public void testSendAndAwaitResult() throws TimeoutException {
        SynchronousResultReceiver receiver = new SynchronousResultReceiver("test");
        Bundle bundle = new Bundle();
        bundle.putString("result_key", "result_val");

        receiver.send(42, bundle);

        SynchronousResultReceiver.Result result = receiver.awaitResult(1000);
        assertNotNull(result);
        assertEquals(42, result.resultCode);
        assertNotNull(result.bundle);
        assertEquals("result_val", result.bundle.getString("result_key"));
    }
}
