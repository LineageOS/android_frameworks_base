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

package com.android.server.companion.datatransfer.continuity.universalclipboard;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.os.RemoteException;
import android.platform.test.annotations.Presubmit;

import com.android.server.clipboard.ClipboardManagerInternal;
import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;

@Presubmit
public class ClipboardWrapperTest extends TaskContinuityTest {

    private TestClipboardWrapper mClipboardWrapper;

    @Mock private ClipData mClipData;
    @Mock private ClipData mLocalClipData;
    @Mock private ClipDescription mClipDescription;
    @Mock private ClipDescription mLocalClipDescription;

    private static class TestClipboardWrapper extends ClipboardWrapper {
        private long mCurrentTime = 10000L;

        TestClipboardWrapper(Context context, int userId) {
            super(context, userId);
        }

        @Override
        protected long getCurrentTime() {
            return mCurrentTime;
        }

        public void advanceTime(long ms) {
            mCurrentTime += ms;
        }
    }

    @Before
    public void setUp() throws Exception {
        mClipboardWrapper = new TestClipboardWrapper(mMockContext, USER_ID);
        when(mClipData.getDescription()).thenReturn(mClipDescription);
        when(mClipDescription.isRemoteClipboard()).thenReturn(true);
        when(mLocalClipDescription.isRemoteClipboard()).thenReturn(true);
        when(mLocalClipDescription.getTimestamp()).thenReturn(0L);
        when(mLocalClipData.getDescription()).thenReturn(mLocalClipDescription);
        when(mMockClipboardManagerInternal.getPrimaryClip(anyInt(), anyInt()))
                .thenReturn(mLocalClipData);

        ClipData.Item mockItem = new ClipData.Item("text");
        when(mClipData.getItemCount()).thenReturn(1);
        when(mClipData.getItemAt(0)).thenReturn(mockItem);
    }

    @Test
    public void testSetPrimaryClip_newerThanLocal() throws RemoteException {
        when(mLocalClipDescription.getTimestamp()).thenReturn(100L);

        mClipboardWrapper.setPrimaryClip(mClipData, 1, 200L);

        verify(mMockClipboardManagerInternal)
                .setPrimaryClipFromRemoteClipboard(any(), any(), eq(USER_ID), anyInt());
        RemoteClipState state = mClipboardWrapper.getRemoteClipStateToNotify("pkg", 0);
        assertThat(state).isNotNull();
        assertThat(state.getAssociationId()).isEqualTo(1);
    }

    @Test
    public void testSetPrimaryClip_olderThanLocal() throws RemoteException {
        when(mLocalClipDescription.getTimestamp()).thenReturn(200L);

        mClipboardWrapper.setPrimaryClip(mClipData, 1, 100L);

        verify(mMockClipboardManagerInternal, never())
                .setPrimaryClipFromRemoteClipboard(any(), any(), anyInt(), anyInt());
        assertThat(mClipboardWrapper.getRemoteClipStateToNotify("pkg", 0)).isNull();
    }

    @Test
    public void testSetPrimaryClip_localClipClearsRemoteState() throws RemoteException {
        when(mLocalClipDescription.getTimestamp()).thenReturn(100L);
        mClipboardWrapper.setPrimaryClip(mClipData, 1, 200L);

        mClipboardWrapper.setPrimaryClip(mClipData, 0);

        assertThat(mClipboardWrapper.getRemoteClipStateToNotify("pkg", 0)).isNull();
    }

    @Test
    public void testGetRemoteClipStateToNotify_nullIfCurrentClipNotRemote() throws RemoteException {
        when(mLocalClipDescription.getTimestamp()).thenReturn(100L);
        mClipboardWrapper.setPrimaryClip(mClipData, 1, 200L);

        // Simulate local clipboard overwritten by a local non-remote clip
        when(mLocalClipDescription.isRemoteClipboard()).thenReturn(false);

        assertThat(mClipboardWrapper.getRemoteClipStateToNotify("pkg", 0)).isNull();
    }

    @Test
    public void testGetRemoteClipOriginAssociationId_ignoresFlags() throws RemoteException {
        when(mLocalClipDescription.getTimestamp()).thenReturn(100L);
        mClipboardWrapper.setPrimaryClip(mClipData, 1, 200L);

        // Standard access should return association ID
        RemoteClipState state = mClipboardWrapper.getRemoteClipStateToNotify("pkg", 0);
        assertThat(state).isNotNull();
        assertThat(state.getAssociationId()).isEqualTo(1);

        // Ignored flags should return null
        assertThat(
                        mClipboardWrapper.getRemoteClipStateToNotify(
                                "pkg", ClipboardManagerInternal.FLAG_CLIP_ACCESS_IME))
                .isNull();
    }

    @Test
    public void testGetRemoteClipOriginAssociationId_dedupesAppAccesses() throws RemoteException {
        when(mClipDescription.getTimestamp()).thenReturn(200L);
        mClipboardWrapper.setPrimaryClip(mClipData, 1);

        // First access returns association ID
        RemoteClipState stateA = mClipboardWrapper.getRemoteClipStateToNotify("com.app.a", 0);
        assertThat(stateA).isNotNull();
        assertThat(stateA.getAssociationId()).isEqualTo(1);

        // Repeated access from same app returns null (deduped)
        assertThat(mClipboardWrapper.getRemoteClipStateToNotify("com.app.a", 0)).isNull();

        // Access from different app returns association ID
        RemoteClipState stateB = mClipboardWrapper.getRemoteClipStateToNotify("com.app.b", 0);
        assertThat(stateB).isNotNull();
        assertThat(stateB.getAssociationId()).isEqualTo(1);
    }

    @Test
    public void testGetRemoteClipOriginAssociationId_debouncesUserAccesses()
            throws RemoteException {
        when(mClipDescription.getTimestamp()).thenReturn(200L);
        mClipboardWrapper.setPrimaryClip(mClipData, 1);

        int userFlag = ClipboardManagerInternal.FLAG_CLIP_ACCESS_USER_AUTHORIZED;

        // First user access returns association ID
        RemoteClipState state1 =
                mClipboardWrapper.getRemoteClipStateToNotify("com.app.a", userFlag);
        assertThat(state1).isNotNull();
        assertThat(state1.getAssociationId()).isEqualTo(1);

        // Repeated user access from same app within debounce (5000ms) returns null
        mClipboardWrapper.advanceTime(4000);
        assertThat(mClipboardWrapper.getRemoteClipStateToNotify("com.app.a", userFlag)).isNull();

        mClipboardWrapper.advanceTime(2000);
        RemoteClipState state2 =
                mClipboardWrapper.getRemoteClipStateToNotify("com.app.a", userFlag);
        assertThat(state2).isNotNull();
        assertThat(state2.getAssociationId()).isEqualTo(1);

        // Repeated user access from different app returns association ID
        RemoteClipState state3 =
                mClipboardWrapper.getRemoteClipStateToNotify("com.app.b", userFlag);
        assertThat(state3).isNotNull();
        assertThat(state3.getAssociationId()).isEqualTo(1);

        // Repeated user access from same app after debounce returns association ID
        mClipboardWrapper.advanceTime(5050); // Total time passed is 6000ms
        RemoteClipState state4 =
                mClipboardWrapper.getRemoteClipStateToNotify("com.app.b", userFlag);
        assertThat(state4).isNotNull();
        assertThat(state4.getAssociationId()).isEqualTo(1);
    }

    @Test
    public void testGetRemoteClipOriginAssociationId_clearsStateOnNewPrimaryClip()
            throws RemoteException {
        when(mClipDescription.getTimestamp()).thenReturn(200L);
        mClipboardWrapper.setPrimaryClip(mClipData, 1);

        // First access returns association ID
        RemoteClipState state1 = mClipboardWrapper.getRemoteClipStateToNotify("com.app.a", 0);
        assertThat(state1).isNotNull();
        assertThat(state1.getAssociationId()).isEqualTo(1);
        assertThat(mClipboardWrapper.getRemoteClipStateToNotify("com.app.a", 0)).isNull();

        // Set new primary clip
        when(mClipDescription.getTimestamp()).thenReturn(300L);
        mClipboardWrapper.setPrimaryClip(mClipData, 1);

        // Deduplication state should be cleared, should return association ID again
        RemoteClipState state2 = mClipboardWrapper.getRemoteClipStateToNotify("com.app.a", 0);
        assertThat(state2).isNotNull();
        assertThat(state2.getAssociationId()).isEqualTo(1);
    }
}
