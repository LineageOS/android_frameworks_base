/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.am;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import android.content.Context;
import android.content.IIntentReceiver;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.os.IBinder;
import android.os.Process;
import android.os.UserHandle;
import android.util.ArraySet;

import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.compat.PlatformCompat;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.ArrayList;
import java.util.List;

@SmallTest
@RunWith(MockitoJUnitRunner.class)
public class BroadcastControllerTest {
    private static final int TEST_PID = 123;
    private static final int TEST_UID = 456;
    private static final int TEST_USER_ID = 0;
    private static final String TEST_PKG = "com.example";

    private BroadcastController mBroadcastController;
    private Context mContext;

    @Mock
    private ActivityManagerService mAms;
    @Mock
    private BroadcastQueue mBroadcastQueue;
    @Mock
    PlatformCompat mPlatformCompat;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mBroadcastController = new BroadcastController(mContext,
                mAms, mBroadcastQueue);
    }

    @Test
    public void testBuildTooManyReceiversExceptionMessage() {
        ProcessRecord app = mock(ProcessRecord.class);
        ProcessReceiverRecord receiverRecord = mock(ProcessReceiverRecord.class);
        doReturn(receiverRecord).when(app).getReceivers();

        IIntentReceiver mockedReceiver = mock(IIntentReceiver.class);
        IBinder mockedBinder = mock(IBinder.class);
        doReturn(mockedBinder).when(mockedReceiver).asBinder();

        ArraySet<ReceiverList> receiverLists = new ArraySet<>();
        for (int i = 0; i < 100; i++) {
            ReceiverList rl =
                    new ReceiverList(mAms, app, TEST_PID, TEST_UID, TEST_USER_ID, mockedReceiver);
            for (int j = 0; j < i + 1; j++) {
                IntentFilter intentFilter = new IntentFilter("action" + i);
                BroadcastFilter filter = new BroadcastFilter(
                        /*_filter=*/ intentFilter,
                        /*_receiverList=*/ rl,
                        TEST_PKG,
                        /*_featureId=*/ null,
                        /*_receiverId=*/ "receiver" + i,
                        /*_requiredPermission=*/ null,
                        /*_owningUid=*/ 0,
                        /*_userId=*/ 0,
                        /*_instantApp=*/ false,
                        /*_visibleToInstantApp=*/ false,
                        /*_exported=*/ false,
                        /*_applicationInfo=*/ null,
                        mPlatformCompat);
                rl.add(filter);
            }
            receiverLists.add(rl);
        }
        doReturn(receiverLists).when(receiverRecord).getReceiverLists();
        doReturn(receiverLists.size()).when(receiverRecord).numberOfReceivers();

        ReceiverList receiverList = new ReceiverList(
                mAms, app, TEST_PID, TEST_UID, TEST_USER_ID, /*_receiver=*/ null);

        String message = mBroadcastController.buildTooManyReceiversExceptionMessage(
                receiverList, TEST_PKG);

        assertThat(message).contains("Too many receivers, total of 100");
        assertThat(message).contains("Top 10 actions:");
        for (int i = 99; i >= 90; i--) {
            assertThat(message).contains("action" + i + ": " + (i + 1) + " receivers");
        }
        assertThat(message).contains("Top 10 receiver classes:");
        for (int i = 99; i >= 90; i--) {
            assertThat(message).contains("receiver" + i + ": " + (i + 1) + " receivers");
        }
    }

    private BroadcastFilter createBroadcastFilter(int owningUid) {
        return new BroadcastFilter(
                new IntentFilter(),
                mock(ReceiverList.class),
                TEST_PKG,
                /* _featureId= */ null,
                /* _receiverId= */ null,
                /* _requiredPermission= */ null,
                owningUid,
                UserHandle.getUserId(owningUid),
                /* _instantApp= */ false,
                /* _visibleToInstantApp= */ false,
                /* _exported= */ false,
                /* _applicationInfo= */ null,
                mPlatformCompat);
    }

    private ResolveInfo createResolveInfo(int uid) {
        ResolveInfo ri = new ResolveInfo();
        ri.activityInfo = new ActivityInfo();
        ri.activityInfo.applicationInfo = new ApplicationInfo();
        ri.activityInfo.applicationInfo.uid = uid;
        ri.activityInfo.packageName = TEST_PKG;
        ri.activityInfo.name = "TestReceiver";
        return ri;
    }

    @Test
    public void testFilterReceiversByAllowList_pccUidMappedToBaseAppId() {
        final int baseAppId = Process.FIRST_APPLICATION_UID + 137;
        final int pccAppId = Process.FIRST_PCC_UID + 137;
        final int[] allowList = new int[] { baseAppId };

        BroadcastFilter pccFilter = createBroadcastFilter(pccAppId);
        ResolveInfo pccReceiver = createResolveInfo(pccAppId);
        List<Object> receivers = new ArrayList<>(List.of(pccFilter, pccReceiver));

        BroadcastController.filterReceiversByAllowList(receivers, allowList);

        assertThat(receivers).containsExactly(pccFilter, pccReceiver);
    }

    @Test
    public void testFilterReceiversByAllowList_pccUidMappedToBaseAppId_secondaryUser() {
        final int userId = 10;
        final int baseAppId = Process.FIRST_APPLICATION_UID + 137;
        final int pccAppId = Process.FIRST_PCC_UID + 137;
        final int pccUid = UserHandle.getUid(userId, pccAppId);
        final int[] allowList = new int[] { baseAppId };

        BroadcastFilter pccFilter = createBroadcastFilter(pccUid);
        ResolveInfo pccReceiver = createResolveInfo(pccUid);
        List<Object> receivers = new ArrayList<>(List.of(pccFilter, pccReceiver));

        BroadcastController.filterReceiversByAllowList(receivers, allowList);

        assertThat(receivers).containsExactly(pccFilter, pccReceiver);
    }

    @Test
    public void testFilterReceiversByAllowList_pccUidNotOnAllowList() {
        final int pccAppId = Process.FIRST_PCC_UID + 137;
        final int otherAppId = Process.FIRST_APPLICATION_UID + 50;
        final int[] allowList = new int[] { otherAppId };

        BroadcastFilter pccFilter = createBroadcastFilter(pccAppId);
        ResolveInfo pccReceiver = createResolveInfo(pccAppId);
        List<Object> receivers = new ArrayList<>(List.of(pccFilter, pccReceiver));

        BroadcastController.filterReceiversByAllowList(receivers, allowList);

        assertThat(receivers).isEmpty();
    }

    @Test
    public void testFilterReceiversByAllowList_regularApp() {
        final int appId1 = Process.FIRST_APPLICATION_UID + 10;
        final int appId2 = Process.FIRST_APPLICATION_UID + 20;
        final int[] allowList = new int[] { appId1 };

        BroadcastFilter filter1 = createBroadcastFilter(appId1);
        ResolveInfo receiver2 = createResolveInfo(appId2);
        List<Object> receivers = new ArrayList<>(List.of(filter1, receiver2));

        BroadcastController.filterReceiversByAllowList(receivers, allowList);

        assertThat(receivers).containsExactly(filter1);
    }

    @Test
    public void testFilterReceiversByAllowList_systemAppNotFiltered() {
        final int systemUid = Process.SYSTEM_UID;
        final int[] allowList = new int[] { Process.FIRST_APPLICATION_UID + 10 };

        BroadcastFilter systemFilter = createBroadcastFilter(systemUid);
        ResolveInfo systemReceiver = createResolveInfo(systemUid);
        List<Object> receivers = new ArrayList<>(List.of(systemFilter, systemReceiver));

        BroadcastController.filterReceiversByAllowList(receivers, allowList);

        assertThat(receivers).containsExactly(systemFilter, systemReceiver);
    }

    @Test
    public void testFilterReceiversByAllowList_nullArguments() {
        final int[] allowList = new int[] { Process.FIRST_APPLICATION_UID };
        BroadcastController.filterReceiversByAllowList(null, allowList);

        BroadcastFilter filter = createBroadcastFilter(Process.FIRST_APPLICATION_UID + 10);
        List<BroadcastFilter> filters = new ArrayList<>(List.of(filter));
        BroadcastController.filterReceiversByAllowList(filters, null);
        assertThat(filters).containsExactly(filter);
    }
}
