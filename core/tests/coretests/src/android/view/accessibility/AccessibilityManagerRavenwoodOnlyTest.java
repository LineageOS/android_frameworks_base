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
package android.view.accessibility;

import static android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_GENERIC;
import static android.os.UserHandle.USER_SYSTEM;
import static android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED;
import static android.view.accessibility.AccessibilityManager.FLASH_REASON_ALARM;

import static org.junit.Assume.assumeTrue;
import static org.mockito.Mockito.mock;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.os.IBinder;
import android.platform.test.ravenwood.RavenwoodRule;
import android.view.Display;
import android.view.IWindow;
import android.view.accessibility.AccessibilityManager.AccessibilityServicesStateChangeListener;
import android.view.accessibility.AccessibilityManager.AccessibilityStateChangeListener;
import android.view.accessibility.AccessibilityManager.AudioDescriptionRequestedChangeListener;
import android.view.accessibility.AccessibilityManager.HighContrastTextStateChangeListener;
import android.view.accessibility.AccessibilityManager.TouchExplorationStateChangeListener;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.common.truth.Expect;

import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Test for {@link AccessibilityManager}, specifically on Ravenwood only, where
 * {@link AccessibilityManager} is always disabled (for now) because we don't have
 * {@link IAccessibilityManager}.
 */
@RunWith(AndroidJUnit4.class)
public class AccessibilityManagerRavenwoodOnlyTest {
    private static Context sContext = InstrumentationRegistry.getInstrumentation().getContext();

    @Rule
    public final Expect mExpect = Expect.create();

    @BeforeClass
    public static void beforeClass() {
        assumeTrue(RavenwoodRule.isOnRavenwood());
    }

    @Test
    public void testAccessibilityDisabled_basics() throws Exception {
        var man = AccessibilityManager.getInstance(sContext);

        mExpect.that(man.isEnabled()).isFalse(); // Accessibility is disabled.
        mExpect.that(man.hasAnyDirectConnection()).isFalse();

        mExpect.that(man.isTouchExplorationEnabled()).isFalse();
        mExpect.that(man.isHighContrastTextEnabled()).isFalse();
        mExpect.that(man.isEventTypeRelevant(TYPE_VIEW_CLICKED)).isFalse();

        man.sendAccessibilityEvent(mock(AccessibilityEvent.class));
        man.flushBatchedEvents();
        man.interrupt();

        mExpect.that(man.getAccessibilityServiceList().size()).isEqualTo(0);
        mExpect.that(man.getInstalledAccessibilityServiceList().size()).isEqualTo(0);

        mExpect.that(man.getEnabledAccessibilityServiceList(
                FEEDBACK_GENERIC, USER_SYSTEM).size()).isEqualTo(0);
        mExpect.that(man.getEnabledAccessibilityServiceList(
                FEEDBACK_GENERIC).size()).isEqualTo(0);

        mExpect.that(man.getRecommendedTimeoutMillis(1000, 0)).isEqualTo(1000);
        man.getAccessibilityFocusStrokeWidth();
        man.getAccessibilityFocusColor();
        man.notifyAccessibilityStateChanged();
        man.setAccessibilityPolicy(null);

        man.notifyAccessibilityButtonVisibilityChanged(true);

        mExpect.that(man.getCallback()).isNotNull();
    }

    @Test
    public void testAccessibilityDisabled_tracingFlags() throws Exception {
        var man = AccessibilityManager.getInstance(sContext);

        mExpect.that(man.isA11yInteractionConnectionTraceEnabled()).isFalse();
        mExpect.that(man.isA11yInteractionConnectionCBTraceEnabled()).isFalse();
        mExpect.that(man.isA11yInteractionClientTraceEnabled()).isFalse();
        mExpect.that(man.isA11yServiceTraceEnabled()).isFalse();
    }

    @Test
    public void testAccessibilityDisabled_statusFlags() throws Exception {
        var man = AccessibilityManager.getInstance(sContext);

        mExpect.that(man.isAudioDescriptionRequested()).isFalse();
        mExpect.that(man.isAccessibilityVolumeStreamActive()).isFalse();
        mExpect.that(man.isSystemAudioCaptioningUiEnabled(USER_SYSTEM)).isFalse();
        AccessibilityManager.isAccessibilityButtonSupported();

        mExpect.that(man.sendFingerprintGesture(1)).isFalse();
        mExpect.that(man.isAccessibilityServiceTargetAllowed(
                mock(AccessibilityServiceInfo.class), USER_SYSTEM)).isFalse();
        mExpect.that(man.sendRestrictedDialogIntent(
                mock(AccessibilityServiceInfo.class), USER_SYSTEM)).isFalse();
    }

    @Test
    public void testAccessibilityDisabled_client() throws Exception {
        var man = AccessibilityManager.getInstance(sContext);

        mExpect.that(man.getClient()).isNotNull();
        mExpect.that(man.removeClient()).isFalse();
        man.getClient().setState(0);
        man.getClient().notifyServicesStateChanged(0L);
        man.getClient().setRelevantEventTypes(TYPE_VIEW_CLICKED);
        man.getClient().setFocusAppearance(10, 0xFF0000);
    }

    @Test
    public void testAccessibilityDisabled_callbacks() throws Exception {
        var man = AccessibilityManager.getInstance(sContext);

        var userInitCallback = mock(IUserInitializationCompleteCallback.class);
        man.registerUserInitializationCompleteCallback(userInitCallback);
        man.unregisterUserInitializationCompleteCallback(userInitCallback);
    }

    @Test
    public void testAccessibilityDisabled_listeners() throws Exception {
        var man = AccessibilityManager.getInstance(sContext);

        var stateListener = mock(AccessibilityStateChangeListener.class);
        mExpect.that(man.addAccessibilityStateChangeListener(stateListener)).isTrue();
        man.addAccessibilityStateChangeListener(stateListener, null);
        mExpect.that(man.removeAccessibilityStateChangeListener(stateListener)).isTrue();

        var touchListener = mock(TouchExplorationStateChangeListener.class);
        mExpect.that(man.addTouchExplorationStateChangeListener(touchListener)).isTrue();
        man.addTouchExplorationStateChangeListener(touchListener, null);
        mExpect.that(man.removeTouchExplorationStateChangeListener(touchListener)).isTrue();

        var hcListener = mock(HighContrastTextStateChangeListener.class);
        man.addHighContrastTextStateChangeListener(sContext.getMainExecutor(), hcListener);
        man.removeHighContrastTextStateChangeListener(hcListener);

        var servicesListener = mock(AccessibilityServicesStateChangeListener.class);
        man.addAccessibilityServicesStateChangeListener(
                sContext.getMainExecutor(), servicesListener);
        man.addAccessibilityServicesStateChangeListener(servicesListener);
        mExpect.that(man.removeAccessibilityServicesStateChangeListener(servicesListener)).isTrue();

        var adListener = mock(AudioDescriptionRequestedChangeListener.class);
        man.addAudioDescriptionRequestedChangeListener(sContext.getMainExecutor(), adListener);
        mExpect.that(man.removeAudioDescriptionRequestedChangeListener(adListener)).isTrue();
    }

    @Test
    public void testAccessibilityDisabled_requestPreparers() throws Exception {
        var man = AccessibilityManager.getInstance(sContext);

        var preparer = mock(AccessibilityRequestPreparer.class);
        man.addAccessibilityRequestPreparer(preparer);
        man.removeAccessibilityRequestPreparer(preparer);
        mExpect.that(man.getRequestPreparersForAccessibilityId(1)).isNull();
    }

    @Test
    public void testAccessibilityDisabled_isAccessibilityTool() throws Exception {
        var man = AccessibilityManager.getInstance(sContext);

        man.setRequestFromAccessibilityTool(true);
        mExpect.that(man.isRequestFromAccessibilityTool()).isTrue();
        man.setRequestFromAccessibilityTool(false);
        mExpect.that(man.isRequestFromAccessibilityTool()).isFalse();
    }

    @Test
    public void testAccessibilityDisabled_performAction() throws Exception {
        var man = AccessibilityManager.getInstance(sContext);

        man.notifyPerformingAction(123);
        mExpect.that(man.getPerformingAction()).isEqualTo(123);
    }

    @Test
    public void testAccessibilityDisabled_flashNotification() throws Exception {
        var man = AccessibilityManager.getInstance(sContext);

        mExpect.that(man.startFlashNotificationSequence(sContext, FLASH_REASON_ALARM)).isFalse();
        mExpect.that(man.stopFlashNotificationSequence(sContext)).isFalse();
        mExpect.that(man.startFlashNotificationEvent(sContext, FLASH_REASON_ALARM, "pkg"))
                .isFalse();
    }

    @Test
    public void testAccessibilityDisabled_noThrow() throws Exception {
        var man = AccessibilityManager.getInstance(sContext);

        mExpect.that(man.getAccessibilityWindowId(null)).isEqualTo(-1);

        man.setSystemAudioCaptioningEnabled(true, USER_SYSTEM);
        man.setSystemAudioCaptioningUiEnabled(true, USER_SYSTEM);
        man.associateEmbeddedHierarchy(mock(IBinder.class), mock(IBinder.class));
        man.disassociateEmbeddedHierarchy(mock(IBinder.class));
        man.removeAccessibilityInteractionConnection(mock(IWindow.class));
        man.addAccessibilityInteractionConnection(
                mock(IWindow.class), mock(IBinder.class), "pkg",
                mock(IAccessibilityInteractionConnection.class));
        man.setPictureInPictureActionReplacingConnection(null);
        man.setMagnificationConnection(null);
        man.setAccessibilityWindowAttributes(Display.DEFAULT_DISPLAY, 0, null);
    }
}
