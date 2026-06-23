/*
 * Copyright 2026 The Android Open Source Project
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

package android.view.gesture;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.os.Binder;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.flags.Flags;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Test for the {@link GestureIntentManager} class. */
@SmallTest
@RunWith(AndroidJUnit4.class)
@Presubmit
@DisabledOnRavenwood(reason = "GestureIntentSupport missing ravenwood support, b/550457680")
public final class GestureIntentManagerTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Rule public final MockitoRule mMockitoRule = MockitoJUnit.rule();

    @Mock private IGestureIntentManager mService;
    @Mock private Consumer<GestureIntent> mListener;
    @Mock private GestureIntentDetector mDetector;

    private GestureIntentManager mManager;

    @Before
    public void setUp() throws Exception {
        when(mService.getGestureIntentSupport())
                .thenReturn(
                        new GestureIntentSupport.Builder()
                                .addSupportedActions(0, 3)
                                .build()
                                .getAidlObject());
        when(mDetector.getGestureIntentSupport())
                .thenReturn(new GestureIntentSupport.Builder().addSupportedActions(1, 2).build());
        mManager = new GestureIntentManager(mService);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testAddListener_forwardsCallbackToLocalListener() throws Exception {
        GestureIntentSubscriptionParams params =
                new GestureIntentSubscriptionParams(
                        /* windowToken= */ new Binder(),
                        /* actionsBitSet= */ 1,
                        /* displayId= */ 0);

        mManager.addGestureIntentListener(params, Runnable::run, mListener);

        ArgumentCaptor<IGestureIntentListener> captor =
                ArgumentCaptor.forClass(IGestureIntentListener.class);
        verify(mService).addGestureIntentListener(captor.capture(), eq(params.getAidlObject()));

        IGestureIntentListener remoteListener = captor.getValue();
        GestureIntent intent = new GestureIntent(1, 0);

        // Simulating the system service firing the callback
        remoteListener.onGestureIntent(intent.getAidlObject());

        // Ensure the original local listener received it
        ArgumentCaptor<GestureIntent> intentCaptor = ArgumentCaptor.forClass(GestureIntent.class);
        verify(mListener).accept(intentCaptor.capture());
        assertEquals(intent.getAction(), intentCaptor.getValue().getAction());
        assertEquals(intent.getEventTime(), intentCaptor.getValue().getEventTime());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testAddListener_reusesStubWhenUpdated() throws Exception {
        GestureIntentSubscriptionParams params1 =
                new GestureIntentSubscriptionParams(
                        /* windowToken= */ new Binder(),
                        /* actionsBitSet= */ 1,
                        /* displayId= */ 0);
        mManager.addGestureIntentListener(params1, Runnable::run, mListener);

        GestureIntentSubscriptionParams params2 =
                new GestureIntentSubscriptionParams(
                        /* windowToken= */ new Binder(),
                        /* actionsBitSet= */ 2,
                        /* displayId= */ 0);
        mManager.addGestureIntentListener(params2, Runnable::run, mListener);

        ArgumentCaptor<IGestureIntentListener> captor =
                ArgumentCaptor.forClass(IGestureIntentListener.class);
        ArgumentCaptor<AidlGestureIntentSubscriptionParams> paramCaptor =
                ArgumentCaptor.forClass(AidlGestureIntentSubscriptionParams.class);
        verify(mService, times(2))
                .addGestureIntentListener(captor.capture(), paramCaptor.capture());

        // The stub is reused and we just notify the service of the new params
        assertEquals(captor.getAllValues().get(0), captor.getAllValues().get(1));
        assertEquals(1, paramCaptor.getAllValues().get(0).actionsBitSet);
        assertEquals(2, paramCaptor.getAllValues().get(1).actionsBitSet);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testAddListener_sameParams_isNoOp() throws Exception {
        GestureIntentSubscriptionParams params =
                new GestureIntentSubscriptionParams(
                        /* windowToken= */ new Binder(),
                        /* actionsBitSet= */ 1,
                        /* displayId= */ 0);

        mManager.addGestureIntentListener(params, Runnable::run, mListener);

        Executor newExecutor = mock(Executor.class);
        mManager.addGestureIntentListener(params, newExecutor, mListener);

        // Service should only be notified once since params are identical
        verify(mService, times(1)).addGestureIntentListener(any(), eq(params.getAidlObject()));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testAddListener_usesProvidedExecutor() throws Exception {
        GestureIntentSubscriptionParams params =
                new GestureIntentSubscriptionParams(
                        /* windowToken= */ new Binder(),
                        /* actionsBitSet= */ 1,
                        /* displayId= */ 0);
        Executor executor = mock(Executor.class);

        mManager.addGestureIntentListener(params, executor, mListener);

        ArgumentCaptor<IGestureIntentListener> captor =
                ArgumentCaptor.forClass(IGestureIntentListener.class);
        verify(mService).addGestureIntentListener(captor.capture(), eq(params.getAidlObject()));

        IGestureIntentListener remoteListener = captor.getValue();
        AidlGestureIntent aidlIntent = new AidlGestureIntent();
        aidlIntent.action = 1;
        aidlIntent.eventTime = 0;

        // Simulate service firing the callback
        remoteListener.onGestureIntent(aidlIntent);

        // Ensure the executor was used
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(executor).execute(runnableCaptor.capture());

        // Run the captured runnable to ensure it delegates to the listener
        runnableCaptor.getValue().run();
        verify(mListener).accept(any(GestureIntent.class));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testRemoveListener_usesExactStub() throws Exception {
        GestureIntentSubscriptionParams params =
                new GestureIntentSubscriptionParams(
                        /* windowToken= */ new Binder(),
                        /* actionsBitSet= */ 1,
                        /* displayId= */ 0);

        mManager.addGestureIntentListener(params, Runnable::run, mListener);

        ArgumentCaptor<IGestureIntentListener> captor =
                ArgumentCaptor.forClass(IGestureIntentListener.class);
        verify(mService).addGestureIntentListener(captor.capture(), eq(params.getAidlObject()));
        IGestureIntentListener remoteListener = captor.getValue();

        mManager.removeGestureIntentListener(mListener);

        // Ensure the exact same instance that was added is what gets removed
        verify(mService).removeGestureIntentListener(remoteListener);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testGetSupport_forwardsToService() throws Exception {
        GestureIntentSupport expectedSupport = new GestureIntentSupport.Builder().build();
        when(mService.getGestureIntentSupport()).thenReturn(expectedSupport.getAidlObject());

        GestureIntentSupport actualSupport = mManager.getGestureIntentSupport();

        assertEquals(
                expectedSupport.getSupportedActionsBitSet(0),
                actualSupport.getSupportedActionsBitSet(0));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testAddDetector_forwardsCallbackToLocalDetector() throws Exception {
        mManager.addGestureIntentDetector(mDetector);

        ArgumentCaptor<IGestureIntentDetector> detectorCaptor =
                ArgumentCaptor.forClass(IGestureIntentDetector.class);
        ArgumentCaptor<AidlGestureIntentSupport> supportCaptor =
                ArgumentCaptor.forClass(AidlGestureIntentSupport.class);
        verify(mService)
                .addGestureIntentDetector(detectorCaptor.capture(), supportCaptor.capture());
        assertThat(supportCaptor.getValue())
                .isEqualTo(mDetector.getGestureIntentSupport().getAidlObject());

        IGestureIntentDetector detector = detectorCaptor.getValue();

        IGestureIntentListener remoteListener = mock(IGestureIntentListener.class);
        when(remoteListener.asBinder()).thenReturn(new Binder());

        GestureIntentSubscriptionParams params =
                new GestureIntentSubscriptionParams(
                        /* windowToken= */ new Binder(),
                        /* actionsBitSet= */ 1,
                        /* displayId= */ 0);

        // Simulating the system server registering a listener with the remote detector
        detector.addGestureIntentListener(remoteListener, params.getAidlObject());

        // This should forward down to the local detector implementation
        ArgumentCaptor<Consumer> localListenerCaptor = ArgumentCaptor.forClass(Consumer.class);
        ArgumentCaptor<GestureIntentSubscriptionParams> localParamsCaptor =
                ArgumentCaptor.forClass(GestureIntentSubscriptionParams.class);
        verify(mDetector)
                .addGestureIntentListener(
                        localListenerCaptor.capture(), localParamsCaptor.capture());

        // Simulating the local detector firing a gesture intent
        GestureIntent intent = new GestureIntent(1, 0);
        localListenerCaptor.getValue().accept(intent);

        // Ensure it gets forwarded back up over IPC
        ArgumentCaptor<AidlGestureIntent> intentCaptor =
                ArgumentCaptor.forClass(AidlGestureIntent.class);
        verify(remoteListener).onGestureIntent(intentCaptor.capture());
        assertEquals(intent.getAction(), intentCaptor.getValue().action);
        assertEquals(intent.getEventTime(), intentCaptor.getValue().eventTime);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testAddDetector_sameDetector_sameSupport_doesNotSendToServiceMultipleTimes()
            throws Exception {
        mManager.addGestureIntentDetector(mDetector);
        mManager.addGestureIntentDetector(mDetector);

        verify(mService, times(1))
                .addGestureIntentDetector(
                        any(IGestureIntentDetector.class), any(AidlGestureIntentSupport.class));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testAddDetector_sameDetector_differentSupport_sendsToServiceMultipleTimes()
            throws Exception {
        GestureIntentSupport support1 =
                new GestureIntentSupport.Builder().addSupportedActions(0, 3).build();
        when(mDetector.getGestureIntentSupport()).thenReturn(support1);
        mManager.addGestureIntentDetector(mDetector);
        GestureIntentSupport support2 =
                new GestureIntentSupport.Builder().addSupportedActions(0, 4).build();
        when(mDetector.getGestureIntentSupport()).thenReturn(support2);

        mManager.addGestureIntentDetector(mDetector);

        ArgumentCaptor<AidlGestureIntentSupport> supportCaptor =
                ArgumentCaptor.forClass(AidlGestureIntentSupport.class);
        verify(mService, times(2))
                .addGestureIntentDetector(
                        any(IGestureIntentDetector.class), supportCaptor.capture());
        assertThat(supportCaptor.getAllValues().get(0)).isEqualTo(support1.getAidlObject());
        assertThat(supportCaptor.getAllValues().get(1)).isEqualTo(support2.getAidlObject());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testRemoveDetector() throws Exception {
        mManager.addGestureIntentDetector(mDetector);

        ArgumentCaptor<IGestureIntentDetector> captor =
                ArgumentCaptor.forClass(IGestureIntentDetector.class);
        verify(mService).addGestureIntentDetector(captor.capture(), any());
        IGestureIntentDetector detector = captor.getValue();

        mManager.removeGestureIntentDetector(mDetector);

        // Ensure the exact same instance that was added is what gets removed
        verify(mService).removeGestureIntentDetector(detector);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testAddListener_throwsWhenFlagDisabled() {
        GestureIntentSubscriptionParams params =
                new GestureIntentSubscriptionParams(
                        /* windowToken= */ new Binder(),
                        /* actionsBitSet= */ 1,
                        /* displayId= */ 0);
        assertThrows(
                UnsupportedOperationException.class,
                () -> mManager.addGestureIntentListener(params, Runnable::run, mListener));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testRemoveListener_throwsWhenFlagDisabled() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> mManager.removeGestureIntentListener(mListener));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testGetSupport_throwsWhenFlagDisabled() {
        assertThrows(UnsupportedOperationException.class, () -> mManager.getGestureIntentSupport());
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testAddDetector_throwsWhenFlagDisabled() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> mManager.addGestureIntentDetector(mDetector));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testRemoveDetector_throwsWhenFlagDisabled() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> mManager.removeGestureIntentDetector(mDetector));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testAddListener_throwsWhenNoRequestedActionsSupported() throws Exception {
        when(mService.getGestureIntentSupport())
                .thenReturn(new GestureIntentSupport.Builder().build().getAidlObject());

        GestureIntentSubscriptionParams params =
                new GestureIntentSubscriptionParams(
                        /* windowToken= */ new Binder(),
                        /* actionsBitSet= */ 1,
                        /* displayId= */ 0);

        assertThrows(
                IllegalArgumentException.class,
                () -> mManager.addGestureIntentListener(params, Runnable::run, mListener));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_GESTURE_INTENT)
    public void testAddListener_throwsWhenNoActionsRequested() {
        GestureIntentSubscriptionParams params =
                new GestureIntentSubscriptionParams(
                        /* windowToken= */ new Binder(),
                        /* actionsBitSet= */ 0,
                        /* displayId= */ 0);

        assertThrows(
                IllegalArgumentException.class,
                () -> mManager.addGestureIntentListener(params, Runnable::run, mListener));
    }
}
