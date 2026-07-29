/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.systemui.statusbar.phone;

import static com.android.systemui.shared.system.QuickStepContract.SYSUI_STATE_DIALOG_STASH_TASKBAR;
import static com.android.systemui.shared.system.QuickStepContract.SYSUI_STATE_DIALOG_SHOWING;

import static com.google.common.truth.Truth.assertThat;

import static junit.framework.Assert.assertFalse;
import static junit.framework.Assert.assertTrue;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.ravenwood.RavenwoodRule;
import android.testing.TestableLooper.RunWithLooper;

import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.app.displaylib.fakes.FakePerDisplayRepository;
import com.android.systemui.SysuiTestCase;
import com.android.systemui.animation.DialogTransitionAnimator;
import com.android.systemui.animation.back.BackAnimationSpec;
import com.android.systemui.broadcast.BroadcastDispatcher;
import com.android.systemui.display.data.repository.FakeDisplayRepository;
import com.android.systemui.kosmos.KosmosJavaAdapter;
import com.android.systemui.model.SysUiState;
import com.android.systemui.shared.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;

import java.util.concurrent.atomic.AtomicBoolean;

@RunWith(AndroidJUnit4.class)
@RunWithLooper
@SmallTest
public class SystemUIDialogTest extends SysuiTestCase {

    private static final int DEFAULT_WIDTH = 1920;
    private static final int DEFAULT_HEIGHT = 1080;
    private static final int DEFAULT_DENSITY = 160;

    @Mock
    private BroadcastDispatcher mBroadcastDispatcher;
    @Mock
    private SystemUIDialog.Delegate mDelegate;
    @Mock
    private SystemUIDialogManager mSystemUIDialogManager;
    @Mock
    private DialogTransitionAnimator mDialogTransitionAnimator;
    private SysUiState mSysUiState;
    private FakeDisplayRepository mDisplayRepository;
    private SysUiState mConnectedDisplaySysUiState;
    private FakePerDisplayRepository<SysUiState> mStateRepository;
    private SystemUIDialog.Factory mSystemUIDialogDotFactory;
    private SystemUIDialog.Factory mFakeSystemUIDialogDotFactory;
    private VirtualDisplay mConnectedDisplay;
    private int mConnectedDisplayId;

    // TODO(b/292141694): build out Ravenwood support for DeviceFlagsValueProvider
    // Ravenwood already has solid support for SetFlagsRule, but CheckFlagsRule will be added soon
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = RavenwoodRule.isOnRavenwood() ? null
            : DeviceFlagsValueProvider.createCheckFlagsRule();

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        KosmosJavaAdapter kosmos = new KosmosJavaAdapter(this);
        mSysUiState = kosmos.getSysuiState();
        mDisplayRepository = kosmos.getDisplayRepository();
        mStateRepository = kosmos.getFakeSysUIStatePerDisplayRepository();
        mSystemUIDialogDotFactory = kosmos.getSystemUIDialogDotFactory();

        SystemUIDialog.DismissReceiver.Factory dismissReceiverFactory =
                mock(SystemUIDialog.DismissReceiver.Factory.class);
        when(dismissReceiverFactory.create(ArgumentMatchers.any(), ArgumentMatchers.anyBoolean()))
                .thenAnswer(invocation -> new SystemUIDialog.DismissReceiver(
                        invocation.getArgument(0),
                        mBroadcastDispatcher,
                        mDialogTransitionAnimator,
                        invocation.getArgument(1)
                ));

        mFakeSystemUIDialogDotFactory = new SystemUIDialog.Factory(
                mContext,
                mSystemUIDialogManager,
                dismissReceiverFactory,
                mDialogTransitionAnimator,
                kosmos.getWindowRootViewBlurInteractor());

        mConnectedDisplay = mContext.getSystemService(DisplayManager.class).createVirtualDisplay(
                SystemUIDialogTest.class.getSimpleName(), DEFAULT_WIDTH, DEFAULT_HEIGHT,
                DEFAULT_DENSITY, /* surface= */ null, /* flags= */ 0);
        mConnectedDisplayId = mConnectedDisplay.getDisplay().getDisplayId();
        mDisplayRepository.addDisplayBlocking(mConnectedDisplayId);
        mConnectedDisplaySysUiState = kosmos.getSysUiStateFactory().create(mConnectedDisplayId);
        mStateRepository.add(mConnectedDisplayId, mConnectedDisplaySysUiState);

        when(mDelegate.getBackAnimationSpec(ArgumentMatchers.any()))
                .thenReturn(mock(BackAnimationSpec.class));
    }

    @After
    public void tearDown() {
        mDisplayRepository.removeDisplayBlocking(mConnectedDisplayId);
        mStateRepository.remove(mConnectedDisplayId);
        mConnectedDisplay.release();
    }

    @Test
    public void testRegisterReceiver() {
        final SystemUIDialog dialog = mFakeSystemUIDialogDotFactory.create();
        final ArgumentCaptor<BroadcastReceiver> broadcastReceiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        final ArgumentCaptor<IntentFilter> intentFilterCaptor =
                ArgumentCaptor.forClass(IntentFilter.class);

        dialog.show();
        verify(mBroadcastDispatcher).registerReceiver(broadcastReceiverCaptor.capture(),
                intentFilterCaptor.capture(), ArgumentMatchers.eq(null), ArgumentMatchers.any());
        assertTrue(intentFilterCaptor.getValue().hasAction(Intent.ACTION_SCREEN_OFF));
        assertTrue(intentFilterCaptor.getValue().hasAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS));

        dialog.dismiss();
        verify(mBroadcastDispatcher).unregisterReceiver(
                ArgumentMatchers.eq(broadcastReceiverCaptor.getValue()));
    }

    @Test
    public void testNoRegisterReceiver() {
        final SystemUIDialog dialog = mFakeSystemUIDialogDotFactory.create(mDelegate, mContext, 0,
                false /* dismissOnDeviceLock */, true /* shouldAcsdDismissDialog */);

        dialog.show();
        verify(mBroadcastDispatcher, never()).registerReceiver(ArgumentMatchers.any(),
                ArgumentMatchers.any(), ArgumentMatchers.eq(null), ArgumentMatchers.any());
        assertTrue(dialog.isShowing());

        dialog.dismiss();
        verify(mBroadcastDispatcher, never()).unregisterReceiver(ArgumentMatchers.any());
        assertFalse(dialog.isShowing());
    }

    @Test
    public void testRegisterReceiverWithoutAcsd() {
        SystemUIDialog dialog = mFakeSystemUIDialogDotFactory.create(mDelegate, mContext,
                false /* shouldAcsdDismissDialog */);
        final ArgumentCaptor<BroadcastReceiver> broadcastReceiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        final ArgumentCaptor<IntentFilter> intentFilterCaptor =
                ArgumentCaptor.forClass(IntentFilter.class);

        dialog.show();
        verify(mBroadcastDispatcher).registerReceiver(broadcastReceiverCaptor.capture(),
                intentFilterCaptor.capture(), ArgumentMatchers.eq(null), ArgumentMatchers.any());
        assertTrue(intentFilterCaptor.getValue().hasAction(Intent.ACTION_SCREEN_OFF));
        assertFalse(intentFilterCaptor.getValue().hasAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS));

        dialog.dismiss();
        verify(mBroadcastDispatcher).unregisterReceiver(
                ArgumentMatchers.eq(broadcastReceiverCaptor.getValue()));
        assertFalse(dialog.isShowing());
    }

    @Test
    public void testRegisterReceiverWithDelegateOptOutAcsd() {
        when(mDelegate.shouldDismissOnAcsd(ArgumentMatchers.any())).thenReturn(false);
        SystemUIDialog dialog = mFakeSystemUIDialogDotFactory.create(mDelegate, mContext, 0,
                true /* dismissOnDeviceLock */, true /* shouldAcsdDismissDialog */);
        final ArgumentCaptor<BroadcastReceiver> broadcastReceiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        final ArgumentCaptor<IntentFilter> intentFilterCaptor =
                ArgumentCaptor.forClass(IntentFilter.class);

        dialog.show();
        verify(mBroadcastDispatcher).registerReceiver(broadcastReceiverCaptor.capture(),
                intentFilterCaptor.capture(), ArgumentMatchers.eq(null), ArgumentMatchers.any());
        assertTrue(intentFilterCaptor.getValue().hasAction(Intent.ACTION_SCREEN_OFF));
        assertFalse(intentFilterCaptor.getValue().hasAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS));

        dialog.dismiss();
        verify(mBroadcastDispatcher).unregisterReceiver(
                ArgumentMatchers.eq(broadcastReceiverCaptor.getValue()));
        assertFalse(dialog.isShowing());
    }

    @Test
    public void usePredictiveBackAnimFlag() {
        final SystemUIDialog dialog = mSystemUIDialogDotFactory.create(mContext);

        dialog.show();
        assertTrue(dialog.isShowing());

        dialog.dismiss();
        assertFalse(dialog.isShowing());
    }

    @Test
    public void startAndStopAreCalled() {
        AtomicBoolean calledStart = new AtomicBoolean(false);
        AtomicBoolean calledStop = new AtomicBoolean(false);
        final SystemUIDialog.Delegate delegate = new SystemUIDialog.Delegate() {

            @Override
            public SystemUIDialog createDialog() {
                return mSystemUIDialogDotFactory.create(this, mContext,
                        /* shouldAcsdDismissDialog */ true);
            }

            @Override
            public void onStart(@NonNull SystemUIDialog dialog) {
                calledStart.set(true);
            }

            @Override
            public void onStop(@NonNull SystemUIDialog dialog) {
                calledStop.set(true);
            }
        };
        SystemUIDialog dialog = delegate.createDialog();

        assertThat(calledStart.get()).isFalse();
        assertThat(calledStop.get()).isFalse();

        dialog.show();
        assertThat(calledStart.get()).isTrue();
        assertThat(calledStop.get()).isFalse();

        dialog.dismiss();
        assertThat(calledStart.get()).isTrue();
        assertThat(calledStop.get()).isTrue();
    }

    @Test
    public void shouldDismissOnShadeCollapse_defaultIsFalse() {
        SystemUIDialog dialog = mSystemUIDialogDotFactory.create(mDelegate, mContext,
                /* shouldAcsdDismissDialog */ true);
        assertThat(dialog.shouldDismissOnShadeCollapse()).isFalse();
    }

    @Test
    public void shouldDismissOnShadeCollapse_delegateTrue() {
        when(mDelegate.shouldDismissOnShadeCollapse(ArgumentMatchers.any())).thenReturn(true);
        SystemUIDialog dialog = mSystemUIDialogDotFactory.create(mDelegate, mContext,
                /* shouldAcsdDismissDialog */ true);
        assertThat(dialog.shouldDismissOnShadeCollapse()).isTrue();
    }

    /** Regression test for b/386871258 */
    @Test
    @EnableFlags(Flags.FLAG_SELECTIVE_DIALOG_TASKBAR_STASH)
    public void sysuiStateUpdated() {
        SystemUIDialog dialog1 = mSystemUIDialogDotFactory.create(mDelegate, mContext,
                /* shouldAcsdDismissDialog */ true);
        SystemUIDialog dialog2 = mSystemUIDialogDotFactory.create(mDelegate, mContext,
                /* shouldAcsdDismissDialog */ true);

        when(mDelegate.shouldStashTaskbar(ArgumentMatchers.any())).thenReturn(true);

        dialog1.show();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING) != 0).isTrue();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_STASH_TASKBAR) != 0).isTrue();

        dialog2.show();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING) != 0).isTrue();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_STASH_TASKBAR) != 0).isTrue();

        dialog2.dismiss();
        // explicitly call onWindowFocusChanged to simulate dialog 1 regaining focus
        dialog1.onWindowFocusChanged(/* hasFocus= */ true);
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING) != 0).isTrue();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_STASH_TASKBAR) != 0).isTrue();

        dialog1.dismiss();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING) != 0).isFalse();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_STASH_TASKBAR) != 0).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_SELECTIVE_DIALOG_TASKBAR_STASH)
    public void sysuiStateUpdated_noStash() {
        SystemUIDialog dialog = mSystemUIDialogDotFactory.create(mDelegate, mContext,
                /* shouldAcsdDismissDialog */ true);

        when(mDelegate.shouldStashTaskbar(ArgumentMatchers.any())).thenReturn(false);

        dialog.show();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING) != 0).isTrue();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_STASH_TASKBAR) != 0).isFalse();

        dialog.dismiss();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING) != 0).isFalse();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_STASH_TASKBAR) != 0).isFalse();
    }

    @Test
    @DisableFlags(Flags.FLAG_SELECTIVE_DIALOG_TASKBAR_STASH)
    public void sysuiStateUpdated_flagDisabled() {
        SystemUIDialog dialog = mSystemUIDialogDotFactory.create(mDelegate, mContext,
                /* shouldAcsdDismissDialog */ true);

        dialog.show();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING) != 0).isTrue();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_STASH_TASKBAR) != 0).isFalse();

        dialog.dismiss();
    }

    @Test
    public void perDisplaySysuiStateUpdated() {
        SystemUIDialog connectedDisplayDialog = mSystemUIDialogDotFactory.create(mDelegate,
                mContext.createDisplayContext(mConnectedDisplay.getDisplay()),
                /* shouldAcsdDismissDialog */ true);
        SystemUIDialog primaryDisplayDialog = mSystemUIDialogDotFactory.create(mDelegate, mContext,
                /* shouldAcsdDismissDialog */ true);

        primaryDisplayDialog.show();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING) != 0).isTrue();
        assertThat((mConnectedDisplaySysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING)
                != 0).isFalse();

        connectedDisplayDialog.show();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING) != 0).isTrue();
        assertThat((mConnectedDisplaySysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING)
                != 0).isTrue();

        primaryDisplayDialog.dismiss();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING) != 0).isFalse();
        assertThat((mConnectedDisplaySysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING)
                != 0).isTrue();

        connectedDisplayDialog.dismiss();
        assertThat((mSysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING) != 0).isFalse();
        assertThat((mConnectedDisplaySysUiState.getFlags() & SYSUI_STATE_DIALOG_SHOWING)
                != 0).isFalse();
    }

    @Test
    public void delegateIsCalled_inCorrectOrder() {
        Configuration configuration = new Configuration();
        InOrder inOrder = Mockito.inOrder(mDelegate);
        SystemUIDialog dialog = mSystemUIDialogDotFactory.create(mDelegate, mContext,
                true /* shouldAcsdDismissDialog */);

        dialog.show();
        dialog.onWindowFocusChanged(/* hasFocus= */ true);
        dialog.onConfigurationChanged(configuration);
        dialog.dismiss();

        inOrder.verify(mDelegate).beforeCreate(dialog, /* savedInstanceState= */ null);
        inOrder.verify(mDelegate).onCreate(dialog, /* savedInstanceState= */ null);
        inOrder.verify(mDelegate).onStart(dialog);
        inOrder.verify(mDelegate).onWindowFocusChanged(dialog, /* hasFocus= */ true);
        inOrder.verify(mDelegate).onConfigurationChanged(dialog, configuration);
        inOrder.verify(mDelegate).onStop(dialog);
    }
}
