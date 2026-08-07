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

package com.android.server.usb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.hardware.usb.UsbAccessory;
import android.hardware.usb.UsbDevice;
import android.os.Bundle;
import android.os.UserHandle;
import android.view.Display;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.LocalServices;
import com.android.server.wm.WindowManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class UsbHandlerManagerTest {

    @Mock private WindowManagerInternal mMockWindowManagerInternal;
    @Mock private Context mContext;
    @Mock private Resources mResources;
    @Mock private UsbAccessory mMockAccessory;
    @Mock private UsbDevice mMockDevice;

    private UsbHandlerManager mUsbHandlerManager;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        LocalServices.removeServiceForTest(WindowManagerInternal.class);
        LocalServices.addService(WindowManagerInternal.class, mMockWindowManagerInternal);

        when(mContext.getResources()).thenReturn(mResources);
        when(mResources.getString(com.android.internal.R.string.config_usbAccessoryUriActivity))
                .thenReturn("com.android.systemui/.usb.UsbAccessoryUriActivity");
        when(mResources.getString(com.android.internal.R.string.config_usbConfirmActivity))
                .thenReturn("com.android.systemui/.usb.UsbConfirmActivity");
        when(mResources.getString(com.android.internal.R.string.config_usbResolverActivity))
                .thenReturn("com.android.systemui/.usb.UsbResolverActivity");

        mUsbHandlerManager = new UsbHandlerManager(mContext);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(WindowManagerInternal.class);
    }

    @Test
    public void testShowUsbAccessoryUriActivity() {
        when(mMockAccessory.getUri()).thenReturn("http://example.com");
        UserHandle user = UserHandle.of(10);

        mUsbHandlerManager.showUsbAccessoryUriActivity(mMockAccessory, user);

        verify(mContext).startActivityAsUser(any(Intent.class), any(), eq(user));
    }

    @Test
    public void testConfirmUsbHandler() {
        ResolveInfo rInfo = new ResolveInfo();
        rInfo.activityInfo = new ActivityInfo();
        rInfo.activityInfo.applicationInfo = new ApplicationInfo();
        rInfo.activityInfo.applicationInfo.uid = 10000;

        mUsbHandlerManager.confirmUsbHandler(rInfo, mMockDevice, null);

        verify(mContext).startActivityAsUser(any(Intent.class), any(), any(UserHandle.class));
    }

    @Test
    public void testSelectUsbHandler() {
        UserHandle user = UserHandle.of(10);
        Intent intent = new Intent();
        ArrayList<ResolveInfo> matches = new ArrayList<>();

        mUsbHandlerManager.selectUsbHandler(matches, user, intent);

        verify(mContext).startActivityAsUser(any(Intent.class), any(), eq(user));
    }

    @Test
    public void testGetFocusedDisplayActivityOptionsBundle_validDisplay() {
        when(mMockWindowManagerInternal.getTopFocusedDisplayId()).thenReturn(2);

        Bundle options = UsbHandlerManager.getFocusedDisplayActivityOptionsBundle();

        assertNotNull(options);
        ActivityOptions activityOptions = ActivityOptions.fromBundle(options);
        assertEquals(2, activityOptions.getLaunchDisplayId());
    }

    @Test
    public void testGetFocusedDisplayActivityOptionsBundle_invalidDisplay() {
        when(mMockWindowManagerInternal.getTopFocusedDisplayId())
                .thenReturn(Display.INVALID_DISPLAY);

        Bundle options = UsbHandlerManager.getFocusedDisplayActivityOptionsBundle();

        assertNull(options);
    }
}
