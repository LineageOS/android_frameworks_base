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

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.Mockito.doAnswer;

import android.content.Context;
import android.util.Log;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class UserManagerTest {

    private static final String TAG = UserManagerTest.class.getSimpleName();

    @Rule
    public final MockitoRule mocks = MockitoJUnit.rule();

    private final Context mContext = getInstrumentation().getTargetContext();

    @Mock
    private IUserManager mMockService;

    private UserManager mUserManager;

    @Before
    public void setFixtures() {
        mUserManager = new UserManager(mContext, mMockService);
    }

    @Test
    public void testLogContextIssue_calledOnBgThread() throws Exception {
        String caller = "Stevie Wonder";
        AtomicBoolean calledFromBgThread = new AtomicBoolean(false);
        CountDownLatch latch = new CountDownLatch(1);
        doAnswer(invocation -> {
            boolean isMain = Looper.getMainLooper().isCurrentThread();
            Log.d(TAG, "Called from " + Thread.currentThread().getName() + "; isMain=" + isMain);
            calledFromBgThread.set(!isMain);
            latch.countDown();
            return null;
        }).when(mMockService).logUserlessContextCallFromSystemProcess(mContext.getPackageName(),
                caller);

        getInstrumentation()
                .runOnMainSync(() -> mUserManager.logUserlessContextCallFromSystemProcess(caller));

        assertWithMessage("service called ")
                .that(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertWithMessage("called from background thread")
                .that(calledFromBgThread.get()).isTrue();
    }
}
