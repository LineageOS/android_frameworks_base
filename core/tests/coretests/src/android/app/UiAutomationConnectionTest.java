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

package android.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.accessibilityservice.IAccessibilityServiceClient;
import android.os.IBinder;
import android.permission.IPermissionManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.IWindowManager;
import android.view.accessibility.Flags;
import android.view.accessibility.IAccessibilityManager;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import java.lang.reflect.Field;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(MockitoJUnitRunner.class)
public final class UiAutomationConnectionTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private UiAutomationConnection mUiAutomationConnection;

    @Mock
    private IAccessibilityServiceClient mMockClient;
    @Mock
    private IBinder mMockClientBinder;
    @Mock
    private IWindowManager mMockWindowManager;
    @Mock
    private IAccessibilityManager mMockAccessibilityManager;
    @Mock
    private IPermissionManager mMockPermissionManager;
    @Mock
    private IActivityManager mMockActivityManager;

    @Before
    public void setUp() throws Exception {
        mUiAutomationConnection = new UiAutomationConnection();

        when(mMockClient.asBinder()).thenReturn(mMockClientBinder);

        // Use reflection to inject mocks
        setFinalField(mUiAutomationConnection, "mWindowManager", mMockWindowManager);
        setFinalField(mUiAutomationConnection, "mAccessibilityManager", mMockAccessibilityManager);
        setFinalField(mUiAutomationConnection, "mPermissionManager", mMockPermissionManager);
        setFinalField(mUiAutomationConnection, "mActivityManager", mMockActivityManager);
    }

    private void setFinalField(Object obj, String fieldName, Object value) throws Exception {
        Field field = obj.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(obj, value);
    }

    @Test
    @EnableFlags(Flags.FLAG_CLEANUP_UI_AUTOMATION_PERMISSIONS)
    public void testDeathRecipientCleanup() throws Exception {
        // Connect first
        mUiAutomationConnection.connect(mMockClient, 0);

        // Verify that linkToDeath was called
        verify(mMockClientBinder).linkToDeath(any(IBinder.DeathRecipient.class), eq(0));

        // Get the death recipient instance
        Field deathRecipientField =
                UiAutomationConnection.class.getDeclaredField("mDeathRecipient");
        deathRecipientField.setAccessible(true);
        IBinder.DeathRecipient deathRecipient =
                (IBinder.DeathRecipient) deathRecipientField.get(mUiAutomationConnection);

        assertNotNull("DeathRecipient should not be null after connect", deathRecipient);

        // Trigger death
        deathRecipient.binderDied();

        // Verify cleanup
        verify(mMockActivityManager).stopDelegateShellPermissionIdentity(anyInt());
        // Note: clearAllOverridePermissionStates is not verified here because it depends on the
        // calling UID being ROOT, which is hard to mock in a unit test without PowerMock.
        verify(mMockAccessibilityManager).unregisterUiTestAutomationService(mMockClient);

        // Verify state reset
        Field owningUidField = UiAutomationConnection.class.getDeclaredField("mOwningUid");
        owningUidField.setAccessible(true);
        int owningUid = (int) owningUidField.get(mUiAutomationConnection);
        assertEquals("Owning UID should be reset to -1", -1, owningUid);

        assertNull("DeathRecipient should be null after death",
                deathRecipientField.get(mUiAutomationConnection));
    }
}
