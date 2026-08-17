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

package com.android.server.companion.datatransfer.continuity;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityTaskManager;
import android.app.AppOpsManager;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.testing.AndroidTestingRunner;

import com.android.server.LocalServices;
import com.android.server.clipboard.ClipboardManagerInternal;
import com.android.server.companion.datatransfer.continuity.connectivity.SystemDataTransportMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.wm.ActivityTaskManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;

@RunWith(AndroidTestingRunner.class)
public abstract class TaskContinuityTest {

    public static String COMPANION_APP_PACKAGE_NAME = "com.android.companion";
    public static int USER_ID = 0;

    @Mock public Context mMockContext;
    @Mock public PackageManager mMockPackageManager;
    @Mock public ActivityTaskManager mMockActivityTaskManager;
    @Mock public AppOpsManager mMockAppOpsManager;
    @Mock public ActivityTaskManagerInternal mMockActivityTaskManagerInternal;
    @Mock public PackageManagerInternal mMockPackageManagerInternal;
    @Mock public SystemDataTransportMessenger mMockSystemDataTransportMessenger;
    @Mock public ClipboardManagerInternal mMockClipboardManagerInternal;

    @Before
    public void initMocks() {
        MockitoAnnotations.initMocks(this);
        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);
        when(mMockContext.getSystemService(Context.ACTIVITY_TASK_SERVICE))
                .thenReturn(mMockActivityTaskManager);
        when(mMockContext.getSystemService(Context.APP_OPS_SERVICE)).thenReturn(mMockAppOpsManager);
        LocalServices.addService(
                ActivityTaskManagerInternal.class, mMockActivityTaskManagerInternal);
        LocalServices.addService(PackageManagerInternal.class, mMockPackageManagerInternal);
        LocalServices.addService(ClipboardManagerInternal.class, mMockClipboardManagerInternal);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.removeServiceForTest(ClipboardManagerInternal.class);
    }

    public void setApplicationInfo(String packageName, String label, int userId) {
        PackageInfo packageInfo = new PackageInfo();
        packageInfo.packageName = packageName;
        packageInfo.applicationInfo = new ApplicationInfo();
        packageInfo.applicationInfo.name = packageName;
        packageInfo.applicationInfo.nonLocalizedLabel = label;
        try {
            when(mMockPackageManager.getPackageInfo(
                            eq(packageName), eq(PackageManager.GET_META_DATA)))
                    .thenReturn(packageInfo);
            when(mMockPackageManager.getPackageInfoAsUser(
                            eq(packageName), eq(PackageManager.GET_META_DATA), eq(userId)))
                    .thenReturn(packageInfo);
            when(mMockPackageManagerInternal.getPackageInfo(
                            eq(packageName),
                            eq((long) PackageManager.GET_META_DATA),
                            anyInt(),
                            eq(userId)))
                    .thenReturn(packageInfo);
        } catch (PackageManager.NameNotFoundException e) {
        }
        when(mMockPackageManager.getApplicationLabel(eq(packageInfo.applicationInfo)))
                .thenReturn(label);
    }

    public void setApplicationInfo(String packageName, String label) {
        setApplicationInfo(packageName, label, USER_ID);
    }

    public AssociationInfo createAssociationInfo(int userId, int associationId) {
        return createAssociationInfo(
                userId, associationId, CompanionDeviceManager.FLAG_TASK_CONTINUITY);
    }

    public AssociationInfo createAssociationInfo(int userId, int associationId, int flags) {
        String deviceName = "name" + associationId;
        return new AssociationInfo.Builder(associationId, userId, COMPANION_APP_PACKAGE_NAME)
                .setDisplayName(deviceName)
                .setSystemDataSyncFlags(flags)
                .build();
    }

    public List<TaskContinuityMessage> verifyMessageSent(int times) {
        ArgumentCaptor<TaskContinuityMessage> messageCaptor =
                ArgumentCaptor.forClass(TaskContinuityMessage.class);
        verify(mMockSystemDataTransportMessenger, times(times))
                .sendMessage(messageCaptor.capture());
        return messageCaptor.getAllValues();
    }

    public List<TaskContinuityMessage> verifyMessageSent(int associationId, int times) {
        ArgumentCaptor<TaskContinuityMessage> messageCaptor =
                ArgumentCaptor.forClass(TaskContinuityMessage.class);
        verify(mMockSystemDataTransportMessenger, times(times))
                .sendMessage(eq(associationId), messageCaptor.capture());
        return messageCaptor.getAllValues();
    }

    public void setSendMessageResult(SystemDataTransportMessenger.SendMessageResult result) {
        when(mMockSystemDataTransportMessenger.sendMessage(any(TaskContinuityMessage.class)))
                .thenReturn(result);
    }

    public void setSendMessageResult(
            int associationId, SystemDataTransportMessenger.SendMessageResult result) {
        when(mMockSystemDataTransportMessenger.sendMessage(
                        eq(associationId), any(TaskContinuityMessage.class)))
                .thenReturn(result);
    }
}
