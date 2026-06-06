/*
 * Copyright (C) 2019 The Android Open Source Project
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

package com.android.server.accessibility.magnification;

import static android.os.UserHandle.USER_SYSTEM;

import static com.android.server.accessibility.magnification.MockMagnificationConnection.TEST_DISPLAY;
import static com.android.server.accessibility.magnification.MockMagnificationConnection.TEST_DISPLAY_2;
import static com.android.server.accessibility.magnification.MockMagnificationConnection.TEST_SOURCE_INPUT_FOCUS;
import static com.android.server.accessibility.magnification.MockMagnificationConnection.TEST_SOURCE_SCROLL_ONLY;
import static com.android.server.accessibility.magnification.MockMagnificationConnection.TEST_SOURCE_TEXT_CURSOR;
import static com.android.server.accessibility.magnification.MockMagnificationConnection.TEST_SOURCE_UNDEFINED;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static java.lang.Float.NaN;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.Region;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.SystemClock;
import android.provider.Settings;
import android.test.mock.MockContentResolver;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.IMagnificationConnectionCallback;
import android.view.accessibility.IRemoteMagnificationAnimationCallback;
import android.view.accessibility.MagnificationAnimationCallback;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.FlakyTest;

import com.android.internal.util.test.FakeSettingsProvider;
import com.android.server.LocalServices;
import com.android.server.accessibility.AccessibilityTraceManager;
import com.android.server.pm.UserManagerInternal;
import com.android.server.statusbar.StatusBarManagerInternal;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.invocation.InvocationOnMock;

/**
 * Tests for WindowMagnificationManager.
 */
public class MagnificationConnectionManagerTest {
    private static final int CURRENT_USER_ID = USER_SYSTEM;
    private static final int SERVICE_ID = 1;

    private MockMagnificationConnection mMockConnection;
    @Mock
    private Context mContext;
    @Mock
    private AccessibilityTraceManager mMockTrace;
    @Mock
    private StatusBarManagerInternal mMockStatusBarManagerInternal;
    @Mock
    private MagnificationAnimationCallback mAnimationCallback;
    @Mock
    private MagnificationConnectionManager.Callback mMockCallback;
    private MockContentResolver mResolver;
    private MagnificationConnectionManager mMagnificationConnectionManager;
    @Mock
    private UserManagerInternal mMockUserManagerInternal;

    @Before
    public void setUp() throws RemoteException {
        MockitoAnnotations.initMocks(this);
        LocalServices.removeServiceForTest(StatusBarManagerInternal.class);
        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.addService(StatusBarManagerInternal.class, mMockStatusBarManagerInternal);
        LocalServices.addService(UserManagerInternal.class, mMockUserManagerInternal);
        mResolver = new MockContentResolver();
        mMockConnection = new MockMagnificationConnection();
        mMagnificationConnectionManager = new MagnificationConnectionManager(mContext, new Object(),
                mMockCallback, mMockTrace, new MagnificationScaleProvider(mContext));

        when(mContext.getContentResolver()).thenReturn(mResolver);
        stubSetConnection(false);

        mResolver.addProvider(Settings.AUTHORITY, new FakeSettingsProvider());
        Settings.Secure.putFloatForUser(mResolver,
                Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_SCALE, 2.5f,
                CURRENT_USER_ID);

        when(mMockUserManagerInternal.isVisibleBackgroundFullUser(anyInt())).thenReturn(false);
    }

    private void stubSetConnection(boolean needDelay) {
        doAnswer((InvocationOnMock invocation) -> {
            final boolean connect = (Boolean) invocation.getArguments()[0];
            // Simulates setConnection() called by another process.
            if (needDelay) {
                final Context context = ApplicationProvider.getApplicationContext();
                context.getMainThreadHandler().postDelayed(
                        () -> {
                            mMagnificationConnectionManager.setConnection(
                                    connect ? mMockConnection.getConnection() : null);
                        }, 10);
            } else {
                mMagnificationConnectionManager.setConnection(
                        connect ? mMockConnection.getConnection() : null);
            }
            return true;
        }).when(mMockStatusBarManagerInternal).requestMagnificationConnection(anyBoolean());
    }

    @Test
    public void setConnection_connectionIsNull_wrapperIsNullAndLinkToDeath() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        assertThat(mMagnificationConnectionManager.isConnected()).isTrue();
        verify(mMockConnection.asBinder()).linkToDeath(any(IBinder.DeathRecipient.class), eq(0));
    }

    @Test
    public void setConnection_connectionIsNull_setMirrorWindowCallbackAndHasWrapper()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());

        assertThat(mMagnificationConnectionManager.isConnected()).isTrue();
        verify(mMockConnection.asBinder()).linkToDeath(any(IBinder.DeathRecipient.class), eq(0));
        verify(mMockConnection.getConnection()).setConnectionCallback(
                any(IMagnificationConnectionCallback.class));
    }

    @Test
    public void binderDied_hasConnection_wrapperIsNullAndUnlinkToDeath() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());

        mMockConnection.getDeathRecipient().binderDied();

        assertThat(mMagnificationConnectionManager.isConnected()).isFalse();
        verify(mMockConnection.asBinder()).unlinkToDeath(mMockConnection.getDeathRecipient(),
                0);
    }

    /**
     * This test simulates {@link MagnificationConnectionManager#setConnection} is called by thread
     * A and then the former connection is called by thread B. In this situation we should keep the
     * new connection.
     */
    @Test
    public void setSecondConnectionAndFormerConnectionBinderDead_hasWrapperAndNotCallUnlinkToDeath()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        MockMagnificationConnection secondConnection = new MockMagnificationConnection();

        mMagnificationConnectionManager.setConnection(secondConnection.getConnection());
        mMockConnection.getDeathRecipient().binderDied();

        assertThat(mMagnificationConnectionManager.isConnected()).isTrue();
        verify(mMockConnection.asBinder()).unlinkToDeath(mMockConnection.getDeathRecipient(), 0);
        verify(secondConnection.asBinder(), never()).unlinkToDeath(
                secondConnection.getDeathRecipient(), 0);
    }

    @Test
    public void setNullConnection_hasConnection_wrapperIsNull() throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());

        mMagnificationConnectionManager.setConnection(null);

        assertThat(mMagnificationConnectionManager.isConnected()).isFalse();
        verify(mMockConnection.getConnection()).setConnectionCallback(null);
    }

    @Test
    public void enableWithAnimation_hasConnection_enableWindowMagnification()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());

        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 2f, 200f, 300f);

        verify(mMockConnection.getConnection()).enableWindowMagnification(eq(TEST_DISPLAY), eq(2f),
                eq(200f), eq(300f), eq(0f), eq(0f), notNull());
    }

    @Test
    public void enableWithCallback_hasConnection_enableWindowMagnification()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());

        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 2f, 200f, 300f,
                mAnimationCallback, SERVICE_ID);

        verify(mMockConnection.getConnection()).enableWindowMagnification(eq(TEST_DISPLAY), eq(2f),
                eq(200f), eq(300f), eq(0f), eq(0f),
                any(IRemoteMagnificationAnimationCallback.class));
        verify(mAnimationCallback).onResult(true);
    }

    @Test
    public void disable_hasConnectionAndEnabled_disableWindowMagnification()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3f, NaN, NaN);

        mMagnificationConnectionManager.disableWindowMagnification(TEST_DISPLAY, false);

        verify(mMockConnection.getConnection()).disableWindowMagnification(eq(TEST_DISPLAY),
                notNull());
    }

    @Test
    public void disableWithCallback_hasConnectionAndEnabled_disableWindowMagnification()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3f, NaN, NaN);

        mMagnificationConnectionManager.disableWindowMagnification(TEST_DISPLAY, false,
                mAnimationCallback);

        verify(mMockConnection.getConnection()).disableWindowMagnification(eq(TEST_DISPLAY),
                any(IRemoteMagnificationAnimationCallback.class));
        verify(mAnimationCallback).onResult(true);
    }

    @Test
    public void isWindowMagnifierEnabled_hasConnectionAndEnabled_returnExpectedValue() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        assertThat(mMagnificationConnectionManager.isWindowMagnifierEnabled(TEST_DISPLAY))
                .isFalse();

        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 2f, NaN, NaN);

        assertThat(mMagnificationConnectionManager.isWindowMagnifierEnabled(TEST_DISPLAY)).isTrue();
    }

    @Test
    public void getPersistedScale() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());

        assertThat(mMagnificationConnectionManager.getPersistedScale(TEST_DISPLAY)).isEqualTo(2.5f);
    }

    @Test
    public void persistScale_setValue_expectedValueInProvider() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 2.0f, NaN, NaN);
        mMagnificationConnectionManager.setScale(TEST_DISPLAY, 2.5f);

        mMagnificationConnectionManager.persistScale(TEST_DISPLAY);

        assertThat(Settings.Secure.getFloatForUser(mResolver,
                Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_SCALE, 0f,
                CURRENT_USER_ID)).isEqualTo(2.5f);
    }

    @Test
    public void persistScale_setValueWhenScaleIsOne_nothingChanged() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        final float persistedScale =
                mMagnificationConnectionManager.getPersistedScale(TEST_DISPLAY);

        mMagnificationConnectionManager.setScale(TEST_DISPLAY, 1.0f);
        mMagnificationConnectionManager.persistScale(TEST_DISPLAY);

        assertThat(Settings.Secure.getFloatForUser(mResolver,
                Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_SCALE, 0f,
                CURRENT_USER_ID)).isEqualTo(persistedScale);
    }

    @Test
    public void scaleSetterGetter_enabledOnTestDisplay_expectedValue() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 2.0f, NaN, NaN);

        mMagnificationConnectionManager.setScale(TEST_DISPLAY, 2.5f);

        assertThat(mMagnificationConnectionManager.getScale(TEST_DISPLAY)).isEqualTo(2.5f);
    }

    @Test
    public void scaleSetterGetter_scaleIsOutOfRang_getNormalizeValue() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 2.5f, NaN, NaN);

        mMagnificationConnectionManager.setScale(TEST_DISPLAY,
                MagnificationScaleProvider.MAX_SCALE * 2.f);

        assertThat(mMagnificationConnectionManager.getScale(TEST_DISPLAY))
                .isEqualTo(MagnificationScaleProvider.MAX_SCALE);
    }

    @Test
    public void enableWindowMagnification_trackingTypingFocusEnabledByDefault() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());

        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);

        assertThat(mMagnificationConnectionManager.isTrackingTypingFocusEnabled(TEST_DISPLAY))
                .isTrue();
    }

    @Test
    public void disableTrackingTypingFocus_wasEnabled_trackingDisabled() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);

        mMagnificationConnectionManager.setTrackingTypingFocusEnabled(TEST_DISPLAY, false);

        assertThat(mMagnificationConnectionManager.isTrackingTypingFocusEnabled(TEST_DISPLAY))
                .isFalse();
    }

    @Test
    public void testInitialState_followTypingEnabled() {
        assertThat(mMagnificationConnectionManager.isMagnificationFollowTypingEnabled()).isTrue();
    }

    @Test
    public void testInitialState_followKeyboardEnabled() {
        assertThat(mMagnificationConnectionManager.isMagnificationFollowKeyboardEnabled()).isTrue();
    }

    @Test
    public void imeBecomesVisible_trackingTypingFocusWasEnabled_trackingStaysEnabled() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);

        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, true);

        assertThat(mMagnificationConnectionManager.isTrackingTypingFocusEnabled(TEST_DISPLAY))
                .isTrue();
    }

    @Test
    public void imeBecomesVisible_trackingTypingFocusWasDisabled_trackingEnabled() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);
        mMagnificationConnectionManager.setTrackingTypingFocusEnabled(TEST_DISPLAY, false);

        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, true);

        assertThat(mMagnificationConnectionManager.isTrackingTypingFocusEnabled(TEST_DISPLAY))
                .isTrue();
    }

    @Test
    public void imeBecomesInvisible_trackingTypingFocusWasEnabled_trackingStaysEnabled() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);
        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, true);

        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, false);

        assertThat(mMagnificationConnectionManager.isTrackingTypingFocusEnabled(TEST_DISPLAY))
                .isTrue();
    }

    @Test
    public void restartWindowMagnification_trackingTypingFocusWasDisabled_trackingEnabled() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);
        mMagnificationConnectionManager.setTrackingTypingFocusEnabled(TEST_DISPLAY, false);

        mMagnificationConnectionManager.disableWindowMagnification(TEST_DISPLAY, false);
        // Enabling a window magnifier again will turn on the tracking typing focus functionality.
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, NaN, NaN, NaN);

        assertThat(mMagnificationConnectionManager.isTrackingTypingFocusEnabled(TEST_DISPLAY))
                .isTrue();
    }

    @Test
    public void onMoveWindowMagnification_trackingTypingFocusWasEnabled_trackingDisabled()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);

        mMockConnection.getConnectionCallback().onMove(TEST_DISPLAY);

        assertThat(mMagnificationConnectionManager.isTrackingTypingFocusEnabled(TEST_DISPLAY))
                .isFalse();
    }

    @Test
    public void processScroll_trackingTypingFocusWasEnabled_trackingDisabled() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);

        mMagnificationConnectionManager.processScroll(TEST_DISPLAY, 10f, 10f);

        assertThat(mMagnificationConnectionManager.isTrackingTypingFocusEnabled(TEST_DISPLAY))
                .isFalse();
    }

    @FlakyTest(bugId = 297879435)
    @Test
    public void processScroll_trackingTypingFocusWasEnabled_logTrackingTypingFocusWithDuration() {
        MagnificationConnectionManager spyMagnificationConnectionManager = spy(
                mMagnificationConnectionManager);
        spyMagnificationConnectionManager.enableWindowMagnification(
                TEST_DISPLAY, 3.0f, 50f, 50f);

        spyMagnificationConnectionManager.processScroll(TEST_DISPLAY, 10f, 10f);

        verify(spyMagnificationConnectionManager).logTrackingTypingFocus(anyLong());
    }

    @Test
    public void onRectangleOnScreenRequested_trackingDisabled_undefined_doNotMoveMagnifier()
            throws RemoteException {
        onRectangleOnScreenRequested_trackingDisabledHelper_doNotMoveMagnifier(
                TEST_SOURCE_UNDEFINED);
    }

    @Test
    public void onRectangleOnScreenRequested_trackingDisabled_textCursor_doNotMoveMagnifier()
            throws RemoteException {
        onRectangleOnScreenRequested_trackingDisabledHelper_doNotMoveMagnifier(
                TEST_SOURCE_TEXT_CURSOR);
    }

    private void onRectangleOnScreenRequested_trackingDisabledHelper_doNotMoveMagnifier(
            int source) throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);
        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, true);
        mMagnificationConnectionManager.setTrackingTypingFocusEnabled(TEST_DISPLAY, false);

        final Region curRegion = new Region();
        mMagnificationConnectionManager.getMagnificationSourceBounds(TEST_DISPLAY, curRegion);
        requestRectOnScreen(mMagnificationConnectionManager, TEST_DISPLAY, /* inBounds= */ false,
                source);

        verify(mMockConnection.getConnection(), never())
                .moveWindowMagnifierToPosition(anyInt(), anyFloat(), anyFloat(), any());
        // Also verify the source bounds not changed
        final Region newRegion = new Region();
        mMagnificationConnectionManager.getMagnificationSourceBounds(TEST_DISPLAY, newRegion);
        assertThat(newRegion).isEqualTo(curRegion);
    }

    @Test
    public void onRectangleOnScreenRequested_trackingDisabled_inputFocus_moveMagnifier()
            throws RemoteException {
        // The magnifier should move to follow keyboard focus even if tracking typing is disabled.
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);
        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, true);
        mMagnificationConnectionManager.setTrackingTypingFocusEnabled(TEST_DISPLAY, false);
        mMagnificationConnectionManager.setMagnificationFollowKeyboardEnabled(true);

        final Region curRegion = new Region();
        mMagnificationConnectionManager.getMagnificationSourceBounds(TEST_DISPLAY, curRegion);
        Rect requestedRect = requestRectOnScreen(mMagnificationConnectionManager, TEST_DISPLAY,
                /* inBounds= */ false, TEST_SOURCE_INPUT_FOCUS);

        verify(mMockConnection.getConnection()).moveWindowMagnifierToPosition(eq(TEST_DISPLAY),
                eq(requestedRect.exactCenterX()), eq(requestedRect.exactCenterY()),
                any(IRemoteMagnificationAnimationCallback.class));
    }

    @Test
    public void onRectangleOnScreenRequested_imeInvisibleByDefault_undefined_doNotMoveMagnifier()
            throws RemoteException {
        onRectangleOnScreenRequested_imeInvisibleByDefaultHelper_doNotMoveMagnifier(
                TEST_SOURCE_UNDEFINED);
    }

    @Test
    public void onRectangleOnScreenRequested_imeInvisibleByDefault_textCursor_doNotMoveMagnifier()
            throws RemoteException {
        onRectangleOnScreenRequested_imeInvisibleByDefaultHelper_doNotMoveMagnifier(
                TEST_SOURCE_TEXT_CURSOR);
    }

    private void onRectangleOnScreenRequested_imeInvisibleByDefaultHelper_doNotMoveMagnifier(
            int source) throws RemoteException {
        // By default the IME visibility is false.
        assertThat(mMagnificationConnectionManager.isImeVisible(TEST_DISPLAY)).isFalse();

        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);

        requestRectOnScreen(mMagnificationConnectionManager, TEST_DISPLAY, /* inBounds= */ false,
                source);

        verify(mMockConnection.getConnection(), never())
                .moveWindowMagnifierToPosition(anyInt(), anyFloat(), anyFloat(), any());
    }

    @Test
    public void onRectangleOnScreenRequested_imeInvisibleByDefault_inputFocus_moveMagnifier()
            throws RemoteException {
        // By default the IME visibility is false.
        assertThat(mMagnificationConnectionManager.isImeVisible(TEST_DISPLAY)).isFalse();

        //  The magnifier should move to follow keyboard focus even if the IME visibility is false.
        mMagnificationConnectionManager.setMagnificationFollowKeyboardEnabled(true);
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);

        Rect requestedRect = requestRectOnScreen(mMagnificationConnectionManager, TEST_DISPLAY,
                /* inBounds= */ false, TEST_SOURCE_INPUT_FOCUS);

        verify(mMockConnection.getConnection()).moveWindowMagnifierToPosition(eq(TEST_DISPLAY),
                eq(requestedRect.exactCenterX()), eq(requestedRect.exactCenterY()),
                any(IRemoteMagnificationAnimationCallback.class));
    }

    @Test
    public void onRectangleOnScreenRequested_imeBecomesVisible_undefined_moveMagnifier()
            throws RemoteException {
        onRectangleOnScreenRequested_imeBecomesVisibleHelper_moveMagnifier(TEST_SOURCE_UNDEFINED);
    }

    @Test
    public void onRectangleOnScreenRequested_imeBecomesVisible_textCursor_moveMagnifier()
            throws RemoteException {
        onRectangleOnScreenRequested_imeBecomesVisibleHelper_moveMagnifier(TEST_SOURCE_TEXT_CURSOR);
    }

    private void onRectangleOnScreenRequested_imeBecomesVisibleHelper_moveMagnifier(int source)
            throws RemoteException {
        // The essential factors to decide whether the magnifier needs to move to follow typing
        // focus are:
        // 1. trackingTypingFocus is enabled
        // 2. IME is visible
        // 3. the requested rectangle is not in the current source bound
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);

        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, true);
        Rect requestedRect = requestRectOnScreen(
                mMagnificationConnectionManager, TEST_DISPLAY, /* inBounds= */ false, source);

        verify(mMockConnection.getConnection()).moveWindowMagnifierToPosition(eq(TEST_DISPLAY),
                eq(requestedRect.exactCenterX()), eq(requestedRect.exactCenterY()),
                any(IRemoteMagnificationAnimationCallback.class));
    }

    @Test
    public void onRectangleOnScreenRequested_imeBecomesInvisible_undefined_doNotMoveMagnifier()
            throws RemoteException {
        onRectangleOnScreenRequested_imeBecomesInvisibleHelper_doNotMoveMagnifier(
                TEST_SOURCE_UNDEFINED);
    }

    @Test
    public void onRectangleOnScreenRequested_imeBecomesInvisible_textCursor_doNotMoveMagnifier()
            throws RemoteException {
        onRectangleOnScreenRequested_imeBecomesInvisibleHelper_doNotMoveMagnifier(
                TEST_SOURCE_TEXT_CURSOR);
    }

    private void onRectangleOnScreenRequested_imeBecomesInvisibleHelper_doNotMoveMagnifier(
            int source) throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);
        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, true);

        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, false);
        requestRectOnScreen(mMagnificationConnectionManager, TEST_DISPLAY, /* inBounds= */ false,
                source);

        verify(mMockConnection.getConnection(), never())
                .moveWindowMagnifierToPosition(anyInt(), anyFloat(), anyFloat(), any());
    }

    @Test
    public void onRectangleOnScreenRequested_imeBecomesInvisible_inputFocus_moveMagnifier()
            throws RemoteException {
        // The magnifier should move to follow keyboard focus even if the IME visibility changes to
        // false.
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);
        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, true);
        mMagnificationConnectionManager.setMagnificationFollowKeyboardEnabled(true);

        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, false);
        Rect requestedRect = requestRectOnScreen(mMagnificationConnectionManager, TEST_DISPLAY,
                /* inBounds= */ false, TEST_SOURCE_INPUT_FOCUS);

        verify(mMockConnection.getConnection()).moveWindowMagnifierToPosition(eq(TEST_DISPLAY),
                eq(requestedRect.exactCenterX()), eq(requestedRect.exactCenterY()),
                any(IRemoteMagnificationAnimationCallback.class));
    }

    @Test
    public void onRectangleOnScreenRequested_rectangleInBound_undefined_doNotMoveMagnifier()
            throws RemoteException {
        onRectangleOnScreenRequested_rectangleInBoundHelper_doNotMoveMagnifier(
                TEST_SOURCE_UNDEFINED);
    }

    @Test
    public void onRectangleOnScreenRequested_rectangleInBound_textCursor_doNotMoveMagnifier()
            throws RemoteException {
        onRectangleOnScreenRequested_rectangleInBoundHelper_doNotMoveMagnifier(
                TEST_SOURCE_TEXT_CURSOR);
    }

    private void onRectangleOnScreenRequested_rectangleInBoundHelper_doNotMoveMagnifier(int source)
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);
        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, true);

        requestRectOnScreen(mMagnificationConnectionManager, TEST_DISPLAY, /* inBounds= */ true,
                source);

        verify(mMockConnection.getConnection(), never())
                .moveWindowMagnifierToPosition(anyInt(), anyFloat(), anyFloat(), any());
    }

    @Test
    public void onRectangleOnScreenRequested_rectangleInBound_inputFocus_doNotMoveMagnifier()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);
        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, true);
        mMagnificationConnectionManager.setMagnificationFollowKeyboardEnabled(true);

        requestRectOnScreen(mMagnificationConnectionManager, TEST_DISPLAY, /* inBounds= */ true,
                TEST_SOURCE_INPUT_FOCUS);

        verify(mMockConnection.getConnection(), never())
                .moveWindowMagnifierToPosition(anyInt(), anyFloat(), anyFloat(), any());
    }

    @Test
    public void onRectangleOnScreenRequested_followTypingDisabled_undefined_doNotMoveMagnifier()
            throws RemoteException {
        onRectangleOnScreenRequested_followTypingDisabledHelper_doNotMoveMagnifier(
                TEST_SOURCE_UNDEFINED);
    }

    @Test
    public void onRectangleOnScreenRequested_followTypingDisabled_textCursor_doNotMoveMagnifier()
            throws RemoteException {
        onRectangleOnScreenRequested_followTypingDisabledHelper_doNotMoveMagnifier(
                TEST_SOURCE_TEXT_CURSOR);
    }

    private void onRectangleOnScreenRequested_followTypingDisabledHelper_doNotMoveMagnifier(
            int source) throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);
        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, true);
        mMagnificationConnectionManager.setMagnificationFollowTypingEnabled(false);

        requestRectOnScreen(mMagnificationConnectionManager, TEST_DISPLAY, /* inBounds= */ false,
                source);

        verify(mMockConnection.getConnection(), never())
                .moveWindowMagnifierToPosition(anyInt(), anyFloat(), anyFloat(), any());
    }

    @Test
    public void onRectangleOnScreenRequested_followKeyboardDefault_inputFocus_moveMagnifier()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);
        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, true);

        Rect requestedRect = requestRectOnScreen(mMagnificationConnectionManager, TEST_DISPLAY,
                /* inBounds= */ false, TEST_SOURCE_INPUT_FOCUS);

        verify(mMockConnection.getConnection()).moveWindowMagnifierToPosition(eq(TEST_DISPLAY),
                eq(requestedRect.exactCenterX()), eq(requestedRect.exactCenterY()),
                any(IRemoteMagnificationAnimationCallback.class));
    }

    @Test
    public void onRectangleOnScreenRequested_followKeyboardDisabled_inputFocus_doNotMoveMagnifier()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);
        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, true);
        mMagnificationConnectionManager.setMagnificationFollowKeyboardEnabled(false);

        requestRectOnScreen(mMagnificationConnectionManager, TEST_DISPLAY, /* inBounds= */ false,
                TEST_SOURCE_INPUT_FOCUS);

        verify(mMockConnection.getConnection(), never())
                .moveWindowMagnifierToPosition(anyInt(), anyFloat(), anyFloat(), any());
    }

    @Test
    public void onRectangleOnScreenRequested_scrollOnly_doNotMoveMagnifier()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, 50f, 50f);
        mMagnificationConnectionManager.onImeWindowVisibilityChanged(TEST_DISPLAY, true);
        mMagnificationConnectionManager.setMagnificationFollowTypingEnabled(true);
        mMagnificationConnectionManager.setMagnificationFollowKeyboardEnabled(true);

        requestRectOnScreen(
                mMagnificationConnectionManager, TEST_DISPLAY, /* inBounds= */ false,
                TEST_SOURCE_SCROLL_ONLY);

        verify(mMockConnection.getConnection(), never())
                .moveWindowMagnifierToPosition(anyInt(), anyFloat(), anyFloat(), any());
    }

    @Test
    public void moveWindowMagnifier_enabled_invokeConnectionMethod() throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 2f, NaN, NaN);

        mMagnificationConnectionManager.moveWindowMagnification(TEST_DISPLAY, 200, 300);
        verify(mMockConnection.getConnection()).moveWindowMagnifier(TEST_DISPLAY, 200, 300);
    }

    @Test
    public void showMagnificationButton_hasConnection_invokeConnectionMethod()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());

        mMagnificationConnectionManager.showMagnificationButton(TEST_DISPLAY,
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN);
        verify(mMockConnection.getConnection()).showMagnificationButton(TEST_DISPLAY,
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN);

        mMagnificationConnectionManager.removeMagnificationButton(TEST_DISPLAY);
        verify(mMockConnection.getConnection()).removeMagnificationButton(TEST_DISPLAY);
    }

    @Test
    public void removeMagnificationSettingsPanel_hasConnection_invokeConnectionMethod()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());

        mMagnificationConnectionManager.removeMagnificationSettingsPanel(TEST_DISPLAY);
        verify(mMockConnection.getConnection()).removeMagnificationSettingsPanel(TEST_DISPLAY);
    }

    @Test
    public void onUserMagnificationScaleChanged_hasConnection_invokeConnectionMethod()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());

        final float testScale = 3f;
        mMagnificationConnectionManager.onUserMagnificationScaleChanged(
                CURRENT_USER_ID, TEST_DISPLAY, testScale);
        verify(mMockConnection.getConnection()).onUserMagnificationScaleChanged(
                eq(CURRENT_USER_ID), eq(TEST_DISPLAY), eq(testScale));
    }

    @Test
    public void pointersInWindow_magnifierEnabled_returnCorrectValue() throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, NaN, NaN);
        mMockConnection.getConnectionCallback().onWindowMagnifierBoundsChanged(TEST_DISPLAY,
                new Rect(0, 0, 500, 500));
        PointF[] pointersLocation = new PointF[2];
        pointersLocation[0] = new PointF(600, 700);
        pointersLocation[1] = new PointF(300, 400);
        MotionEvent event = generatePointersDownEvent(pointersLocation);

        assertThat(mMagnificationConnectionManager.pointersInWindow(TEST_DISPLAY, event))
                .isEqualTo(1);
    }

    @Test
    public void onPerformScaleAction_magnifierEnabled_notifyAction() throws RemoteException {
        final float newScale = 4.0f;
        final boolean updatePersistence = true;
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, NaN, NaN);

        mMockConnection.getConnectionCallback().onPerformScaleAction(
                TEST_DISPLAY, newScale, updatePersistence);

        verify(mMockCallback).onPerformScaleAction(
                eq(TEST_DISPLAY), eq(newScale), eq(updatePersistence));
    }

    @Test
    public void onAccessibilityActionPerformed_magnifierEnabled_notifyAction()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, NaN, NaN);

        mMockConnection.getConnectionCallback().onAccessibilityActionPerformed(TEST_DISPLAY);

        verify(mMockCallback).onAccessibilityActionPerformed(eq(TEST_DISPLAY));
    }

    @Test
    public void binderDied_windowMagnifierIsEnabled_resetState() throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3f, NaN, NaN);

        mMockConnection.getDeathRecipient().binderDied();

        assertThat(mMagnificationConnectionManager.isWindowMagnifierEnabled(TEST_DISPLAY))
                .isFalse();
    }

    @Test
    public void
            requestConnectionToNull_disableAllMagnifiersAndRequestWindowMagnificationConnection()
            throws RemoteException {
        assertThat(mMagnificationConnectionManager.requestConnection(true)).isTrue();
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3f, NaN, NaN);

        assertThat(mMagnificationConnectionManager.requestConnection(false)).isTrue();

        verify(mMockConnection.getConnection()).disableWindowMagnification(TEST_DISPLAY, null);
        verify(mMockStatusBarManagerInternal).requestMagnificationConnection(false);
    }

    @Test
    public void requestConnection_requestWindowMagnificationConnection() throws RemoteException {
        assertThat(mMagnificationConnectionManager.requestConnection(true)).isTrue();
        verify(mMockStatusBarManagerInternal).requestMagnificationConnection(true);
    }

    @Test
    public void isConnected_requestConnection_expectedValue() throws RemoteException {
        mMagnificationConnectionManager.requestConnection(true);
        assertThat(mMagnificationConnectionManager.isConnected()).isTrue();

        mMagnificationConnectionManager.requestConnection(false);
        assertThat(mMagnificationConnectionManager.isConnected()).isFalse();
    }

    @Test
    public void requestConnection_registerAndUnregisterBroadcastReceiver() {
        assertThat(mMagnificationConnectionManager.requestConnection(true)).isTrue();
        verify(mContext).registerReceiver(any(BroadcastReceiver.class), any(IntentFilter.class));

        assertThat(mMagnificationConnectionManager.requestConnection(false)).isTrue();
        verify(mContext).unregisterReceiver(any(BroadcastReceiver.class));
    }

    @Test
    public void requestConnectionToNull_expectedGetterResults() {
        mMagnificationConnectionManager.requestConnection(true);
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3f, 1, 1);

        mMagnificationConnectionManager.requestConnection(false);

        assertThat(mMagnificationConnectionManager.getScale(TEST_DISPLAY)).isEqualTo(1f);
        assertThat(mMagnificationConnectionManager.getCenterX(TEST_DISPLAY)).isNaN();
        assertThat(mMagnificationConnectionManager.getCenterY(TEST_DISPLAY)).isNaN();
        final Region bounds = new Region();
        mMagnificationConnectionManager.getMagnificationSourceBounds(TEST_DISPLAY, bounds);
        assertThat(bounds.isEmpty()).isTrue();
    }

    @Test
    public void enableWindowMagnification_connecting_invokeConnectionMethodAfterConnected()
            throws RemoteException {
        stubSetConnection(true);
        mMagnificationConnectionManager.requestConnection(true);

        assertThat(mMagnificationConnectionManager.enableWindowMagnification(
                TEST_DISPLAY, 3f, 1, 1)).isTrue();

        // Invoke enableWindowMagnification if the connection is connected.
        verify(mMockConnection.getConnection()).enableWindowMagnification(
                eq(TEST_DISPLAY), eq(3f),
                eq(1f), eq(1f), eq(0f), eq(0f), notNull());
    }

    @Test
    public void resetAllMagnification_enabledBySameId_windowMagnifiersDisabled() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3f,
                100f, 200f, null,
                MagnificationConnectionManager.WINDOW_POSITION_AT_CENTER, SERVICE_ID);
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY_2, 3f,
                100f, 200f, null,
                MagnificationConnectionManager.WINDOW_POSITION_AT_CENTER, SERVICE_ID);
        assertThat(mMagnificationConnectionManager.isWindowMagnifierEnabled(TEST_DISPLAY)).isTrue();
        assertThat(
                mMagnificationConnectionManager.isWindowMagnifierEnabled(TEST_DISPLAY_2)).isTrue();

        mMagnificationConnectionManager.resetAllIfNeeded(SERVICE_ID);

        assertThat(mMagnificationConnectionManager.isWindowMagnifierEnabled(TEST_DISPLAY))
                .isFalse();
        assertThat(mMagnificationConnectionManager.isWindowMagnifierEnabled(TEST_DISPLAY_2))
                .isFalse();
    }

    @Test
    public void resetAllMagnification_enabledByDifferentId_windowMagnifierDisabled() {
        final int serviceId2 = SERVICE_ID + 1;
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3f,
                100f, 200f, null,
                MagnificationConnectionManager.WINDOW_POSITION_AT_CENTER, SERVICE_ID);
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY_2, 3f,
                100f, 200f, null,
                MagnificationConnectionManager.WINDOW_POSITION_AT_CENTER, serviceId2);
        assertThat(mMagnificationConnectionManager.isWindowMagnifierEnabled(TEST_DISPLAY)).isTrue();
        assertThat(
                mMagnificationConnectionManager.isWindowMagnifierEnabled(TEST_DISPLAY_2)).isTrue();

        mMagnificationConnectionManager.resetAllIfNeeded(SERVICE_ID);

        assertThat(mMagnificationConnectionManager.isWindowMagnifierEnabled(TEST_DISPLAY))
                .isFalse();
        assertThat(mMagnificationConnectionManager.isWindowMagnifierEnabled(TEST_DISPLAY_2))
                .isTrue();
    }

    @Test
    public void onScreenOff_windowMagnifierIsEnabled_removeButtonAndDisableWindowMagnification()
            throws RemoteException {
        mMagnificationConnectionManager.requestConnection(true);
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 2.5f, NaN, NaN);

        mMagnificationConnectionManager.mScreenStateReceiver.onReceive(mContext,
                new Intent(Intent.ACTION_SCREEN_OFF));

        verify(mMockConnection.getConnection()).removeMagnificationButton(TEST_DISPLAY);
        verify(mMockConnection.getConnection()).disableWindowMagnification(TEST_DISPLAY, null);
        assertThat(mMagnificationConnectionManager.isWindowMagnifierEnabled(TEST_DISPLAY))
                .isFalse();
    }

    @Test
    public void centerGetter_enabledOnTestDisplay_expectedValues() {
        mMagnificationConnectionManager.requestConnection(true);
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3f, 100f, 200f);

        assertThat(mMagnificationConnectionManager.getCenterX(TEST_DISPLAY)).isEqualTo(100f);
        assertThat(mMagnificationConnectionManager.getCenterY(TEST_DISPLAY)).isEqualTo(200f);
    }

    @Test
    public void centerGetter_enabledOnTestDisplayWindowAtCenter_expectedValues()
            throws RemoteException {
        mMagnificationConnectionManager.requestConnection(true);
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3f,
                100f, 200f, MagnificationConnectionManager.WINDOW_POSITION_AT_CENTER);

        assertThat(mMagnificationConnectionManager.getCenterX(TEST_DISPLAY)).isEqualTo(100f);
        assertThat(mMagnificationConnectionManager.getCenterY(TEST_DISPLAY)).isEqualTo(200f);

        verify(mMockConnection.getConnection()).enableWindowMagnification(eq(TEST_DISPLAY), eq(3f),
                eq(100f), eq(200f), eq(0f), eq(0f), notNull());
    }

    @Test
    public void centerGetter_enabledOnTestDisplayWindowAtLeftTop_expectedValues()
            throws RemoteException {
        mMagnificationConnectionManager.requestConnection(true);
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3f,
                100f, 200f, MagnificationConnectionManager.WINDOW_POSITION_AT_TOP_LEFT);

        assertThat(mMagnificationConnectionManager.getCenterX(TEST_DISPLAY)).isEqualTo(100f);
        assertThat(mMagnificationConnectionManager.getCenterY(TEST_DISPLAY)).isEqualTo(200f);

        verify(mMockConnection.getConnection()).enableWindowMagnification(eq(TEST_DISPLAY), eq(3f),
                eq(100f), eq(200f), eq(-1f), eq(-1f), notNull());
    }

    @Test
    public void magnifierGetters_disabled_expectedValues() {
        mMagnificationConnectionManager.requestConnection(true);
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3f,
                100f, 200f, MagnificationConnectionManager.WINDOW_POSITION_AT_CENTER);

        mMagnificationConnectionManager.disableWindowMagnification(TEST_DISPLAY, false);

        assertThat(mMagnificationConnectionManager.getScale(TEST_DISPLAY)).isEqualTo(1f);
        assertThat(mMagnificationConnectionManager.getCenterX(TEST_DISPLAY)).isNaN();
        assertThat(mMagnificationConnectionManager.getCenterY(TEST_DISPLAY)).isNaN();
        final Region bounds = new Region();
        mMagnificationConnectionManager.getMagnificationSourceBounds(TEST_DISPLAY, bounds);
        assertThat(bounds.isEmpty()).isTrue();
    }

    @Test
    public void onDisplayRemoved_enabledOnTestDisplay_disabled() {
        mMagnificationConnectionManager.requestConnection(true);
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3f, 100f, 200f);

        mMagnificationConnectionManager.onDisplayRemoved(TEST_DISPLAY);

        assertThat(mMagnificationConnectionManager.isWindowMagnifierEnabled(TEST_DISPLAY))
                .isFalse();
    }

    @Test
    public void onWindowMagnificationActivationState_magnifierEnabled_notifyActivatedState() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, NaN, NaN);

        verify(mMockCallback).onWindowMagnificationActivationState(TEST_DISPLAY, true);
    }

    @Test
    public void onWindowMagnificationActivationState_magnifierDisabled_notifyDeactivatedState() {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, 3.0f, NaN, NaN);
        mMagnificationConnectionManager.disableWindowMagnification(TEST_DISPLAY, false);

        verify(mMockCallback).onWindowMagnificationActivationState(TEST_DISPLAY, false);

        Mockito.reset(mMockCallback);
        mMagnificationConnectionManager.disableWindowMagnification(TEST_DISPLAY, false);

        verify(mMockCallback, never()).onWindowMagnificationActivationState(eq(TEST_DISPLAY),
                anyBoolean());
    }

    @Test
    public void onFullscreenMagnificationActivationChanged_hasConnection_notifyActivatedState()
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());

        mMagnificationConnectionManager
                .onFullscreenMagnificationActivationChanged(TEST_DISPLAY, /* activated= */ true);

        verify(mMockConnection.getConnection())
                .onFullscreenMagnificationActivationChanged(eq(TEST_DISPLAY), eq(true));
    }

    @Test
    public void requestConnection_systemUser_isVisibleBackgroundUser_throwsNoException() {
        when(mMockUserManagerInternal.isVisibleBackgroundFullUser(
                USER_SYSTEM)).thenReturn(true);

        mMagnificationConnectionManager.requestConnection(true, USER_SYSTEM);
    }

    private MotionEvent generatePointersDownEvent(PointF[] pointersLocation) {
        final int len = pointersLocation.length;

        final MotionEvent.PointerProperties[] pp = new MotionEvent.PointerProperties[len];
        for (int i = 0; i < len; i++) {
            MotionEvent.PointerProperties pointerProperty = new MotionEvent.PointerProperties();
            pointerProperty.id = i;
            pointerProperty.toolType = MotionEvent.TOOL_TYPE_FINGER;
            pp[i] = pointerProperty;
        }

        final MotionEvent.PointerCoords[] pc = new MotionEvent.PointerCoords[len];
        for (int i = 0; i < len; i++) {
            MotionEvent.PointerCoords pointerCoord = new MotionEvent.PointerCoords();
            pointerCoord.x = pointersLocation[i].x;
            pointerCoord.y = pointersLocation[i].y;
            pc[i] = pointerCoord;
        }

        return MotionEvent.obtain(
                /* downTime */ SystemClock.uptimeMillis(),
                /* eventTime */ SystemClock.uptimeMillis(),
                /* action */ MotionEvent.ACTION_POINTER_DOWN,
                /* pointerCount */ pc.length,
                /* pointerProperties */ pp,
                /* pointerCoords */ pc,
                /* metaState */ 0,
                /* buttonState */ 0,
                /* xPrecision */ 1.0f,
                /* yPrecision */ 1.0f,
                /* deviceId */ 0,
                /* edgeFlags */ 0,
                /* source */ InputDevice.SOURCE_TOUCHSCREEN,
                /* flags */ 0);
    }

    @Test
    public void imeRegionContains_magnifierOff_insideRegion_returnsTrue() {
        mMagnificationConnectionManager.onImeRegionChanged(TEST_DISPLAY,
                new Region(0, 0, 100, 100));

        assertThat(mMagnificationConnectionManager.imeRegionContains(TEST_DISPLAY, 50, 50))
                .isTrue();
    }

    @Test
    public void imeRegionContains_magnifierOff_outsideRegion_returnsFalse() {
        mMagnificationConnectionManager.onImeRegionChanged(TEST_DISPLAY,
                new Region(0, 0, 100, 100));

        assertThat(mMagnificationConnectionManager.imeRegionContains(TEST_DISPLAY, 150, 150))
                .isFalse();
    }

    @Test
    public void imeRegionContains_magnifierOn_insideBounds_insideRegion_returnsTrue()
            throws RemoteException {
        setupMagnificationEnvironment(
                /* scale= */ 2.0f,
                /* windowBounds= */ new Rect(0, 0, 100, 100),
                /* sourceBounds= */ new Rect(0, 0, 50, 50)
        );
        mMagnificationConnectionManager.onImeRegionChanged(TEST_DISPLAY,
                new Region(0, 0, 25, 25));

        // Tapping the window point (40, 40)
        // unmagnifiedX = (40 - 50) / 2.0 + 25 = 20
        // unmagnifiedY = (40 - 50) / 2.0 + 25 = 20
        // The mapped point (20, 20) is INSIDE the IME region (0, 0, 25, 25).
        assertThat(mMagnificationConnectionManager.imeRegionContains(TEST_DISPLAY, 40, 40))
                .isTrue();
    }

    @Test
    public void imeRegionContains_magnifierOn_insideBounds_outsideRegion_returnsFalse()
            throws RemoteException {
        setupMagnificationEnvironment(
                /* scale= */ 2.0f,
                /* windowBounds= */ new Rect(0, 0, 100, 100),
                /* sourceBounds= */ new Rect(0, 0, 50, 50)
        );
        mMagnificationConnectionManager.onImeRegionChanged(TEST_DISPLAY,
                new Region(0, 0, 25, 25));

        // Tapping the window point (80, 80)
        // unmagnifiedX = (80 - 50) / 2.0 + 25 = 40
        // unmagnifiedY = (80 - 50) / 2.0 + 25 = 40
        // The mapped point (40, 40) is OUTSIDE the IME region (0, 0, 25, 25).
        assertThat(mMagnificationConnectionManager.imeRegionContains(TEST_DISPLAY, 80, 80))
                .isFalse();
    }

    @Test
    public void imeRegionContains_magnifierOn_outsideBounds_insideRegion_returnsTrue()
            throws RemoteException {
        setupMagnificationEnvironment(
                /* scale= */ 2.0f,
                /* windowBounds= */ new Rect(300, 300, 400, 400),
                /* sourceBounds= */ new Rect(325, 325, 375, 375)
        );
        mMagnificationConnectionManager.onImeRegionChanged(TEST_DISPLAY,
                new Region(0, 0, 50, 50));

        assertThat(mMagnificationConnectionManager.imeRegionContains(TEST_DISPLAY, 45, 45))
                .isTrue();
    }

    @Test
    public void imeRegionContains_magnifierOn_outsideBounds_outsideRegion_returnsFalse()
            throws RemoteException {
        setupMagnificationEnvironment(
                /* scale= */ 2.0f,
                /* windowBounds= */ new Rect(300, 300, 400, 400),
                /* sourceBounds= */ new Rect(325, 325, 375, 375)
        );
        mMagnificationConnectionManager.onImeRegionChanged(TEST_DISPLAY,
                new Region(0, 0, 50, 50));

        assertThat(mMagnificationConnectionManager.imeRegionContains(TEST_DISPLAY, 100, 100))
                .isFalse();
    }

    // NavBar Region Tests
    @Test
    public void navBarRegionContains_magnifierOff_insideRegion_returnsTrue() {
        mMagnificationConnectionManager.onNavBarPanelRegionChanged(TEST_DISPLAY,
                new Region(0, 0, 100, 100));

        assertThat(mMagnificationConnectionManager.navBarRegionContains(TEST_DISPLAY, 50, 50))
                .isTrue();
    }

    @Test
    public void navBarRegionContains_magnifierOff_outsideRegion_returnsFalse() {
        mMagnificationConnectionManager.onNavBarPanelRegionChanged(TEST_DISPLAY,
                new Region(0, 0, 100, 100));

        assertThat(mMagnificationConnectionManager.navBarRegionContains(TEST_DISPLAY, 150, 150))
                .isFalse();
    }

    @Test
    public void navBarRegionContains_magnifierOn_insideBounds_insideRegion_returnsTrue()
            throws RemoteException {
        setupMagnificationEnvironment(
                /* scale= */ 2.0f,
                /* windowBounds= */ new Rect(0, 0, 100, 100),
                /* sourceBounds= */ new Rect(0, 0, 50, 50)
        );
        mMagnificationConnectionManager.onNavBarPanelRegionChanged(TEST_DISPLAY,
                new Region(0, 0, 25, 25));

        // Tapping the window point (40, 40)
        // unmagnifiedX = (40 - 50) / 2.0 + 25 = 20
        // unmagnifiedY = (40 - 50) / 2.0 + 25 = 20
        // The mapped point (20, 20) is INSIDE the Nav bar region (0, 0, 25, 25).
        assertThat(mMagnificationConnectionManager.navBarRegionContains(TEST_DISPLAY, 40, 40))
                .isTrue();
    }

    @Test
    public void navBarRegionContains_magnifierOn_insideBounds_outsideRegion_returnsFalse()
            throws RemoteException {
        setupMagnificationEnvironment(
                /* scale= */ 2.0f,
                /* windowBounds= */ new Rect(0, 0, 100, 100),
                /* sourceBounds= */ new Rect(0, 0, 50, 50)
        );
        mMagnificationConnectionManager.onNavBarPanelRegionChanged(TEST_DISPLAY,
                new Region(0, 0, 25, 25));

        // Tapping the window point (80, 80)
        // unmagnifiedX = (80 - 50) / 2.0 + 25 = 40
        // unmagnifiedY = (80 - 50) / 2.0 + 25 = 40
        // The mapped point (40, 40) is OUTSIDE the nav bar region (0, 0, 25, 25).
        assertThat(mMagnificationConnectionManager.navBarRegionContains(TEST_DISPLAY, 80, 80))
                .isFalse();
    }

    @Test
    public void navBarRegionContains_magnifierOn_outsideBounds_insideRegion_returnsTrue()
            throws RemoteException {
        setupMagnificationEnvironment(
                /* scale= */ 2.0f,
                /* windowBounds= */ new Rect(300, 300, 400, 400),
                /* sourceBounds= */ new Rect(325, 325, 375, 375)
        );
        mMagnificationConnectionManager.onNavBarPanelRegionChanged(TEST_DISPLAY,
                new Region(0, 0, 50, 50));

        assertThat(mMagnificationConnectionManager.navBarRegionContains(TEST_DISPLAY, 45, 45))
                .isTrue();
    }

    @Test
    public void navBarRegionContains_magnifierOn_outsideBounds_outsideRegion_returnsFalse()
            throws RemoteException {
        setupMagnificationEnvironment(
                /* scale= */ 2.0f,
                /* windowBounds= */ new Rect(300, 300, 400, 400),
                /* sourceBounds= */ new Rect(325, 325, 375, 375)
        );
        mMagnificationConnectionManager.onNavBarPanelRegionChanged(TEST_DISPLAY,
                new Region(0, 0, 50, 50));

        assertThat(mMagnificationConnectionManager.navBarRegionContains(TEST_DISPLAY, 100, 100))
                .isFalse();
    }

    private void setupMagnificationEnvironment(float scale, Rect windowBounds, Rect sourceBounds)
            throws RemoteException {
        mMagnificationConnectionManager.setConnection(mMockConnection.getConnection());
        mMagnificationConnectionManager.enableWindowMagnification(TEST_DISPLAY, scale,
                windowBounds.centerX(), windowBounds.centerY());
        mMockConnection.getConnectionCallback().onWindowMagnifierBoundsChanged(
                TEST_DISPLAY, windowBounds);
        mMockConnection.getConnectionCallback().onSourceBoundsChanged(TEST_DISPLAY, sourceBounds);
    }

    private Rect requestRectOnScreen(
            MagnificationConnectionManager manager, int displayId, boolean inBounds, int source) {
        final Region curRegion = new Region();
        manager.getMagnificationSourceBounds(displayId, curRegion);
        final Rect requestedRect = curRegion.getBounds();
        if (inBounds) {
            requestedRect.inset(-10, -10);
        } else {
            requestedRect.offsetTo(requestedRect.right + 10, requestedRect.bottom + 10);
        }
        manager.onRectangleOnScreenRequested(displayId,
                requestedRect.left, requestedRect.top, requestedRect.right, requestedRect.bottom,
                source);
        return requestedRect;
    }
}
