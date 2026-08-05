/*
 * Copyright 2017 The Android Open Source Project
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

package android.view.accessibility;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.MockitoAnnotations.initMocks;

import android.os.Bundle;
import android.os.RemoteException;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;

import libcore.util.EmptyArray;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;

import java.util.Collections;

/**
 * Tests for AccessibilityInteractionClient
 */
@LargeTest
@RunWith(AndroidJUnit4.class)
@DisabledOnRavenwood(blockedBy = AccessibilityInteractionClient.class)
public class AccessibilityInteractionClientTest {
    private static final int MOCK_CONNECTION_ID = 0xabcd;
    private static final int MOCK_CONNECTION_OTHER_ID = 0xabce;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private MockConnection mMockConnection = new MockConnection();
    @Mock private AccessibilityCache mMockCache;

    @Before
    public void setUp() {
        initMocks(this);
        when(mMockCache.isEnabled()).thenReturn(true);
        AccessibilityInteractionClient.addConnection(
                MOCK_CONNECTION_ID, mMockConnection, /*initializeCache=*/true);
    }

    /**
     * When the AccessibilityCache refreshes the nodes it contains, it gets very confused if
     * it is called to update itself during the refresh. It tries to update the node that it's
     * in the process of refreshing, which leads to AccessibilityNodeInfos in inconsistent states.
     */
    @Test
    public void findA11yNodeInfoByA11yId_whenBypassingCache_doesntTouchCache() {
        AccessibilityInteractionClient.setCache(MOCK_CONNECTION_ID, mMockCache);
        final int windowId = 0x1234;
        final long accessibilityNodeId = 0x4321L;
        AccessibilityNodeInfo nodeFromConnection = AccessibilityNodeInfo.obtain();
        nodeFromConnection.setSourceNodeId(accessibilityNodeId, windowId);
        mMockConnection.mInfoToReturn = nodeFromConnection;
        AccessibilityInteractionClient client = AccessibilityInteractionClient.getInstance();
        AccessibilityNodeInfo node = client.findAccessibilityNodeInfoByAccessibilityId(
                MOCK_CONNECTION_ID, windowId, accessibilityNodeId, true, 0, null);
        assertEquals("Node got lost along the way", nodeFromConnection, node);

        verifyNoMoreInteractions(mMockCache);
    }

    @Test
    public void getCache_differentConnections_returnsDifferentCaches() {
        MockConnection mOtherMockConnection = new MockConnection();
        AccessibilityInteractionClient.addConnection(
                MOCK_CONNECTION_OTHER_ID, mOtherMockConnection, /*initializeCache=*/true);

        AccessibilityCache firstCache = AccessibilityInteractionClient.getCache(MOCK_CONNECTION_ID);
        AccessibilityCache secondCache = AccessibilityInteractionClient.getCache(
                MOCK_CONNECTION_OTHER_ID);
        assertNotEquals(firstCache, secondCache);
    }

    @Test
    public void getCache_addConnectionWithoutCache_returnsNullCache() {
        // Need to first remove from process cache
        AccessibilityInteractionClient.removeConnection(MOCK_CONNECTION_OTHER_ID);

        MockConnection mOtherMockConnection = new MockConnection();
        AccessibilityInteractionClient.addConnection(
                MOCK_CONNECTION_OTHER_ID, mOtherMockConnection, /*initializeCache=*/false);

        AccessibilityCache cache = AccessibilityInteractionClient.getCache(
                MOCK_CONNECTION_OTHER_ID);
        assertNull(cache);
    }

    @Test
    public void getCache_removeConnection_returnsNull() {
        AccessibilityCache cache = AccessibilityInteractionClient.getCache(MOCK_CONNECTION_ID);
        assertNotNull(cache);

        AccessibilityInteractionClient.removeConnection(MOCK_CONNECTION_ID);
        cache = AccessibilityInteractionClient.getCache(MOCK_CONNECTION_ID);
        assertNull(cache);
    }

    @Test
    @EnableFlags(Flags.FLAG_CLEAR_PREFETCH_ON_CLEAR_CACHE)
    public void clearCache_clearsPendingPrefetch() {
        AccessibilityInteractionClient.setCache(MOCK_CONNECTION_ID, mMockCache);
        final int windowId = 0x1234;
        final long accessibilityNodeId = 0x4321L;
        AccessibilityNodeInfo nodeFromConnection = AccessibilityNodeInfo.obtain();
        nodeFromConnection.setSourceNodeId(accessibilityNodeId, windowId);
        mMockConnection.mInfoToReturn = nodeFromConnection;

        AccessibilityInteractionClient client = AccessibilityInteractionClient.getInstance();
        client.findAccessibilityNodeInfoByAccessibilityId(
                MOCK_CONNECTION_ID, windowId, accessibilityNodeId, false,
                AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_HYBRID, null);
        client.clearCache(MOCK_CONNECTION_ID);
        clearInvocations(mMockCache);

        AccessibilityNodeInfo prefetchedNode = AccessibilityNodeInfo.obtain();
        prefetchedNode.setSourceNodeId(accessibilityNodeId + 1, windowId);
        client.setPrefetchAccessibilityNodeInfoResult(
                Collections.singletonList(prefetchedNode), mMockConnection.mLastInteractionId);

        verify(mMockCache, never()).add(any());
    }

    @Test
    @DisableFlags(Flags.FLAG_CLEAR_PREFETCH_ON_CLEAR_CACHE)
    public void clearCache_whenFlagDisabled_doesNotClearPendingPrefetch() {
        AccessibilityInteractionClient.setCache(MOCK_CONNECTION_ID, mMockCache);
        final int windowId = 0x1234;
        final long accessibilityNodeId = 0x4321L;
        AccessibilityNodeInfo nodeFromConnection = AccessibilityNodeInfo.obtain();
        nodeFromConnection.setSourceNodeId(accessibilityNodeId, windowId);
        mMockConnection.mInfoToReturn = nodeFromConnection;

        AccessibilityInteractionClient client = AccessibilityInteractionClient.getInstance();
        client.findAccessibilityNodeInfoByAccessibilityId(
                MOCK_CONNECTION_ID, windowId, accessibilityNodeId, false,
                AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_HYBRID, null);
        client.clearCache(MOCK_CONNECTION_ID);
        clearInvocations(mMockCache);

        AccessibilityNodeInfo prefetchedNode = AccessibilityNodeInfo.obtain();
        prefetchedNode.setSourceNodeId(accessibilityNodeId + 1, windowId);
        client.setPrefetchAccessibilityNodeInfoResult(
                Collections.singletonList(prefetchedNode), mMockConnection.mLastInteractionId);

        verify(mMockCache).add(any());
    }

    private static class MockConnection extends AccessibilityServiceConnectionImpl {
        AccessibilityNodeInfo mInfoToReturn;
        int mLastInteractionId;

        @Override
        public String[] findAccessibilityNodeInfoByAccessibilityId(int accessibilityWindowId,
                long accessibilityNodeId, int interactionId,
                IAccessibilityInteractionConnectionCallback callback, int flags, long threadId,
                Bundle arguments) {
            mLastInteractionId = interactionId;
            try {
                callback.setFindAccessibilityNodeInfoResult(mInfoToReturn, interactionId);
            } catch (RemoteException e) {
                throw new RuntimeException(e);
            }
            return EmptyArray.STRING;
        }
    }
}
