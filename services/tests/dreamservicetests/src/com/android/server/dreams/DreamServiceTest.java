/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.server.dreams;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.TypedArray;
import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.dreams.DreamService;
import android.service.dreams.Flags;
import android.service.dreams.IDreamOverlayCallback;
import android.testing.TestableLooper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.WindowManager;

import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.lang.ref.WeakReference;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class DreamServiceTest {
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String TEST_PACKAGE_NAME = "com.android.frameworks.dreamservicetests";

    private TestableLooper mTestableLooper;

    @Before
    public void setup() throws Exception {
        mTestableLooper = new TestableLooper(Looper.getMainLooper());
    }

    @After
    public void tearDown() {
        mTestableLooper.destroy();
    }

    @Test
    public void testMetadataParsing() throws PackageManager.NameNotFoundException {
        final String testDreamClassName = "com.android.server.dreams.TestDreamService";
        final String testSettingsActivity =
                "com.android.frameworks.dreamservicetests/.TestDreamSettingsActivity";
        final DreamService.DreamMetadata metadata = getDreamMetadata(testDreamClassName);

        assertThat(metadata.settingsActivity)
                .isEqualTo(ComponentName.unflattenFromString(testSettingsActivity));
        assertFalse(metadata.showComplications);
        assertThat(metadata.dreamCategory).isEqualTo(DreamService.DREAM_CATEGORY_HOME_PANEL);
        assertThat(metadata.userSelectable).isTrue();
    }

    @Test
    public void testMetadataParsing_userSelectableDisabled()
            throws PackageManager.NameNotFoundException {
        final String testDreamClassName =
                "com.android.server.dreams.TestDreamServiceUserSelectableDisabled";
        final DreamService.DreamMetadata metadata = getDreamMetadata(testDreamClassName);

        assertThat(metadata.userSelectable).isFalse();
    }

    @Test
    public void testMetadataParsing_invalidSettingsActivity()
            throws PackageManager.NameNotFoundException {
        final String testDreamClassName =
                "com.android.server.dreams.TestDreamServiceWithInvalidSettings";
        final DreamService.DreamMetadata metadata = getDreamMetadata(testDreamClassName);

        assertThat(metadata.settingsActivity).isNull();
        assertThat(metadata.dreamCategory).isEqualTo(DreamService.DREAM_CATEGORY_DEFAULT);
    }

    @Test
    public void testMetadataParsing_nonexistentSettingsActivity()
            throws PackageManager.NameNotFoundException {
        final String testDreamClassName =
                "com.android.server.dreams.TestDreamServiceWithNonexistentSettings";
        final DreamService.DreamMetadata metadata = getDreamMetadata(testDreamClassName);

        assertThat(metadata.settingsActivity).isNull();
        assertThat(metadata.dreamCategory).isEqualTo(DreamService.DREAM_CATEGORY_DEFAULT);
    }

    @Test
    public void testMetadataParsing_noPackage_nonexistentSettingsActivity()
            throws PackageManager.NameNotFoundException {
        final String testDreamClassName =
                "com.android.server.dreams.TestDreamServiceNoPackageNonexistentSettings";
        final DreamService.DreamMetadata metadata = getDreamMetadata(testDreamClassName);

        assertThat(metadata.settingsActivity).isNull();
        assertThat(metadata.dreamCategory).isEqualTo(DreamService.DREAM_CATEGORY_DEFAULT);
    }

    @Test
    public void testMetadataParsing_exceptionReading() {
        final PackageManager packageManager = Mockito.mock(PackageManager.class);
        final ServiceInfo serviceInfo = Mockito.mock(ServiceInfo.class);
        final TypedArray rawMetadata = Mockito.mock(TypedArray.class);
        when(packageManager.extractPackageItemInfoAttributes(eq(serviceInfo), any(), any(), any()))
                .thenReturn(rawMetadata);
        when(rawMetadata.getString(anyInt())).thenThrow(new RuntimeException("failure"));

        assertThat(DreamService.getDreamMetadata(packageManager, serviceInfo)).isNull();
    }

    private DreamService.DreamMetadata getDreamMetadata(String dreamClassName)
            throws PackageManager.NameNotFoundException {
        final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        final ServiceInfo si =
                context.getPackageManager()
                        .getServiceInfo(
                                new ComponentName(TEST_PACKAGE_NAME, dreamClassName),
                                PackageManager.ComponentInfoFlags.of(PackageManager.GET_META_DATA));
        return DreamService.getDreamMetadata(context, si);
    }

    /** Verifies progressing a {@link DreamService} to creation */
    @Test
    public void testCreate() throws Exception {
        final TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setShouldShowComplications(true)
                        .build();
        assertTrue(environment.advance(TestDreamEnvironment.DREAM_STATE_CREATE));
    }

    /** Verifies progressing a {@link DreamService} to binding */
    @Test
    public void testBind() throws Exception {
        final TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setShouldShowComplications(true)
                        .build();
        assertTrue(environment.advance(TestDreamEnvironment.DREAM_STATE_BIND));
    }

    /**
     * Verifies progressing a {@link DreamService} through {@link
     * android.service.dreams.DreamActivity} creation.
     */
    @Test
    public void testDreamActivityCreate() throws Exception {
        final TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setShouldShowComplications(true)
                        .build();
        assertTrue(environment.advance(TestDreamEnvironment.DREAM_STATE_DREAM_ACTIVITY_CREATED));
    }

    /** Verifies progressing a {@link DreamService} through starting. */
    @Test
    public void testStart() throws Exception {
        final TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setShouldShowComplications(true)
                        .build();
        assertTrue(environment.advance(TestDreamEnvironment.DREAM_STATE_STARTED));
    }

    /** Verifies progressing a {@link DreamService} through waking. */
    @Test
    public void testWake() throws Exception {
        final TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setShouldShowComplications(true)
                        .build();
        assertTrue(environment.advance(TestDreamEnvironment.DREAM_STATE_WOKEN));
    }

    @Test
    public void testRedirect() throws Exception {
        TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setDreamOverlayPresent(true)
                        .setShouldShowComplications(true)
                        .build();

        environment.advance(TestDreamEnvironment.DREAM_STATE_STARTED);
        final IDreamOverlayCallback overlayCallback = environment.getDreamOverlayCallback();
        overlayCallback.onRedirectWake(true);
        environment.resetClientInvocations();
        environment.advance(TestDreamEnvironment.DREAM_STATE_WOKEN);
        verify(environment.getDreamOverlayClient()).onWakeRequested();
    }

    @Test
    public void testCallbackInvalidAfterDestroy() {
        final IBinder binder = new Binder();
        final DreamService service = Mockito.mock(DreamService.class);
        final WeakReference<DreamService> serviceRef = new WeakReference<>(service);
        DreamService.DreamActivityCallbacks callbacks =
                new DreamService.DreamActivityCallbacks(binder, serviceRef);
        callbacks.onActivityDestroyed();
        assertThat(mockingDetails(service).getInvocations().size()).isNotEqualTo(0);
        clearInvocations(service);
        callbacks.onActivityDestroyed();
        assertThat(mockingDetails(service).getInvocations().size()).isEqualTo(0);
    }

    @Test
    public void testPartialKeyHandling() throws Exception {
        TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper).build();
        environment.advance(TestDreamEnvironment.DREAM_STATE_STARTED);

        // Ensure service does not crash from only receiving up event.
        environment.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SPACE));
    }

    @Test
    @EnableFlags({
        Flags.FLAG_DREAM_OVERLAY_TRIGGER_ACTIONS_FROM_KEY_EVENTS,
        Flags.FLAG_DREAMS_SWITCHER
    })
    public void testConfirmKeyLongPressAllFlagsEnabledTriggersDreamSwitcher() throws Exception {
        verifyConfirmKeyLongPressSwitcherBehavior(
                /* switcherConfigEnabled= */ true, /* expectedTriggered= */ true);
    }

    @Test
    @DisableFlags(Flags.FLAG_DREAM_OVERLAY_TRIGGER_ACTIONS_FROM_KEY_EVENTS)
    @EnableFlags({Flags.FLAG_DREAMS_SWITCHER})
    public void testConfirmKeyLongPressTriggerActionsFromKeyEventsDisabledDoesNotTrigger()
            throws Exception {
        verifyConfirmKeyLongPressSwitcherBehavior(
                /* switcherConfigEnabled= */ true, /* expectedTriggered= */ false);
    }

    @Test
    @DisableFlags(Flags.FLAG_DREAMS_SWITCHER)
    @EnableFlags({
        Flags.FLAG_DREAM_OVERLAY_TRIGGER_ACTIONS_FROM_KEY_EVENTS
    })
    public void testConfirmKeyLongPressDreamsSwitcherDisabledDoesNotTrigger() throws Exception {
        verifyConfirmKeyLongPressSwitcherBehavior(
                /* switcherConfigEnabled= */ true, /* expectedTriggered= */ false);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_DREAM_OVERLAY_TRIGGER_ACTIONS_FROM_KEY_EVENTS,
        Flags.FLAG_DREAMS_SWITCHER
    })
    public void testConfirmKeyLongPressConfigDisabledDoesNotTrigger() throws Exception {
        verifyConfirmKeyLongPressSwitcherBehavior(
                /* switcherConfigEnabled= */ false, /* expectedTriggered= */ false);
    }

    private void verifyConfirmKeyLongPressSwitcherBehavior(
            boolean switcherConfigEnabled, boolean expectedTriggered) throws Exception {
        TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setDreamOverlayPresent(true)
                        .setDreamSwitcherEnabledConfig(switcherConfigEnabled)
                        .build();
        environment.advance(TestDreamEnvironment.DREAM_STATE_STARTED);

        // Send initial press
        environment.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));

        // Send long press repeat event
        KeyEvent longPressEvent =
                new KeyEvent(
                        0,
                        0,
                        KeyEvent.ACTION_DOWN,
                        KeyEvent.KEYCODE_ENTER,
                        1,
                        0,
                        0,
                        0,
                        KeyEvent.FLAG_LONG_PRESS);
        environment.dispatchKeyEvent(longPressEvent);

        // Verify dream switcher dialog triggered
        if (expectedTriggered) {
            verify(environment.getDreamOverlayClient()).triggerDreamSwitcherDialog();
        } else {
            verify(environment.getDreamOverlayClient(), never()).triggerDreamSwitcherDialog();
        }
    }

    @Test
    public void testSetBrightness() throws Exception {
        final float screenBrightness = .45f;
        TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper).build();
        environment.advance(TestDreamEnvironment.DREAM_STATE_DREAM_ACTIVITY_CREATED);
        environment.setDreamScreenBrightness(screenBrightness);
        final WindowManager.LayoutParams params = environment.getLatestLayoutParams();
        assertThat(params.screenBrightness).isEqualTo(screenBrightness);
    }

    @Test
    public void testSetBrightnessNoWindowEarlyExits() throws Exception {
        final float screenBrightness = .45f;
        TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper).build();

        // This call should not crash
        environment.setDreamScreenBrightness(screenBrightness);
    }

    @Test
    public void testComeToFront() throws Exception {
        TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setDreamOverlayPresent(true)
                        .build();
        environment.advance(TestDreamEnvironment.DREAM_STATE_STARTED);

        // Call comeToFront through binder.
        environment.resetClientInvocations();
        environment.comeToFront();
        mTestableLooper.processAllMessages();

        // Overlay client receives call.
        verify(environment.getDreamOverlayClient()).comeToFront();
    }

    @Test
    public void testComeToFront_noOverlay() throws Exception {
        // Dream environment with no overlay present
        TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setDreamOverlayPresent(false)
                        .build();
        environment.advance(TestDreamEnvironment.DREAM_STATE_STARTED);

        // Call comeToFront through binder.
        environment.resetClientInvocations();
        environment.comeToFront();
        mTestableLooper.processAllMessages();

        // Overlay client does not receives call.
        verify(environment.getDreamOverlayClient(), never()).comeToFront();
    }

    @Test
    public void testConfirmKey_dismissKeyguardSucceeded_wakesUp() throws Exception {
        TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper).build();
        environment.advance(TestDreamEnvironment.DREAM_STATE_STARTED);

        final KeyguardManager keyguardManager = Mockito.mock(KeyguardManager.class);
        when(keyguardManager.isKeyguardLocked()).thenReturn(true);

        final ArgumentCaptor<KeyguardManager.KeyguardDismissCallback> callbackCaptor =
                ArgumentCaptor.forClass(KeyguardManager.KeyguardDismissCallback.class);

        final TestDreamService service = environment.getService();
        service.setInteractive(true);
        service.setKeyguardManager(keyguardManager);
        service.resetWakeUpCalled();

        environment.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
        environment.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));

        verify(keyguardManager)
                .requestDismissKeyguard(eq(service.getActivity()), callbackCaptor.capture());
        assertFalse(service.wakeUpCalled());

        callbackCaptor.getValue().onDismissSucceeded();
        assertTrue(service.wakeUpCalled());
    }

    @Test
    public void testConfirmKey_keyguardNotLocked_wakesUp() throws Exception {
        TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper).build();
        environment.advance(TestDreamEnvironment.DREAM_STATE_STARTED);

        final KeyguardManager keyguardManager = Mockito.mock(KeyguardManager.class);
        when(keyguardManager.isKeyguardLocked()).thenReturn(false);

        final TestDreamService service = environment.getService();
        service.setInteractive(true);
        service.setKeyguardManager(keyguardManager);
        service.resetWakeUpCalled();

        environment.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
        environment.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));

        verify(keyguardManager, never()).requestDismissKeyguard(any(), any());
        assertTrue(service.wakeUpCalled());
    }

    @Test
    public void testMouseMovement_interactiveDreamConfigEnabled_wakesUp() throws Exception {
        final TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setDismissInteractiveDreamOnMouseMove(true)
                        .build();
        environment.advance(TestDreamEnvironment.DREAM_STATE_STARTED);

        final TestDreamService service = environment.getService();
        service.setInteractive(true);
        service.resetWakeUpCalled();

        final long time = SystemClock.uptimeMillis();
        final MotionEvent event = MotionEvent.obtain(
                time, time, MotionEvent.ACTION_HOVER_MOVE, 100f, 100f, 0);
        event.setSource(InputDevice.SOURCE_MOUSE);

        environment.dispatchGenericMotionEvent(event);

        assertTrue(service.wakeUpCalled());
    }

    @Test
    public void testMouseDrag_interactiveDreamConfigEnabled_wakesUp() throws Exception {
        final TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setDismissInteractiveDreamOnMouseMove(true)
                        .build();
        environment.advance(TestDreamEnvironment.DREAM_STATE_STARTED);

        final TestDreamService service = environment.getService();
        service.setInteractive(true);
        service.resetWakeUpCalled();

        final long time = SystemClock.uptimeMillis();
        final MotionEvent event = MotionEvent.obtain(
                time, time, MotionEvent.ACTION_MOVE, 100f, 100f, 0);
        event.setSource(InputDevice.SOURCE_MOUSE);

        environment.dispatchTouchEvent(event);

        assertTrue(service.wakeUpCalled());
    }

    @Test
    public void testMouseMovement_interactiveDreamConfigDisabled_doesNotWakeUp() throws Exception {
        final TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setDismissInteractiveDreamOnMouseMove(false)
                        .build();
        environment.advance(TestDreamEnvironment.DREAM_STATE_STARTED);

        final TestDreamService service = environment.getService();
        service.setInteractive(true);
        service.resetWakeUpCalled();

        final long time = SystemClock.uptimeMillis();
        final MotionEvent event = MotionEvent.obtain(
                time, time, MotionEvent.ACTION_HOVER_MOVE, 100f, 100f, 0);
        event.setSource(InputDevice.SOURCE_MOUSE);

        environment.dispatchGenericMotionEvent(event);

        assertFalse(service.wakeUpCalled());
    }

    @Test
    public void testKeyPress_dismissInteractiveDreamOnKeyEnabled_wakesUpOnActionUp()
            throws Exception {
        final TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setDismissInteractiveDreamOnKey(true)
                        .build();
        environment.advance(TestDreamEnvironment.DREAM_STATE_STARTED);
        final TestDreamService service = environment.getService();
        service.setInteractive(true);
        service.resetWakeUpCalled();

        environment.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_A));

        assertTrue(service.wakeUpCalled());
    }

    @Test
    public void testKeyPress_dismissInteractiveDreamOnKeyEnabled_doesNotWakeUpOnActionDown()
            throws Exception {
        final TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setDismissInteractiveDreamOnKey(true)
                        .build();
        environment.advance(TestDreamEnvironment.DREAM_STATE_STARTED);
        final TestDreamService service = environment.getService();
        service.setInteractive(true);
        service.resetWakeUpCalled();

        environment.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A));

        assertFalse(service.wakeUpCalled());
    }

    @Test
    public void testKeyPress_dismissInteractiveDreamOnKeyDisabled_doesNotWakeUpOnActionUp()
            throws Exception {
        final TestDreamEnvironment environment =
                new TestDreamEnvironment.Builder(mTestableLooper)
                        .setDismissInteractiveDreamOnKey(false)
                        .build();
        environment.advance(TestDreamEnvironment.DREAM_STATE_STARTED);

        final TestDreamService service = environment.getService();
        service.setInteractive(true);
        service.resetWakeUpCalled();

        environment.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_A));

        assertFalse(service.wakeUpCalled());
    }
}
