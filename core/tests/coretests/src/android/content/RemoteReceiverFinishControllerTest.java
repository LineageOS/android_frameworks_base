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

package android.content;

import static com.google.common.truth.Truth.assertWithMessage;

import android.app.IActivityManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class RemoteReceiverFinishControllerTest {

    @Test
    public void testFinishReceiver_unregistered() {
        final AtomicBoolean sendFinishedInvoked = new AtomicBoolean(false);

        BroadcastReceiver.PendingResult result = new BroadcastReceiver.PendingResult(
                /* resultCode= */ 0,
                /* resultData= */ null,
                /* resultExtras= */ null,
                BroadcastReceiver.PendingResult.TYPE_UNREGISTERED,
                /* ordered= */ false,
                /* sticky= */ false,
                /* token= */ null,
                /* userId= */ 0,
                /* flags= */ 0) {
            @Override
            public void sendFinished(IActivityManager am) {
                sendFinishedInvoked.set(true);
            }
        };

        RemoteReceiverFinishController.getInstance().finishReceiver(result);

        assertWithMessage("sendFinished was not called")
                .that(sendFinishedInvoked.get())
                .isTrue();
    }
}
