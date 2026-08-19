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

package com.android.server.companion.datatransfer.continuity.handoff.tasks;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static com.google.common.truth.Truth.assertThat;

import android.companion.AssociationInfo;
import android.platform.test.annotations.Presubmit;

import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.handoff.messages.SubscriptionType;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

@Presubmit
public class TaskSubscriptionManagerTest extends TaskContinuityTest {

    private TaskSubscriptionManager mTaskSubscriptionManager;

    @Before
    public void setUp() {
        mTaskSubscriptionManager =
                new TaskSubscriptionManager(mMockSystemDataTransportMessenger);
    }

    @Test
    public void onAssociationsChanged_addsNewSubscriptions() {
        AssociationInfo association = createAssociationInfo(USER_ID, 1);
        when(mMockSystemDataTransportMessenger.getAssociationInfo(1)).thenReturn(association);

        mTaskSubscriptionManager.onAssociationsChanged(List.of(1));

        assertThat(mTaskSubscriptionManager.getSubscription(1))
                .isEqualTo(SubscriptionType.HANDOFF_ELIGIBLE_ONLY);
        verify(mMockSystemDataTransportMessenger)
                .sendMessage(eq(1), any(TaskContinuityMessage.class));
    }

    @Test
    public void onAssociationsChanged_removesInactiveSubscriptions() {
        AssociationInfo association = createAssociationInfo(USER_ID, 1);
        when(mMockSystemDataTransportMessenger.getAssociationInfo(1)).thenReturn(association);
        mTaskSubscriptionManager.onAssociationsChanged(List.of(1));
        assertThat(mTaskSubscriptionManager.getSubscription(1))
                .isEqualTo(SubscriptionType.HANDOFF_ELIGIBLE_ONLY);

        mTaskSubscriptionManager.onAssociationsChanged(List.of());

        assertThat(mTaskSubscriptionManager.getSubscription(1)).isEqualTo(SubscriptionType.NONE);
    }

    @Test
    public void getSubscription_notFound() {
        assertThat(mTaskSubscriptionManager.getSubscription(1)).isEqualTo(SubscriptionType.NONE);
    }

    @Test
    public void sendSubscriptionToAll() {
        AssociationInfo association = createAssociationInfo(USER_ID, 1);
        when(mMockSystemDataTransportMessenger.getConnectedAssociations())
                .thenReturn(List.of(association));

        mTaskSubscriptionManager.sendSubscriptionToAll();

        assertThat(mTaskSubscriptionManager.getSubscription(1))
                .isEqualTo(SubscriptionType.HANDOFF_ELIGIBLE_ONLY);
        verify(mMockSystemDataTransportMessenger)
                .sendMessage(eq(1), any(TaskContinuityMessage.class));
    }

    @Test
    public void disableSubscriptionToAll() {
        AssociationInfo association = createAssociationInfo(USER_ID, 1);
        when(mMockSystemDataTransportMessenger.getConnectedAssociations())
                .thenReturn(List.of(association));

        mTaskSubscriptionManager.disableSubscriptionToAll();

        assertThat(mTaskSubscriptionManager.getSubscription(1)).isEqualTo(SubscriptionType.NONE);
        verify(mMockSystemDataTransportMessenger)
                .sendMessage(eq(1), any(TaskContinuityMessage.class));
    }
}
