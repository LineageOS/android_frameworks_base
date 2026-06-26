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

package android.service.personalcontext.ui;

import static com.google.common.truth.Truth.assertThat;

import android.content.ComponentName;
import android.content.Intent;
import android.os.IBinder;
import android.service.personalcontext.PersonalContextManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link UserInterfaceService}.
 */
@RunWith(AndroidJUnit4.class)
public class UserInterfaceServiceTest {
    private TestUserInterfaceService mService;
    private IUserInterface mBinder;

    @Before
    public void setUp() {
        mService = new TestUserInterfaceService();
        Intent intent = new Intent(UserInterfaceService.SERVICE_INTERFACE);
        IBinder binder = mService.onBind(intent);
        assertThat(binder).isNotNull();
        mBinder = IUserInterface.Stub.asInterface(binder);
    }

    @Test
    public void testOnBind_invalidIntent() {
        Intent intent = new Intent("invalid_action");
        IBinder binder = mService.onBind(intent);
        assertThat(binder).isNull();
    }

    @Test
    public void testShowUnderstanderRegistrationConsent() throws Exception {
        ComponentName componentName = new ComponentName("test.pkg", "TestService");

        mBinder.showUnderstanderRegistrationConsent(componentName, 2);

        assertThat(mService.mCalledComponent).isEqualTo(componentName);
        assertThat(mService.mCalledType).isEqualTo(2);
    }

    private static class TestUserInterfaceService extends UserInterfaceService {
        ComponentName mCalledComponent;
        int mCalledType;

        @Override
        public void onShowUnderstanderRegistrationConsent(ComponentName componentName,
                @PersonalContextManager.UnderstanderType int type) {
            mCalledComponent = componentName;
            mCalledType = type;
        }
    }
}
