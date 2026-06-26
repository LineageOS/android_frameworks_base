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

package com.android.server.clipboard;

import static android.content.Context.DEVICE_ID_DEFAULT;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManagerInternal;
import android.app.AppOpsManager;
import android.app.IUriGrantsManager;
import android.app.dataleakprevention.flags.Flags;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.IClipboard;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.UserInfo;
import android.net.Uri;
import android.os.Handler;
import android.os.IUserManager;
import android.os.UserHandle;
import android.platform.test.flag.junit.SetFlagsRule;

import com.android.internal.util.test.LocalServiceKeeperRule;
import com.android.server.LocalServices;
import com.android.server.dataleakprevention.DataLeakPreventionManagerInternal;
import com.android.server.uri.UriGrantsManagerInternal;
import com.android.server.wm.WindowManagerInternal;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Arrays;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ClipboardServiceTest {

    private ClipboardService mService;
    private IClipboard mBinder;
    private static final int TEST_UID = 10101;
    private static final String TEST_PACKAGE = "com.android.server.clipboard.test";
    private static final int USER_ID = 0;
    private static final int SECONDARY_USER_ID = 10;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final LocalServiceKeeperRule mLocalServiceKeeperRule = new LocalServiceKeeperRule();

    @Mock private Context mContext;
    @Mock private PackageManager mPm;
    @Mock private DataLeakPreventionManagerInternal mDlpmInternal;
    @Mock private ActivityManagerInternal mAmInternal;
    @Mock private WindowManagerInternal mWm;
    @Mock private PackageManagerInternal mPmInternal;
    @Mock private AppOpsManager mAppOps;
    @Mock private IUserManager mUm;
    @Mock private UriGrantsManagerInternal mUgmInternal;
    @Mock private IUriGrantsManager mUgm;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        mLocalServiceKeeperRule.overrideLocalService(UriGrantsManagerInternal.class, mUgmInternal);
        mLocalServiceKeeperRule.overrideLocalService(
                DataLeakPreventionManagerInternal.class, mDlpmInternal);
        mLocalServiceKeeperRule.overrideLocalService(ActivityManagerInternal.class, mAmInternal);
        mLocalServiceKeeperRule.overrideLocalService(WindowManagerInternal.class, mWm);
        mLocalServiceKeeperRule.overrideLocalService(PackageManagerInternal.class, mPmInternal);

        when(mContext.getPackageManager()).thenReturn(mPm);
        when(mContext.getPackageName()).thenReturn(TEST_PACKAGE);
        when(mContext.getSystemService(Context.APP_OPS_SERVICE)).thenReturn(mAppOps);
        when(mContext.getContentResolver()).thenReturn(mock(ContentResolver.class));
        when(mContext.getMainExecutor()).thenReturn(Runnable::run);

        when(mUm.isUserRunning(anyInt())).thenReturn(true);
        when(mUm.getProfiles(anyInt(), anyBoolean())).thenReturn(Arrays.asList(
                new UserInfo(USER_ID, "user0", 0)));
        when(mAmInternal.handleIncomingUser(anyInt(), anyInt(), anyInt(), anyBoolean(), anyInt(),
                anyString(), anyString())).thenReturn(USER_ID);
        when(mAppOps.noteOp(anyInt(), anyInt(), anyString(), any(), any()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);
        when(mDlpmInternal.isDataTransferDataLeakPreventionEnabled(USER_ID)).thenReturn(true);
        when(mPmInternal.isSameApp(anyString(), anyLong(), anyInt(), anyInt()))
                .thenReturn(true);

        // Instantiate service.
        mService = new ClipboardService(mContext);

        // Use reflection to inject dependencies and avoid static mocking of ServiceManager.
        setInternalField(mService, "mUm", mUm);
        setInternalField(mService, "mUgm", mUgm);

        // Disable text classification to avoid mocking final class TextClassificationManager.
        setInternalField(mService, "mMaxClassificationLength", 0);

        // Instantiate the private ClipboardImpl via reflection to test the binder interface.
        Class<?> clipboardImplClass = Class.forName(
                "com.android.server.clipboard.ClipboardService$ClipboardImpl");
        Constructor<?> constructor = clipboardImplClass.getDeclaredConstructor(
                ClipboardService.class);
        constructor.setAccessible(true);
        mBinder = (IClipboard) constructor.newInstance(mService);

        LocalServices.removeServiceForTest(ClipboardManagerInternal.class);
    }

    private void setInternalField(Object obj, String fieldName, Object value) throws Exception {
        Field field = ClipboardService.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(obj, value);
    }

    @Test
    public void testNotifyUserAuthorizedClipAccess_suppressesNotification() {
        mService.notifyUserAuthorizedClipAccessInternal(TEST_UID);
        assertTrue(mService.shouldSuppressAccessNotificationForUid(TEST_UID));
    }

    @Test
    public void testNotAuthorized_doesNotSuppress() {
        assertFalse(mService.shouldSuppressAccessNotificationForUid(TEST_UID));
    }

    @Test
    public void testSetPrimaryClip_dlpManaged_checkRequired() throws Exception {
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION);
        when(mDlpmInternal.isCheckOnClipboardReadRequired(anyInt(), anyString())).thenReturn(true);

        // Clip data > 256 bytes
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) sb.append("a");
        ClipData clip = ClipData.newPlainText("label", sb.toString());

        mBinder.setPrimaryClip(clip, TEST_PACKAGE, null, USER_ID, DEVICE_ID_DEFAULT);

        assertTrue(mService.isCheckOnReadRequired(USER_ID));
        verify(mDlpmInternal).isDataTransferDataLeakPreventionEnabled(USER_ID);
        verify(mDlpmInternal).isCheckOnClipboardReadRequired(anyInt(), anyString());
    }

    @Test
    public void testSetPrimaryClip_smallData_checkNotRequired() throws Exception {
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION);
        when(mDlpmInternal.isCheckOnClipboardReadRequired(anyInt(), anyString())).thenReturn(true);

        ClipData clip = ClipData.newPlainText("label", "small data");

        mBinder.setPrimaryClip(clip, TEST_PACKAGE, null, USER_ID, DEVICE_ID_DEFAULT);

        assertFalse(mService.isCheckOnReadRequired(USER_ID));
        verify(mDlpmInternal).isDataTransferDataLeakPreventionEnabled(USER_ID);
        verify(mDlpmInternal, never()).isCheckOnClipboardReadRequired(anyInt(), anyString());
    }

    @Test
    public void testSetPrimaryClip_uriData_checkRequired() throws Exception {
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION);
        when(mDlpmInternal.isCheckOnClipboardReadRequired(anyInt(), anyString())).thenReturn(true);

        ClipData clip = ClipData.newRawUri("label", Uri.parse("content://media/external/images/1"));

        mBinder.setPrimaryClip(clip, TEST_PACKAGE, null, USER_ID, DEVICE_ID_DEFAULT);

        assertTrue(mService.isCheckOnReadRequired(USER_ID));
        verify(mDlpmInternal).isDataTransferDataLeakPreventionEnabled(USER_ID);
        verify(mDlpmInternal).isCheckOnClipboardReadRequired(anyInt(), anyString());
    }

    @Test
    public void testGetPrimaryClip_dlpCheckRequired_disallowed_returnsNull() throws Exception {
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION);
        when(mDlpmInternal.isCheckOnClipboardReadRequired(anyInt(), anyString())).thenReturn(true);
        when(mDlpmInternal.checkClipboardRead(anyString(), anyInt(), anyString()))
                .thenReturn(false);

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) sb.append("a");
        ClipData clip = ClipData.newPlainText("label", sb.toString());

        mBinder.setPrimaryClip(clip, TEST_PACKAGE, null, USER_ID, DEVICE_ID_DEFAULT);
        assertTrue(mService.isCheckOnReadRequired(USER_ID));

        when(mWm.isUidFocused(anyInt())).thenReturn(true);
        ClipData result = mBinder.getPrimaryClip(TEST_PACKAGE, null, USER_ID, DEVICE_ID_DEFAULT);

        assertNull(result);
        assertTrue(mService.isCheckOnReadRequired(USER_ID));
        verify(mDlpmInternal).isDataTransferDataLeakPreventionEnabled(USER_ID);
        verify(mDlpmInternal).isCheckOnClipboardReadRequired(anyInt(), anyString());
        verify(mDlpmInternal).checkClipboardRead(anyString(), anyInt(), anyString());
    }

    @Test
    public void testGetPrimaryClipDescription_dlpCheckRequired_disallowed_returnsNull()
            throws Exception {
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION);
        when(mDlpmInternal.isCheckOnClipboardReadRequired(anyInt(), anyString())).thenReturn(true);
        when(mDlpmInternal.checkClipboardRead(anyString(), anyInt(), anyString()))
                .thenReturn(false);

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) sb.append("a");
        ClipData clip = ClipData.newPlainText("label", sb.toString());

        mBinder.setPrimaryClip(clip, TEST_PACKAGE, null, USER_ID, DEVICE_ID_DEFAULT);
        assertTrue(mService.isCheckOnReadRequired(USER_ID));

        when(mWm.isUidFocused(anyInt())).thenReturn(true);
        Object result = mBinder.getPrimaryClipDescription(TEST_PACKAGE, null, USER_ID,
                DEVICE_ID_DEFAULT);

        assertNull(result);
        verify(mDlpmInternal).precheckClipboardRead(anyString(), anyInt(), anyString());
    }

    @Test
    public void testHasPrimaryClip_dlpCheckRequired_disallowed_returnsFalse() throws Exception {
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION);
        when(mDlpmInternal.isCheckOnClipboardReadRequired(anyInt(), anyString())).thenReturn(true);
        when(mDlpmInternal.precheckClipboardRead(anyString(), anyInt(), anyString()))
                .thenReturn(false);

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) sb.append("a");
        ClipData clip = ClipData.newPlainText("label", sb.toString());

        mBinder.setPrimaryClip(clip, TEST_PACKAGE, null, USER_ID, DEVICE_ID_DEFAULT);
        assertTrue(mService.isCheckOnReadRequired(USER_ID));

        when(mWm.isUidFocused(anyInt())).thenReturn(true);
        boolean result = mBinder.hasPrimaryClip(TEST_PACKAGE, null, USER_ID, DEVICE_ID_DEFAULT);

        assertFalse(result);
        verify(mDlpmInternal).precheckClipboardRead(anyString(), anyInt(), anyString());
    }

    @Test
    public void testHasClipboardText_dlpCheckRequired_disallowed_returnsFalse() throws Exception {
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION);
        when(mDlpmInternal.isCheckOnClipboardReadRequired(anyInt(), anyString())).thenReturn(true);
        when(mDlpmInternal.precheckClipboardRead(anyString(), anyInt(), anyString()))
                .thenReturn(false);

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) sb.append("a");
        ClipData clip = ClipData.newPlainText("label", sb.toString());

        mBinder.setPrimaryClip(clip, TEST_PACKAGE, null, USER_ID, DEVICE_ID_DEFAULT);
        assertTrue(mService.isCheckOnReadRequired(USER_ID));

        when(mWm.isUidFocused(anyInt())).thenReturn(true);
        boolean result = mBinder.hasClipboardText(TEST_PACKAGE, null, USER_ID, DEVICE_ID_DEFAULT);

        assertFalse(result);
        verify(mDlpmInternal).precheckClipboardRead(anyString(), anyInt(), anyString());
    }

    @Test
    public void testGetPrimaryClip_dlpCheckRequired_allowed_returnsClipData() throws Exception {
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION);
        when(mDlpmInternal.isCheckOnClipboardReadRequired(anyInt(), anyString())).thenReturn(true);
        when(mDlpmInternal.checkClipboardRead(anyString(), anyInt(), anyString()))
                .thenReturn(true);

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) sb.append("a");
        ClipData clip = ClipData.newPlainText("label", sb.toString());

        mBinder.setPrimaryClip(clip, TEST_PACKAGE, null, USER_ID, DEVICE_ID_DEFAULT);
        assertTrue(mService.isCheckOnReadRequired(USER_ID));

        when(mWm.isUidFocused(anyInt())).thenReturn(true);
        ClipData result = mBinder.getPrimaryClip(TEST_PACKAGE, null, USER_ID, DEVICE_ID_DEFAULT);

        assertTrue(clip.getItemAt(0).getText().toString().equals(
                result.getItemAt(0).getText().toString()));
        verify(mDlpmInternal).checkClipboardRead(anyString(), anyInt(), anyString());
    }

    @Test
    public void testSetPrimaryClip_crossProfile_checkOnReadPropagated() throws Exception {
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION);
        when(mDlpmInternal.isCheckOnClipboardReadRequired(anyInt(), anyString())).thenReturn(true);

        UserInfo user0 = new UserInfo(USER_ID, "user0", 0);
        UserInfo user10 = new UserInfo(SECONDARY_USER_ID, "user10", 0);
        when(mUm.getProfiles(USER_ID, true)).thenReturn(Arrays.asList(user0, user10));
        when(mUm.hasUserRestriction(anyString(), anyInt())).thenReturn(false);

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) sb.append("a");
        ClipData clip = ClipData.newPlainText("label", sb.toString());

        mBinder.setPrimaryClip(clip, TEST_PACKAGE, null, USER_ID, DEVICE_ID_DEFAULT);

        assertTrue(mService.isCheckOnReadRequired(USER_ID));
        assertTrue(mService.isCheckOnReadRequired(SECONDARY_USER_ID));
    }
}
