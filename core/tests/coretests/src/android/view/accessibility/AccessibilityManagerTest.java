/*
 * Copyright (C) 2010 The Android Open Source Project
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

import static com.android.internal.accessibility.AccessibilityShortcutController.COLOR_INVERSION_COMPONENT_NAME;
import static com.android.internal.accessibility.AccessibilityShortcutController.COLOR_INVERSION_TILE_COMPONENT_NAME;
import static com.android.internal.accessibility.AccessibilityShortcutController.DALTONIZER_COMPONENT_NAME;
import static com.android.internal.accessibility.AccessibilityShortcutController.DALTONIZER_TILE_COMPONENT_NAME;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.HARDWARE;

import static com.google.common.truth.Truth.assertThat;

import static junit.framework.TestCase.assertFalse;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.IAccessibilityServiceClient;
import android.app.Instrumentation;
import android.app.PendingIntent;
import android.app.RemoteAction;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ParceledListSlice;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.Looper;
import android.os.RemoteException;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.Display;

import androidx.annotation.NonNull;
import androidx.test.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.internal.R;
import com.android.internal.accessibility.common.ShortcutConstants;
import com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType;
import com.android.internal.util.IntPair;
import com.android.server.accessibility.test.MessageCapturingHandler;


import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

/**
 * Tests for the AccessibilityManager by mocking the backing service.
 */
@RunWith(AndroidJUnit4.class)
@DisabledOnRavenwood(blockedBy = AccessibilityManager.class,
        reason = "Full accessibility support required")
public class AccessibilityManagerTest {
    private static final boolean WITH_A11Y_ENABLED = true;
    private static final boolean WITH_A11Y_DISABLED = false;
    private static final String LABEL = "label";
    private static final String INTENT_ACTION = "TESTACTION";
    private static final String DESCRIPTION = "description";
    private static final PendingIntent TEST_PENDING_INTENT = PendingIntent.getBroadcast(
            InstrumentationRegistry.getTargetContext(), 0, new Intent(INTENT_ACTION), 
            PendingIntent.FLAG_IMMUTABLE);
    private static final RemoteAction TEST_ACTION = new RemoteAction(
            Icon.createWithContentUri("content://test"),
            LABEL,
            DESCRIPTION,
            TEST_PENDING_INTENT);
    private static final int DISPLAY_ID = 22;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private IAccessibilityManager mMockService;
    private MessageCapturingHandler mHandler;
    private Instrumentation mInstrumentation;
    private int mFocusStrokeWidthDefaultValue;
    private int mFocusColorDefaultValue;

    @Before
    public void setUp() throws Exception {
        resetAccessibilityManagerSingleton();
        MockitoAnnotations.initMocks(this);
        mHandler = new MessageCapturingHandler(null);
        mInstrumentation = InstrumentationRegistry.getInstrumentation();
        mFocusStrokeWidthDefaultValue = mInstrumentation.getContext().getResources()
                .getDimensionPixelSize(R.dimen.accessibility_focus_highlight_stroke_width);
        mFocusColorDefaultValue = mInstrumentation.getContext().getResources().getColor(
                R.color.accessibility_focus_highlight_color);
    }

    @After
    public void tearDown() throws Exception {
        if (mHandler != null) {
            mHandler.removeAllMessages();
        }
        resetAccessibilityManagerSingleton();
    }

    /**
     * Resets the static singleton via Reflection to guarantee test isolation
     * and prevent static state pollution across different flag configurations.
     */
    private void resetAccessibilityManagerSingleton() throws Exception {
        Field sInstanceSyncField = AccessibilityManager.class.getDeclaredField("sInstanceSync");
        sInstanceSyncField.setAccessible(true);
        Object lock = sInstanceSyncField.get(null);
        synchronized (lock) {
            try {
                Field sInstanceField = AccessibilityManager.class.getDeclaredField("sInstance");
                sInstanceField.setAccessible(true);
                AccessibilityManager instance = (AccessibilityManager) sInstanceField.get(null);
                if (instance != null) {
                    instance.removeClient();
                }
                sInstanceField.set(null, null);
            } catch (Exception e) {
                android.util.Log.e("AccessibilityManagerTest", "Failed to reset singleton", e);
            }
        }
    }


    private AccessibilityManager createManager(boolean enabled) throws Exception {
        long serviceReturnValue = IntPair.of(
                (enabled) ? AccessibilityManager.STATE_FLAG_ACCESSIBILITY_ENABLED : 0,
                AccessibilityEvent.TYPES_ALL_MASK);
        when(mMockService.addClient(any(IAccessibilityManagerClient.class), anyInt()))
                .thenReturn(serviceReturnValue);

        when(mMockService.getFocusStrokeWidth()).thenReturn(mFocusStrokeWidthDefaultValue);
        when(mMockService.getFocusColor()).thenReturn(mFocusColorDefaultValue);

        AccessibilityManager manager =
                new AccessibilityManager(mInstrumentation.getContext(), mHandler, mMockService,
                        UserHandle.USER_CURRENT, true);

        verify(mMockService).addClient(any(IAccessibilityManagerClient.class), anyInt());
        mHandler.setCallback(manager.getCallback());
        mHandler.sendAllMessages();
        return manager;
    }

    @Test
    public void testRemoveManager() throws Exception {
        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        manager.removeClient();
        verify(mMockService).removeClient(manager.getClient(), UserHandle.USER_CURRENT);
    }

    @Test
    public void testGetAccessibilityServiceList() throws Exception {
        // create a list of installed accessibility services the mock service returns
        List<AccessibilityServiceInfo> expectedServices = new ArrayList<>();
        AccessibilityServiceInfo accessibilityServiceInfo = new AccessibilityServiceInfo();
        accessibilityServiceInfo.packageNames = new String[] { "foo.bar" };
        expectedServices.add(accessibilityServiceInfo);

        // configure the mock service behavior
        when(mMockService.getInstalledAccessibilityServiceList(anyInt()))
                .thenReturn(new ParceledListSlice<>(expectedServices));

        // invoke the method under test
        AccessibilityManager manager = createManager(true);
        List<AccessibilityServiceInfo> receivedServices =
                manager.getInstalledAccessibilityServiceList();

        verify(mMockService).getInstalledAccessibilityServiceList(UserHandle.USER_CURRENT);
        // check expected result (list equals() compares it contents as well)
        assertEquals("All expected services must be returned", expectedServices, receivedServices);
    }

    @Test
    public void testInterrupt() throws Exception {
        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        manager.interrupt();

        verify(mMockService).interrupt(UserHandle.USER_CURRENT);
    }

    @Test
    public void testRegisterSystemAction() throws Exception {
        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        RemoteAction action = new RemoteAction(
                Icon.createWithContentUri("content://test"),
                LABEL,
                DESCRIPTION,
                TEST_PENDING_INTENT);
        final int actionId = 0;
        manager.registerSystemAction(TEST_ACTION, actionId);

        verify(mMockService).registerSystemAction(TEST_ACTION, actionId);
    }

    @Test
    public void testUnregisterSystemAction() throws Exception {
        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        final int actionId = 0;
        manager.unregisterSystemAction(actionId);

        verify(mMockService).unregisterSystemAction(actionId);
    }

    @Test
    public void testIsEnabled() throws Exception {
        // Create manager with a11y enabled
        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        assertTrue("Must be enabled since the mock service is enabled", manager.isEnabled());

        // Disable accessibility
        manager.getClient().setState(0);
        mHandler.sendAllMessages();
        assertFalse("Must be disabled since the mock service is disabled", manager.isEnabled());
    }

    @Test
    public void testSendAccessibilityEvent_AccessibilityDisabled() throws Exception {
        AccessibilityEvent sentEvent = AccessibilityEvent.obtain();

        AccessibilityManager manager = createManager(WITH_A11Y_DISABLED);
        mInstrumentation.runOnMainSync(() -> {
            try {
                manager.sendAccessibilityEvent(sentEvent);
                fail("No accessibility events are sent if accessibility is disabled");
            } catch (IllegalStateException ise) {
                // check expected result
                assertEquals("Accessibility off. Did you forget to check that?", ise.getMessage());
            }
        });
    }

    @Test
    @DisableFlags(Flags.FLAG_BATCH_ACCESSIBILITY_EVENTS)
    public void testSendAccessibilityEvent_Legacy() throws Exception {
        AccessibilityEvent sentEvent = new AccessibilityEvent();
        sentEvent.setEventType(AccessibilityEvent.TYPE_VIEW_CLICKED);

        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        mInstrumentation.runOnMainSync(() -> {
            manager.sendAccessibilityEvent(sentEvent);
        });

        verify(mMockService).sendAccessibilityEvent(eq(sentEvent), eq(UserHandle.USER_CURRENT));
    }

    @Test
    @EnableFlags(Flags.FLAG_BATCH_ACCESSIBILITY_EVENTS)
    public void testSendAccessibilityEvent_Batched() throws Exception {
        AccessibilityEvent event1 = new AccessibilityEvent();
        event1.setEventType(AccessibilityEvent.TYPE_VIEW_CLICKED);
        AccessibilityEvent event2 = new AccessibilityEvent();
        event2.setEventType(AccessibilityEvent.TYPE_VIEW_FOCUSED);

        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        mInstrumentation.runOnMainSync(() -> {
            manager.sendAccessibilityEvent(event1);
            manager.sendAccessibilityEvent(event2);
            manager.flushBatchedEvents();
        });

        @SuppressWarnings("unchecked")
        ArgumentCaptor<ParceledListSlice<AccessibilityEvent>> captor =
                ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(mMockService).sendAccessibilityEvents(
                captor.capture(), eq(UserHandle.USER_CURRENT));
        List<AccessibilityEvent> sentEvents = captor.getValue().getList();
        assertThat(sentEvents).hasSize(2);
        assertThat(sentEvents.get(0).getEventType()).isEqualTo(event1.getEventType());
        assertThat(sentEvents.get(1).getEventType()).isEqualTo(event2.getEventType());
        assertThat(sentEvents.get(0)).isNotSameInstanceAs(event1);
        assertThat(sentEvents.get(1)).isNotSameInstanceAs(event2);
    }

    @Test
    @EnableFlags(Flags.FLAG_BATCH_ACCESSIBILITY_EVENTS)
    public void testSendAccessibilityEvent_Batched_copiesEvents() throws Exception {
        AccessibilityEvent event = new AccessibilityEvent();
        event.setEventType(AccessibilityEvent.TYPE_VIEW_CLICKED);
        event.setContentDescription("Original");

        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        mInstrumentation.runOnMainSync(() -> {
            manager.sendAccessibilityEvent(event);
            // Modify the event immediately after sending
            event.setContentDescription("Modified");
            manager.flushBatchedEvents();
        });

        @SuppressWarnings("unchecked")
        ArgumentCaptor<ParceledListSlice<AccessibilityEvent>> captor =
                ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(mMockService).sendAccessibilityEvents(
                captor.capture(), eq(UserHandle.USER_CURRENT));
        List<AccessibilityEvent> sentEvents = captor.getValue().getList();
        assertThat(sentEvents).hasSize(1);
        assertThat(sentEvents.get(0).getContentDescription().toString()).isEqualTo("Original");
    }

    @Test
    public void testSetMagnificationConnection() throws Exception {
        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        IMagnificationConnection connection = Mockito.mock(
                IMagnificationConnection.class);

        manager.setMagnificationConnection(connection);

        verify(mMockService).setMagnificationConnection(connection);
    }

    @Test
    public void testGetDefaultValueOfFocusAppearanceData() {
        AccessibilityManager manager =
                new AccessibilityManager(mInstrumentation.getContext(), mHandler, null,
                        UserHandle.USER_CURRENT, false);

        assertEquals(mFocusStrokeWidthDefaultValue,
                manager.getAccessibilityFocusStrokeWidth());
        assertEquals(mFocusColorDefaultValue,
                manager.getAccessibilityFocusColor());
    }

    @Test
    public void testRegisterAccessibilityProxy() throws Exception {
        // Accessibility does not need to be enabled for a proxy to be registered.
        AccessibilityManager manager =
                new AccessibilityManager(mInstrumentation.getContext(), mHandler, mMockService,
                        UserHandle.USER_CURRENT, true);


        ArrayList<AccessibilityServiceInfo> infos = new ArrayList<>();
        infos.add(new AccessibilityServiceInfo());
        AccessibilityDisplayProxy proxy = new MyAccessibilityProxy(DISPLAY_ID, infos);
        manager.registerDisplayProxy(proxy);
        // Cannot access proxy.mServiceClient directly due to visibility.
        verify(mMockService).registerProxyForDisplay(any(IAccessibilityServiceClient.class),
                any(Integer.class));
    }

    @Test
    public void testUnregisterAccessibilityProxy() throws Exception {
        // Accessibility does not need to be enabled for a proxy to be registered.
        final AccessibilityManager manager =
                new AccessibilityManager(mInstrumentation.getContext(), mHandler, mMockService,
                        UserHandle.USER_CURRENT, true);

        final ArrayList<AccessibilityServiceInfo> infos = new ArrayList<>();
        infos.add(new AccessibilityServiceInfo());

        final AccessibilityDisplayProxy proxy = new MyAccessibilityProxy(DISPLAY_ID, infos);
        manager.registerDisplayProxy(proxy);
        manager.unregisterDisplayProxy(proxy);
        verify(mMockService).unregisterProxyForDisplay(proxy.getDisplayId());
    }

    @Test
    public void getA11yFeatureToTileMap_catchRemoteExceptionAndRethrow() throws Exception {
        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        doThrow(new RemoteException(new SecurityException()))
                .when(mMockService)
                .getA11yFeatureToTileMap(anyInt());

        Throwable rethrownException = assertThrows(RuntimeException.class,
                () -> manager.getA11yFeatureToTileMap(UserHandle.USER_CURRENT));
        assertThat(rethrownException.getCause().getCause()).isInstanceOf(SecurityException.class);
    }

    @Test
    public void getA11yFeatureToTileMap_verifyServiceMethodCalled() throws Exception {
        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        Bundle bundle = new Bundle();
        bundle.putParcelable(
                COLOR_INVERSION_COMPONENT_NAME.flattenToString(),
                COLOR_INVERSION_TILE_COMPONENT_NAME);
        bundle.putParcelable(
                DALTONIZER_COMPONENT_NAME.flattenToString(),
                DALTONIZER_TILE_COMPONENT_NAME);
        when(mMockService.getA11yFeatureToTileMap(UserHandle.USER_CURRENT)).thenReturn(bundle);

        assertThat(manager.getA11yFeatureToTileMap(UserHandle.USER_CURRENT))
                .containsExactlyEntriesIn(Map.of(
                        COLOR_INVERSION_COMPONENT_NAME, COLOR_INVERSION_TILE_COMPONENT_NAME,
                        DALTONIZER_COMPONENT_NAME, DALTONIZER_TILE_COMPONENT_NAME
                ));
        verify(mMockService).getA11yFeatureToTileMap(UserHandle.USER_CURRENT);
    }

    @Test
    public void enableShortcutsForTargets_catchRemoteExceptionAndRethrow() throws Exception {
        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        doThrow(new RemoteException(new SecurityException()))
                .when(mMockService)
                .enableShortcutsForTargets(anyBoolean(), anyInt(), anyList(), anyInt());

        Throwable rethrownException = assertThrows(RuntimeException.class,
                () -> manager.enableShortcutsForTargets(
                        /* enable= */ false,
                        HARDWARE,
                        Set.of(DALTONIZER_COMPONENT_NAME.flattenToString()),
                        UserHandle.USER_CURRENT
                ));
        assertThat(rethrownException.getCause().getCause()).isInstanceOf(SecurityException.class);
    }

    @Test
    public void enableShortcutsForTargets_verifyServiceMethodCalled() throws Exception {
        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        int shortcutTypes = HARDWARE | UserShortcutType.TRIPLETAP;

        manager.enableShortcutsForTargets(
                /* enable= */ false,
                shortcutTypes,
                Set.of(DALTONIZER_COMPONENT_NAME.flattenToString()),
                UserHandle.USER_CURRENT
        );

        verify(mMockService).enableShortcutsForTargets(
                /* enable= */ false,
                shortcutTypes,
                List.of(DALTONIZER_COMPONENT_NAME.flattenToString()),
                UserHandle.USER_CURRENT
        );
    }

    @Test
    public void performAccessibilityShortcut_callToService_defaultTypeIsHardware()
            throws Exception {
        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);

        manager.performAccessibilityShortcut();

        verify(mMockService).performAccessibilityShortcut(
                eq(Display.DEFAULT_DISPLAY), eq(HARDWARE), isNull());
    }

    @Test
    public void performAccessibilityShortcut_callToService_typeParameterMatches() throws Exception {
        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        int display = Display.DEFAULT_DISPLAY;
        String name = LABEL;

        for (int type: ShortcutConstants.USER_SHORTCUT_TYPES) {
            manager.performAccessibilityShortcut(display, type, name);

            verify(mMockService).performAccessibilityShortcut(display, type, name);
        }
    }

    private class MyAccessibilityProxy extends AccessibilityDisplayProxy {
        MyAccessibilityProxy(int displayId,
                @NonNull List<AccessibilityServiceInfo> serviceInfos) {
            super(displayId, Executors.newSingleThreadExecutor(), serviceInfos);
        }

        @Override
        public void onAccessibilityEvent(@NonNull AccessibilityEvent event) {

        }

        @Override
        public void onProxyConnected() {

        }

        @Override
        public void interrupt() {

        }
    }

    @Test
    @EnableFlags(Flags.FLAG_FILTER_ACCESSIBILITY_EVENTS)
    public void testIsEventTypeRelevant_FlagEnabled() throws Exception {
        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        // Default relevant event types is TYPES_ALL_MASK
        assertThat(manager.isEventTypeRelevant(AccessibilityEvent.TYPE_VIEW_CLICKED)).isTrue();

        // Update relevant event types to only TYPE_VIEW_CLICKED
        manager.getClient().setRelevantEventTypes(AccessibilityEvent.TYPE_VIEW_CLICKED);
        mHandler.sendAllMessages();

        assertThat(manager.isEventTypeRelevant(AccessibilityEvent.TYPE_VIEW_CLICKED)).isTrue();
        assertThat(manager.isEventTypeRelevant(
                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED)).isFalse();
    }

    @Test
    @DisableFlags(Flags.FLAG_FILTER_ACCESSIBILITY_EVENTS)
    public void testIsEventTypeRelevant_FlagDisabled() throws Exception {
        AccessibilityManager manager = createManager(WITH_A11Y_ENABLED);
        // Default relevant event types is TYPES_ALL_MASK
        assertThat(manager.isEventTypeRelevant(AccessibilityEvent.TYPE_VIEW_CLICKED)).isTrue();

        // Update relevant event types to only TYPE_VIEW_CLICKED
        manager.getClient().setRelevantEventTypes(AccessibilityEvent.TYPE_VIEW_CLICKED);
        mHandler.sendAllMessages();

        // Should return true for ALL event types because it behaves like isEnabled()
        // when flag is disabled
        assertThat(manager.isEventTypeRelevant(AccessibilityEvent.TYPE_VIEW_CLICKED)).isTrue();
        assertThat(manager.isEventTypeRelevant(
                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED)).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_CROSS_USER_CURRENT_TO_SYSTEM_CONTEXTS)
    public void testGetInstance_withInteractAcrossUsers_flagEnabled_returnsContextUserId()
            throws Exception {
        Context mockContext = Mockito.mock(Context.class);
        when(mockContext.getMainLooper()).thenReturn(Looper.getMainLooper());
        when(mockContext.getResources()).thenReturn(
                mInstrumentation.getContext().getResources());
        when(mockContext.getApplicationContext()).thenReturn(mockContext);
        when(mockContext.getUserId()).thenReturn(10);
        when(mockContext.checkCallingOrSelfPermission(anyString()))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mockContext.checkCallingOrSelfPermission(
                eq(android.Manifest.permission.INTERACT_ACROSS_USERS)))
                        .thenReturn(PackageManager.PERMISSION_GRANTED);

        AccessibilityManager manager = AccessibilityManager.getInstance(mockContext);

        Field userIdField = AccessibilityManager.class.getDeclaredField("mUserId");
        userIdField.setAccessible(true);
        int assignedUserId = (int) userIdField.get(manager);

        assertThat(assignedUserId).isEqualTo(10);
    }

    @Test
    @DisableFlags(Flags.FLAG_RESTRICT_CROSS_USER_CURRENT_TO_SYSTEM_CONTEXTS)
    public void testGetInstance_withInteractAcrossUsers_flagDisabled_fallsBackToUserCurrent()
            throws Exception {
        Context mockContext = Mockito.mock(Context.class);
        when(mockContext.getMainLooper()).thenReturn(Looper.getMainLooper());
        when(mockContext.getResources()).thenReturn(
                mInstrumentation.getContext().getResources());
        when(mockContext.getApplicationContext()).thenReturn(mockContext);
        when(mockContext.getUserId()).thenReturn(10);
        when(mockContext.checkCallingOrSelfPermission(anyString()))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mockContext.checkCallingOrSelfPermission(
                eq(android.Manifest.permission.INTERACT_ACROSS_USERS)))
                        .thenReturn(PackageManager.PERMISSION_GRANTED);

        AccessibilityManager manager = AccessibilityManager.getInstance(mockContext);

        Field userIdField = AccessibilityManager.class.getDeclaredField("mUserId");
        userIdField.setAccessible(true);
        int assignedUserId = (int) userIdField.get(manager);

        assertThat(assignedUserId).isEqualTo(UserHandle.USER_CURRENT);
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_CROSS_USER_CURRENT_TO_SYSTEM_CONTEXTS)
    public void
            testGetInstance_withInteractAcrossUsersAndSystem_flagEnabled_fallsBackToUserCurrent()
            throws Exception {
        Context mockContext = Mockito.mock(Context.class);
        when(mockContext.getMainLooper()).thenReturn(Looper.getMainLooper());
        when(mockContext.getResources()).thenReturn(
                mInstrumentation.getContext().getResources());
        when(mockContext.getApplicationContext()).thenReturn(mockContext);
        when(mockContext.getUserId()).thenReturn(UserHandle.USER_SYSTEM);
        when(mockContext.checkCallingOrSelfPermission(anyString()))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mockContext.checkCallingOrSelfPermission(
                eq(android.Manifest.permission.INTERACT_ACROSS_USERS)))
                        .thenReturn(PackageManager.PERMISSION_GRANTED);

        AccessibilityManager manager = AccessibilityManager.getInstance(mockContext);

        Field userIdField = AccessibilityManager.class.getDeclaredField("mUserId");
        userIdField.setAccessible(true);
        int assignedUserId = (int) userIdField.get(manager);

        assertThat(assignedUserId).isEqualTo(UserHandle.USER_CURRENT);
    }
}
