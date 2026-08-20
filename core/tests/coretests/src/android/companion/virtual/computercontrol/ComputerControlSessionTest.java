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

package android.companion.virtual.computercontrol;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.testng.Assert.assertThrows;

import android.companion.virtual.computercontrol.ComputerControlSession.InteractionException;
import android.companion.virtual.computercontrol.ComputerControlSession.ScreenshotException;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Canvas;
import android.media.Image;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ICancellationSignal;
import android.os.OutcomeReceiver;
import android.os.RemoteException;
import android.os.SystemClock;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.Size;
import android.view.Surface;
import android.view.accessibility.AccessibilityDisplayProxy;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;

import java.time.Duration;
import java.util.concurrent.Executor;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
public class ComputerControlSessionTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final int DISPLAY_ID = 42;
    private static final int WIDTH = 1920;
    private static final int HEIGHT = 1080;
    private static final int FRAME_PROCESSING_DELAY_MS = 100;
    private static final String TARGET_PACKAGE = "com.android.foo";
    private static final String TARGET_CLASS = "com.android.foo.FooActivity";

    @Mock
    private IComputerControlSession mMockSession;
    @Mock
    private IInteractiveMirror mMockInteractiveMirror;
    @Mock
    private Runnable mMockOnClosedRunnable;
    @Mock
    private ComputerControlSession.StabilityListener mMockStabilityListener;
    @Mock
    private ICancellationSignal mCancellationSignal;
    @Mock
    private OutcomeReceiver<Void, InteractionException> mOutcomeReceiver;

    @Captor
    private ArgumentCaptor<AccessibilityDisplayProxy> mProxyCaptor;
    @Captor
    private ArgumentCaptor<Surface> mSurfaceCaptor;
    @Captor
    private ArgumentCaptor<IComputerControlLifecycleCallback> mLifecycleCaptor;
    @Captor
    private ArgumentCaptor<IComputerControlSession.IInteractionResultReceiver>
            mResultReceiverCaptor;

    private ComputerControlSession mSession;
    private IComputerControlLifecycleCallback mLifecycle;
    private Surface mSurface;

    private AutoCloseable mMockitoSession;

    private final Executor mExecutor = new TestExecutor();

    @Before
    public void setUp() throws RemoteException {
        mMockitoSession = MockitoAnnotations.openMocks(this);

        mSession = new ComputerControlSession(DISPLAY_ID, WIDTH, HEIGHT, mMockSession,
                mMockOnClosedRunnable);

        // Capture session initialization args from constructor.
        verify(mMockSession).initialize(mLifecycleCaptor.capture(), mSurfaceCaptor.capture());
        mLifecycle = mLifecycleCaptor.getValue();
        assertThat(mLifecycle).isNotNull();
        mSurface = mSurfaceCaptor.getValue();
        assertThat(mSurface).isNotNull();
        clearInvocations(mMockSession);
    }

    @After
    public void tearDown() throws Exception {
        mMockitoSession.close();
    }

    @Test
    public void performAction_performsAction() throws RemoteException {
        mSession.performAction(ComputerControlSession.ACTION_GO_BACK, null, mExecutor,
                mOutcomeReceiver);
        verify(mMockSession).performAction(eq(ComputerControlSession.ACTION_GO_BACK),
                mResultReceiverCaptor.capture());

        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);
        verify(mOutcomeReceiver).onResult(null);
    }

    @Test
    public void insertText_insertsText() throws RemoteException {
        mSession.insertText("text", true, true, null, null, null);
        verify(mMockSession).insertText(eq("text"), eq(true), eq(true), any());
    }

    @Test
    public void insertText_withOutcomeReceiver_success() throws RemoteException {
        mSession.insertText("text", true, true, null, Runnable::run, mOutcomeReceiver);
        verify(mMockSession).insertText(eq("text"), eq(true), eq(true),
                mResultReceiverCaptor.capture());

        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);
        verify(mOutcomeReceiver).onResult(null);
    }

    @Test
    public void insertText_withOutcomeReceiver_error() throws RemoteException {
        mSession.insertText("text", true, true, null, Runnable::run, mOutcomeReceiver);
        verify(mMockSession).insertText(eq("text"), eq(true), eq(true),
                mResultReceiverCaptor.capture());

        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.FAILED);
        verify(mOutcomeReceiver).onError(
                argThat(e -> e.getErrorCode() == InteractionException.ERROR_FAILED));
    }

    @Test
    public void insertText_withCancellationSignal_cancels() throws RemoteException {
        when(mMockSession.insertText(any(), anyBoolean(), anyBoolean(), any()))
                .thenReturn(mCancellationSignal);

        CancellationSignal localSignal = new CancellationSignal();
        mSession.insertText("text", true, true, localSignal, Runnable::run, mOutcomeReceiver);
        verify(mMockSession).insertText(eq("text"), eq(true), eq(true), any());

        localSignal.cancel();
        verify(mCancellationSignal).cancel();
    }

    @Test
    public void createInteractiveMirror_returns() throws RemoteException {
        when(mMockSession.createInteractiveMirror(any(), any()))
                .thenReturn(mMockInteractiveMirror);
        InteractiveMirror mirror = mSession.createInteractiveMirror(null);
        assertThat(mirror).isNotNull();
    }

    @Test
    public void getDisplaySize_returns() {
        assertThat(mSession.getDisplaySize()).isEqualTo(new Size(WIDTH, HEIGHT));
    }

    @Test
    public void close_closesSession() throws RemoteException {
        mSession.close();
        verify(mMockSession).close();
    }

    @Test
    public void launchApplication_launchesApplication() throws RemoteException {
        mSession.launchApplication(TARGET_PACKAGE);
        verify(mMockSession).launchApplication(TARGET_PACKAGE, null);
    }

    @Test
    public void launchApplication_withComponentName_launchesApplication() throws RemoteException {
        mSession.launchApplication(new ComponentName(TARGET_PACKAGE, TARGET_CLASS));
        verify(mMockSession).launchApplication(TARGET_PACKAGE, TARGET_CLASS);
    }

    @Test
    public void startActivity_startsActivityWithIntent()
            throws RemoteException {
        Intent intent = new Intent(Intent.ACTION_MAIN).setPackage(TARGET_PACKAGE);
        mSession.startActivity(intent, null, null, mExecutor, mOutcomeReceiver);
        verify(mMockSession).startActivity(eq(intent), eq(null), mResultReceiverCaptor.capture());

        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);
        verify(mOutcomeReceiver).onResult(null);
    }

    @Test
    public void startShortcut_startsShortcut() throws RemoteException {
        Bundle options = new Bundle();
        mSession.startShortcut(TARGET_PACKAGE, "shortcut_id", options, null, mExecutor,
                mOutcomeReceiver);
        verify(mMockSession).startShortcut(eq(TARGET_PACKAGE), eq("shortcut_id"), eq(options),
                mResultReceiverCaptor.capture());

        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);
        verify(mOutcomeReceiver).onResult(null);
    }

    @Test
    public void handOverApplications_handsOverApplications() throws RemoteException {
        mSession.handOverApplications(null, mExecutor, mOutcomeReceiver);
        verify(mMockSession).handOverApplications(mResultReceiverCaptor.capture());

        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);
        verify(mOutcomeReceiver).onResult(null);
    }

    @Test
    public void tap_taps() throws RemoteException {
        mSession.tap(1, 2, null, mExecutor, mOutcomeReceiver);
        verify(mMockSession).tap(eq(1), eq(2), mResultReceiverCaptor.capture());

        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);
        verify(mOutcomeReceiver).onResult(null);
    }

    @Test
    public void tapNotInRange_throws() {
        // Negative coordinates
        assertThrows(IllegalArgumentException.class,
                () -> mSession.tap(-1, 2, null, mExecutor, mOutcomeReceiver));
        assertThrows(IllegalArgumentException.class,
                () -> mSession.tap(1, -2, null, mExecutor, mOutcomeReceiver));

        // Coordinates outside of display bounds
        assertThrows(IllegalArgumentException.class,
                () -> mSession.tap(WIDTH, 2, null, mExecutor, mOutcomeReceiver));
        assertThrows(IllegalArgumentException.class,
                () -> mSession.tap(1, HEIGHT, null, mExecutor, mOutcomeReceiver));
    }

    @Test
    public void tap_atBounds_succeeds() throws RemoteException {
        // Top-left corner
        mSession.tap(0, 0, null, mExecutor, mOutcomeReceiver);
        verify(mMockSession).tap(eq(0), eq(0), mResultReceiverCaptor.capture());
        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);
        verify(mOutcomeReceiver).onResult(null);

        clearInvocations(mMockSession, mOutcomeReceiver);

        // Bottom-right corner
        mSession.tap(WIDTH - 1, HEIGHT - 1, null, mExecutor, mOutcomeReceiver);
        verify(mMockSession).tap(eq(WIDTH - 1), eq(HEIGHT - 1), mResultReceiverCaptor.capture());
        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);
        verify(mOutcomeReceiver).onResult(null);
    }

    @Test
    public void swipe_swipes() throws RemoteException {
        mSession.swipe(1, 2, 3, 4, null, null, null);
        verify(mMockSession).swipe(eq(1), eq(2), eq(3), eq(4), any());
    }

    @Test
    public void swipe_withOutcomeReceiver_success() throws RemoteException {
        mSession.swipe(1, 2, 3, 4, null, Runnable::run, mOutcomeReceiver);
        verify(mMockSession).swipe(eq(1), eq(2), eq(3), eq(4), mResultReceiverCaptor.capture());

        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);
        verify(mOutcomeReceiver).onResult(null);
    }

    @Test
    public void swipe_withOutcomeReceiver_error() throws RemoteException {
        mSession.swipe(1, 2, 3, 4, null, Runnable::run, mOutcomeReceiver);
        verify(mMockSession).swipe(eq(1), eq(2), eq(3), eq(4), mResultReceiverCaptor.capture());

        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.CANCELLED);
        verify(mOutcomeReceiver).onError(
                argThat(e -> e.getErrorCode() == InteractionException.ERROR_CANCELED));
    }

    @Test
    public void swipe_withCancellationSignal_cancels() throws RemoteException {
        when(mMockSession.swipe(anyInt(), anyInt(), anyInt(), anyInt(), any()))
                .thenReturn(mCancellationSignal);

        CancellationSignal localSignal = new CancellationSignal();
        mSession.swipe(1, 2, 3, 4, localSignal, Runnable::run, mOutcomeReceiver);
        verify(mMockSession).swipe(eq(1), eq(2), eq(3), eq(4), any());

        localSignal.cancel();
        verify(mCancellationSignal).cancel();
    }

    @Test
    public void swipeNotInRange_throws() {
        // Negative coordinates
        assertThrows(IllegalArgumentException.class,
                () -> mSession.swipe(-1, 2, 3, 4, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> mSession.swipe(1, -2, 3, 4, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> mSession.swipe(1, 2, -3, 4, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> mSession.swipe(1, 2, 3, -4, null, null, null));

        // Coordinates outside of display bounds
        assertThrows(IllegalArgumentException.class,
                () -> mSession.swipe(WIDTH, 2, 3, 4, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> mSession.swipe(1, HEIGHT, 3, 4, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> mSession.swipe(1, 2, WIDTH, 4, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> mSession.swipe(1, 2, 3, HEIGHT, null, null, null));
    }

    @Test
    public void swipe_atBounds_succeeds() throws RemoteException {
        // Swipe from top-left to bottom-right
        mSession.swipe(0, 0, WIDTH - 1, HEIGHT - 1, null, null, null);
        verify(mMockSession).swipe(eq(0), eq(0), eq(WIDTH - 1), eq(HEIGHT - 1), any());
    }

    @Test
    public void longPress_longPresses() throws RemoteException {
        mSession.longPress(1, 2, null, null, null);
        verify(mMockSession).longPress(eq(1), eq(2), any());
    }

    @Test
    public void longPress_withOutcomeReceiver_success() throws RemoteException {
        mSession.longPress(1, 2, null, Runnable::run, mOutcomeReceiver);
        verify(mMockSession).longPress(eq(1), eq(2), mResultReceiverCaptor.capture());

        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);
        verify(mOutcomeReceiver).onResult(null);
    }

    @Test
    public void longPress_withOutcomeReceiver_error() throws RemoteException {
        mSession.longPress(1, 2, null, Runnable::run, mOutcomeReceiver);
        verify(mMockSession).longPress(eq(1), eq(2), mResultReceiverCaptor.capture());

        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.FAILED);
        verify(mOutcomeReceiver).onError(
                argThat(e -> e.getErrorCode() == InteractionException.ERROR_FAILED));
    }

    @Test
    public void longPress_withCancellationSignal_cancels() throws RemoteException {
        when(mMockSession.longPress(anyInt(), anyInt(), any()))
                .thenReturn(mCancellationSignal);

        CancellationSignal localSignal = new CancellationSignal();
        mSession.longPress(1, 2, localSignal, Runnable::run, mOutcomeReceiver);
        verify(mMockSession).longPress(eq(1), eq(2), any());

        localSignal.cancel();
        verify(mCancellationSignal).cancel();
    }

    @Test
    public void longPressNotInRange_throws() {
        // Negative coordinates
        assertThrows(IllegalArgumentException.class,
                () -> mSession.longPress(-1, 2, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> mSession.longPress(1, -2, null, null, null));

        // Coordinates outside of display bounds
        assertThrows(IllegalArgumentException.class,
                () -> mSession.longPress(WIDTH, 2, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> mSession.longPress(1, HEIGHT, null, null, null));
    }

    @Test
    public void longPress_atBounds_succeeds() throws RemoteException {
        // Top-left corner
        mSession.longPress(0, 0, null, null, null);
        verify(mMockSession).longPress(eq(0), eq(0), any());

        // Bottom-right corner
        mSession.longPress(WIDTH - 1, HEIGHT - 1, null, null, null);
        verify(mMockSession).longPress(eq(WIDTH - 1), eq(HEIGHT - 1), any());
    }

    @Test
    public void setLifecycleCallback_providesLifecycleCallbacks() throws RemoteException {
        ComputerControlSession.LifecycleCallback mockCallback = Mockito.mock(
                ComputerControlSession.LifecycleCallback.class);

        mSession.setLifecycleCallback(mExecutor, mockCallback);

        mLifecycle.onClosed(123);
        verify(mockCallback).onClosed(eq(123));
        verify(mMockOnClosedRunnable).run();
    }

    @Test
    public void attachNotificationInfo_attachesNotificationInfo() throws RemoteException {
        final int notificationId = 5;
        final String notificationTag = "hello";
        mSession.attachNotificationInfo(notificationId, notificationTag);
        verify(mMockSession).attachNotificationInfo(eq(notificationId), eq(notificationTag));
    }

    @Test
    public void clearLifecycleCallback_stopsLifecycleCallbacks() throws RemoteException {
        ComputerControlSession.LifecycleCallback mockCallback = Mockito.mock(
                ComputerControlSession.LifecycleCallback.class);
        mSession.setLifecycleCallback(mExecutor, mockCallback);

        mSession.clearLifecycleCallback();

        mLifecycle.onClosed(123);
        verify(mockCallback, never()).onClosed(anyInt());
        verify(mMockOnClosedRunnable).run();
    }



    @Test
    public void setStabilityListener_nullDuration_throwsException() {
        // Verifies that passing a null duration throws a NullPointerException, as expected from
        // the Objects.requireNonNull check.
        assertThrows(NullPointerException.class,
                () -> mSession.setStabilityListener(null, mExecutor, mMockStabilityListener));
    }

    @Test
    public void setStabilityListener_nullExecutor_throwsException() {
        // Verifies that passing a null executor throws a NullPointerException.
        assertThrows(NullPointerException.class,
                () -> mSession.setStabilityListener(
                        Duration.ofMillis(500), null, mMockStabilityListener));
    }

    @Test
    public void setStabilityListener_nullListener_throwsException() {
        // Verifies that passing a null listener throws a NullPointerException.
        assertThrows(NullPointerException.class,
                () -> mSession.setStabilityListener(Duration.ofMillis(500), mExecutor, null));
    }

    @Test
    public void setStabilityListener_calledTwice_throwsException() {
        // Sets a listener successfully.
        mSession.setStabilityListener(Duration.ofMillis(500), mExecutor, mMockStabilityListener);

        // Verifies that attempting to set another listener throws an IllegalStateException.
        assertThrows(IllegalStateException.class,
                () -> mSession.setStabilityListener(
                        Duration.ofMillis(500), mExecutor, mMockStabilityListener));
    }

    @Test
    public void clearStabilityListener_withoutListener_throwsException() {
        // Verifies that attempting to clear a listener when none has been set throws an
        // IllegalStateException.
        assertThrows(IllegalStateException.class, () -> mSession.clearStabilityListener());
    }

    @Test
    public void setStabilityListener_afterSessionClosed_isNoOp() throws RemoteException {
        mLifecycle.onClosed(ComputerControlSession.CLOSE_REASON_CALLER_INITIATED);
        // This should not throw any exception or perform any action.
        mSession.setStabilityListener(Duration.ofMillis(500), mExecutor, mMockStabilityListener);
    }

    @Test
    public void clearStabilityListener_afterSessionClosed_isNoOp() throws RemoteException {
        mLifecycle.onClosed(ComputerControlSession.CLOSE_REASON_CALLER_INITIATED);
        // This should not throw any exception or perform any action.
        mSession.clearStabilityListener();
    }

    @Test
    public void requestScreenshot_sessionActive_succeeds() throws RemoteException {
        var callback = Mockito.mock(ScreenshotCallback.class);
        mLifecycle.onActive();

        mSession.requestScreenshot(mExecutor, callback, null);

        verify(mMockSession).requestScreenshot(mResultReceiverCaptor.capture());
        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);

        verify(mMockSession, never()).notifyScreenshotResult();
        verifyNoInteractions(callback);
    }

    @Test
    public void requestScreenshot_sessionBlocked_succeeds() throws RemoteException {
        var callback = Mockito.mock(ScreenshotCallback.class);
        mLifecycle.onBlocked(ComputerControlSession.BLOCK_REASON_UNKNOWN, "ABC");

        mSession.requestScreenshot(mExecutor, callback, null);

        verify(mMockSession).requestScreenshot(mResultReceiverCaptor.capture());
        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);

        drawFrame(mSurface);

        verify(callback, timeout(FRAME_PROCESSING_DELAY_MS)).onResult(notNull());
        verify(mMockSession).notifyScreenshotResult();
    }

    @Test
    public void requestScreenshot_sessionClosed_fails() throws RemoteException {
        var callback = Mockito.mock(ScreenshotCallback.class);
        mSession.close();
        mLifecycle.onClosed(ComputerControlSession.CLOSE_REASON_CALLER_INITIATED);

        mSession.requestScreenshot(mExecutor, callback, null);

        verify(mMockSession, never()).requestScreenshot(any());
        verify(mMockSession, never()).notifyScreenshotResult();
        verify(callback).onError(withCode(ScreenshotException.ERROR_PROHIBITED));
    }

    @Test
    public void requestScreenshot_remoteRequestFails_fails() throws RemoteException {
        mLifecycle.onActive();

        var callback = Mockito.mock(ScreenshotCallback.class);
        mSession.requestScreenshot(mExecutor, callback, null);

        verify(mMockSession).requestScreenshot(mResultReceiverCaptor.capture());
        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.FAILED);
        verify(mMockSession, never()).notifyScreenshotResult();
        verify(callback).onError(withCode(ScreenshotException.ERROR_INTERNAL));
    }

    @Test
    public void requestScreenshot_remoteRequestSucceeds_callbackPending() throws RemoteException {
        mLifecycle.onActive();

        var callback = Mockito.mock(ScreenshotCallback.class);
        mSession.requestScreenshot(mExecutor, callback, null);

        verify(mMockSession).requestScreenshot(any());
        verify(mMockSession, never()).notifyScreenshotResult();
        verifyNoInteractions(callback);
    }

    @Test
    public void requestScreenshot_concurrentRequests_fails() throws RemoteException {
        mLifecycle.onActive();

        var callback1 = Mockito.mock(ScreenshotCallback.class);
        mSession.requestScreenshot(mExecutor, callback1, null);

        var callback2 = Mockito.mock(ScreenshotCallback.class);
        mSession.requestScreenshot(mExecutor, callback2, null);

        verifyNoInteractions(callback1);
        verify(callback2).onError(withCode(ScreenshotException.ERROR_DUPLICATE_REQUEST));
        verify(mMockSession, times(1)).requestScreenshot(any());
        verify(mMockSession, never()).notifyScreenshotResult();
    }

    @Test
    public void requestScreenshot_remoteException_fails() throws RemoteException {
        mLifecycle.onActive();
        doThrow(new RemoteException()).when(mMockSession).requestScreenshot(any());
        var callback = Mockito.mock(ScreenshotCallback.class);

        mSession.requestScreenshot(mExecutor, callback, null);

        verify(callback).onError(withCode(ScreenshotException.ERROR_REMOTE));
        verify(mMockSession, never()).notifyScreenshotResult();
    }

    @Test
    public void requestScreenshot_imageAvailable_succeeds() throws Exception {
        mLifecycle.onActive();
        var callback = Mockito.mock(ScreenshotCallback.class);

        mSession.requestScreenshot(mExecutor, callback, null);

        verify(mMockSession).requestScreenshot(mResultReceiverCaptor.capture());
        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);

        drawFrame(mSurface);

        verify(callback, timeout(FRAME_PROCESSING_DELAY_MS)).onResult(notNull());
        verify(mMockSession).notifyScreenshotResult();
    }

    @Test
    public void requestScreenshot_remoteRequestRacesImageAvailable_succeeds()
            throws RemoteException {
        mLifecycle.onActive();
        doAnswer((inv) -> {
            IComputerControlSession.IInteractionResultReceiver receiver = inv.getArgument(0);
            drawFrame(mSurface);
            SystemClock.sleep(FRAME_PROCESSING_DELAY_MS);
            receiver.onInteractionResult(
                    IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);
            return null;
        }).when(mMockSession).requestScreenshot(any());

        var callback = Mockito.mock(ScreenshotCallback.class);
        mSession.requestScreenshot(mExecutor, callback, null);

        verify(mMockSession).requestScreenshot(any());
        verify(mMockSession).notifyScreenshotResult();
        verify(callback).onResult(notNull());
    }

    @Test
    public void requestScreenshot_multipleFramesDrawn_usesLatestImage() throws Exception {
        mLifecycle.onActive();
        doAnswer((inv) -> {
            IComputerControlSession.IInteractionResultReceiver receiver = inv.getArgument(0);
            // Draw multiple frames before the remote request completes
            drawFrame(mSurface);
            SystemClock.sleep(FRAME_PROCESSING_DELAY_MS);
            drawFrame(mSurface);
            SystemClock.sleep(FRAME_PROCESSING_DELAY_MS);
            receiver.onInteractionResult(
                    IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);
            return null;
        }).when(mMockSession).requestScreenshot(any());

        var callback = Mockito.mock(ScreenshotCallback.class);
        mSession.requestScreenshot(mExecutor, callback, null);

        verify(mMockSession).requestScreenshot(any());
        verify(mMockSession).notifyScreenshotResult();
        verify(callback).onResult(notNull());
    }

    @Test
    public void requestScreenshot_failedRemoteRequestRacesImageAvailable_fails()
            throws RemoteException {
        mLifecycle.onActive();
        // Set up a situation where the remote request will fail and return false, but the
        // ImageReader still happens to get a new frame within that time.
        doAnswer((inv) -> {
            IComputerControlSession.IInteractionResultReceiver receiver = inv.getArgument(0);
            drawFrame(mSurface);
            SystemClock.sleep(FRAME_PROCESSING_DELAY_MS);
            receiver.onInteractionResult(
                    IComputerControlSession.IInteractionResultReceiver.Result.FAILED);
            return null;
        }).when(mMockSession).requestScreenshot(any());

        var callback = Mockito.mock(ScreenshotCallback.class);
        mSession.requestScreenshot(mExecutor, callback, null);

        verify(mMockSession).requestScreenshot(any());
        verify(mMockSession, never()).notifyScreenshotResult();
        verify(callback).onError(withCode(ScreenshotException.ERROR_INTERNAL));
    }

    @Test
    public void getScreenshot_returnsImage() throws Exception {
        mLifecycle.onActive();
        doAnswer(invocation -> {
            IComputerControlSession.IInteractionResultReceiver receiver = invocation.getArgument(0);
            drawFrame(mSurface);
            receiver.onInteractionResult(
                    IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);
            return null;
        }).when(mMockSession).requestScreenshot(any());

        Image image = mSession.getScreenshot();
        assertThat(image).isNotNull();
        image.close();
    }

    @Test
    public void getScreenshot_requestReturnsFalse_returnsNull() throws RemoteException {
        mLifecycle.onActive();
        doAnswer(invocation -> {
            IComputerControlSession.IInteractionResultReceiver receiver = invocation.getArgument(0);
            receiver.onInteractionResult(
                    IComputerControlSession.IInteractionResultReceiver.Result.FAILED);
            return null;
        }).when(mMockSession).requestScreenshot(any());

        Image image = mSession.getScreenshot();
        assertThat(image).isNull();
    }

    @Test
    public void requestScreenshot_canBeCancelled() throws RemoteException {
        mLifecycle.onActive();
        var callback = Mockito.mock(ScreenshotCallback.class);
        var canceller = new CancellationSignal();

        mSession.requestScreenshot(mExecutor, callback, canceller);
        canceller.cancel();

        verify(mMockSession).requestScreenshot(mResultReceiverCaptor.capture());
        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.CANCELLED);

        verify(callback, timeout(100)).onError(withCode(ScreenshotException.ERROR_CANCELED));
        verify(mMockSession, never()).notifyScreenshotResult();
    }

    @Test
    public void requestScreenshot_afterCancelledRequest_succeeds() throws RemoteException {
        mLifecycle.onActive();
        var callback = Mockito.mock(ScreenshotCallback.class);
        var canceller = new CancellationSignal();

        mSession.requestScreenshot(mExecutor, callback, canceller);
        canceller.cancel();
        verify(callback, timeout(100)).onError(withCode(ScreenshotException.ERROR_CANCELED));
        clearInvocations(callback);

        var callback2 = Mockito.mock(ScreenshotCallback.class);
        mSession.requestScreenshot(mExecutor, callback2, null);

        verify(mMockSession, times(2)).requestScreenshot(mResultReceiverCaptor.capture());
        mResultReceiverCaptor.getAllValues().get(1).onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);
        drawFrame(mSurface);

        verify(callback2, timeout(100)).onResult(notNull());
    }

    @Test
    public void requestScreenshot_withCancelledRequest_fails() throws RemoteException {
        mLifecycle.onActive();
        var callback = Mockito.mock(ScreenshotCallback.class);
        var canceller = new CancellationSignal();

        canceller.cancel();
        mSession.requestScreenshot(mExecutor, callback, canceller);
        drawFrame(mSurface);

        verify(mMockSession).requestScreenshot(mResultReceiverCaptor.capture());
        mResultReceiverCaptor.getValue().onInteractionResult(
                IComputerControlSession.IInteractionResultReceiver.Result.CANCELLED);

        verify(callback, timeout(100)).onError(withCode(ScreenshotException.ERROR_CANCELED));
        verify(mMockSession, never()).notifyScreenshotResult();
    }

    private static void drawFrame(Surface surface) {
        Canvas canvas;
        try {
            canvas = surface.lockCanvas(null);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        surface.unlockCanvasAndPost(canvas);
    }

    /** Type alias for ScreenshotCallback. */
    private interface ScreenshotCallback extends OutcomeReceiver<Image, ScreenshotException> {
    }

    /** Type alias for UiSnapshotCallback. */
    private interface UiSnapshotCallback
            extends OutcomeReceiver<ComputerControlUiSnapshot, ScreenshotException> {
    }

    /** Syntactic sugar for an error code matcher for ScreenshotExceptions. */
    private static ScreenshotException withCode(@ScreenshotException.ErrorCode int code) {
        return Mockito.argThat(exception -> exception.getErrorCode() == code);
    }

    /**
     * A mock Executor that runs the runnable immediately on the calling thread.
     */
    private static final class TestExecutor implements Executor {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    }
    @Test
    public void setStabilityListener_systemOwned_delegatesToSession() throws RemoteException {
        mSession.setStabilityListener(Duration.ofMillis(500), mExecutor, mMockStabilityListener);

        verify(mMockSession).addStabilityListener(eq(500L), any(IStabilityListener.class));
    }

    @Test
    public void clearStabilityListener_systemOwned_delegatesToSession() throws RemoteException {
        mSession.setStabilityListener(Duration.ofMillis(500), mExecutor, mMockStabilityListener);
        ArgumentCaptor<IStabilityListener> listenerCaptor =
                ArgumentCaptor.forClass(IStabilityListener.class);
        verify(mMockSession).addStabilityListener(eq(500L), listenerCaptor.capture());

        mSession.clearStabilityListener();
        verify(mMockSession).removeStabilityListener(eq(listenerCaptor.getValue()));
    }

    @Test
    public void getAccessibilityWindows_systemOwned_returnsEmptyList() {
        assertThat(mSession.getAccessibilityWindows()).isEmpty();
    }

    @Test
    public void requestUiSnapshot_systemOwned_success() throws RemoteException {
        var callback = Mockito.mock(UiSnapshotCallback.class);
        mLifecycle.onActive();

        ArgumentCaptor<IComputerControlSession.IUiSnapshotResultReceiver> receiverCaptor =
                ArgumentCaptor.forClass(IComputerControlSession.IUiSnapshotResultReceiver.class);

        mSession.requestUiSnapshot(mExecutor, callback, null);

        verify(mMockSession).requestUiSnapshot(receiverCaptor.capture());
        ComputerControlUiSnapshot snapshot = ComputerControlUiSnapshot.fromAccessibilityWindowInfos(
                java.util.Collections.emptyList());
        receiverCaptor.getValue().onUiSnapshotResult(snapshot,
                IComputerControlSession.IInteractionResultReceiver.Result.SUCCESS);

        verify(callback).onResult(eq(snapshot));
    }

    @Test
    public void requestUiSnapshot_systemOwned_failure() throws RemoteException {
        var callback = Mockito.mock(UiSnapshotCallback.class);
        mLifecycle.onActive();

        ArgumentCaptor<IComputerControlSession.IUiSnapshotResultReceiver> receiverCaptor =
                ArgumentCaptor.forClass(IComputerControlSession.IUiSnapshotResultReceiver.class);

        mSession.requestUiSnapshot(mExecutor, callback, null);

        verify(mMockSession).requestUiSnapshot(receiverCaptor.capture());
        receiverCaptor.getValue().onUiSnapshotResult(null,
                IComputerControlSession.IInteractionResultReceiver.Result.FAILED);

        verify(callback).onError(withCode(ScreenshotException.ERROR_INTERNAL));
    }

    @Test
    public void requestUiSnapshot_systemOwned_cancellation() throws RemoteException {
        var callback = Mockito.mock(UiSnapshotCallback.class);
        mLifecycle.onActive();
        var canceller = new CancellationSignal();

        ArgumentCaptor<IComputerControlSession.IUiSnapshotResultReceiver> receiverCaptor =
                ArgumentCaptor.forClass(IComputerControlSession.IUiSnapshotResultReceiver.class);

        mSession.requestUiSnapshot(mExecutor, callback, canceller);
        canceller.cancel();

        verify(mMockSession).requestUiSnapshot(receiverCaptor.capture());
        receiverCaptor.getValue().onUiSnapshotResult(null,
                IComputerControlSession.IInteractionResultReceiver.Result.FAILED);

        verify(callback).onError(withCode(ScreenshotException.ERROR_CANCELED));
    }

    @Test
    public void onImageAvailable_systemOwned_notifiesFirstFrame() throws RemoteException {
        mSession.setStabilityListener(Duration.ofMillis(500), mExecutor, mMockStabilityListener);
        drawFrame(mSurface);
        SystemClock.sleep(FRAME_PROCESSING_DELAY_MS);

        verify(mMockSession).notifyFirstFrameReceived();
    }

    @Test
    public void onImageAvailable_systemOwned_notifiesFirstFrameOnlyOnce() throws RemoteException {
        mSession.setStabilityListener(Duration.ofMillis(500), mExecutor, mMockStabilityListener);
        drawFrame(mSurface);
        SystemClock.sleep(FRAME_PROCESSING_DELAY_MS);
        drawFrame(mSurface);
        SystemClock.sleep(FRAME_PROCESSING_DELAY_MS);

        verify(mMockSession, times(1)).notifyFirstFrameReceived();
    }
}
