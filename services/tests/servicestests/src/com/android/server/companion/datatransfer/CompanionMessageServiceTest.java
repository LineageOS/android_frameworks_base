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

package com.android.server.companion.datatransfer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.companion.CompanionMessageService;
import android.companion.Flags;
import android.companion.ICompanionMessageService;
import android.content.Intent;
import android.os.IBinder;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class CompanionMessageServiceTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule(
            SetFlagsRule.DefaultInitValueType.DEVICE_DEFAULT);

    @Before
    public void setUp() {
        mSetFlagsRule.enableFlags(Flags.FLAG_MESSAGE_RECEIVER);
    }

    @Test
    public void testOnBind_withWrongAction_returnsNull() {
        TestCompanionMessageService service = new TestCompanionMessageService();
        Intent intent = new Intent("android.companion.WRONG_ACTION");
        IBinder binder = service.onBind(intent);

        assertNull("Should return null for wrong intent", binder);
    }

    @Test
    public void testStub_onMessageReceived_forwardsToService() throws Exception {
        TestCompanionMessageService service = new TestCompanionMessageService();
        Intent intent = new Intent(CompanionMessageService.SERVICE_INTERFACE);
        ICompanionMessageService binder =
                ICompanionMessageService.Stub.asInterface(service.onBind(intent));

        byte[] payload = new byte[] {0x1, 0x2};
        binder.onMessageReceived(123, 9, payload);

        boolean hit = service.latch.await(2, TimeUnit.SECONDS);

        assertTrue("Callback wasn't triggered!", hit);
        assertEquals(123, service.lastAssociationId);
        assertEquals(9, service.lastMessageType);
        assertEquals(payload, service.lastMessage);
    }

    private static class TestCompanionMessageService extends CompanionMessageService {
        CountDownLatch latch = new CountDownLatch(1);
        int lastAssociationId;
        int lastMessageType;
        byte[] lastMessage;

        @Override
        public void onMessageReceived(int associationId, int messageType, byte[] message) {
            this.lastAssociationId = associationId;
            this.lastMessageType = messageType;
            this.lastMessage = message;
            latch.countDown();
        }
    }
}
