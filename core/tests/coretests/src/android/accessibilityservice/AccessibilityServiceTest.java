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

package android.accessibilityservice;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.os.IBinder;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;

/**
 * Tests for the AccessibilityService
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AccessibilityServiceTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private AccessibilityService mService;
    private WindowManager mMockWindowManager;

    public static class TestAccessibilityService extends AccessibilityService {
        @Override
        public void attachBaseContext(Context base) {
            super.attachBaseContext(base);
        }
        @Override
        public void onAccessibilityEvent(AccessibilityEvent event) {}
        @Override
        public void onInterrupt() {}
    }

    /**
     * Sets up the test environment.
     */
    @Before
    public void setUp() {
        TestAccessibilityService service = new TestAccessibilityService();
        mService = service;
        Context context = spy(ApplicationProvider.getApplicationContext());
        mMockWindowManager = mock(WindowManager.class);
        when(context.getSystemService(Context.WINDOW_SERVICE)).thenReturn(mMockWindowManager);

        service.attachBaseContext(context);
    }

    private void setWindowToken(IBinder token) throws Exception {
        Field field = AccessibilityService.class.getDeclaredField("mWindowToken");
        field.setAccessible(true);
        field.set(mService, token);
    }

    @Test
    @EnableFlags(android.view.accessibility.Flags.FLAG_FIX_BAD_TOKEN_EXCEPTION_ON_TEARDOWN)
    public void getSystemService_proxyIgnoresAddViewDuringTeardown() throws Exception {
        WindowManager wm = mService.getSystemService(WindowManager.class);

        // Simulate tearing down
        setWindowToken(null);

        View mockView = mock(View.class);
        ViewGroup.LayoutParams mockParams = mock(ViewGroup.LayoutParams.class);

        wm.addView(mockView, mockParams);
        wm.updateViewLayout(mockView, mockParams);

        // Verify that the delegate WindowManager is NOT called because we skipped it
        verify(mMockWindowManager, never()).addView(any(), any());
        verify(mMockWindowManager, never()).updateViewLayout(any(), any());
    }

    @Test
    @EnableFlags(android.view.accessibility.Flags.FLAG_FIX_BAD_TOKEN_EXCEPTION_ON_TEARDOWN)
    public void getSystemService_proxyCallsDelegateWhenNotTearingDown() throws Exception {
        WindowManager wm = mService.getSystemService(WindowManager.class);

        // Simulate active service
        setWindowToken(mock(IBinder.class));

        View mockView = mock(View.class);
        ViewGroup.LayoutParams mockParams = mock(ViewGroup.LayoutParams.class);

        wm.addView(mockView, mockParams);
        wm.updateViewLayout(mockView, mockParams);

        // Verify that the delegate WindowManager IS called
        verify(mMockWindowManager).addView(mockView, mockParams);
        verify(mMockWindowManager).updateViewLayout(mockView, mockParams);
    }
}
