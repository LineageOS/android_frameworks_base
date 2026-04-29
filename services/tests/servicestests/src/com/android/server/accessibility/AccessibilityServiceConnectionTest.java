/*
 ** Copyright 2017, The Android Open Source Project
 **
 ** Licensed under the Apache License, Version 2.0 (the "License");
 ** you may not use this file except in compliance with the License.
 ** You may obtain a copy of the License at
 **
 **     http://www.apache.org/licenses/LICENSE-2.0
 **
 ** Unless required by applicable law or agreed to in writing, software
 ** distributed under the License is distributed on an "AS IS" BASIS,
 ** WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 ** See the License for the specific language governing permissions and
 ** limitations under the License.
 */

package com.android.server.accessibility;

import static android.content.IntentFilter.SYSTEM_HIGH_PRIORITY;

import static com.google.common.truth.Truth.assertThat;


import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.AccessibilityTrace;
import android.accessibilityservice.BrailleDisplayController;
import android.accessibilityservice.GestureDescription;
import android.accessibilityservice.IAccessibilityServiceClient;
import android.accessibilityservice.IBrailleDisplayConnection;
import android.accessibilityservice.IBrailleDisplayController;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.ParceledListSlice;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerGlobal;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.IPowerManager;
import android.os.IThermalService;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.test.FakePermissionEnforcer;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.test.mock.MockContentResolver;
import android.testing.DexmakerShareClassLoaderRule;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.DisplayAdjustments;
import android.view.KeyEvent;
import android.view.WindowManager;

import com.android.internal.util.test.FakeSettingsProvider;
import com.android.server.accessibility.magnification.MagnificationProcessor;
import com.android.server.accessibility.test.MessageCapturingHandler;
import com.android.server.wm.ActivityTaskManagerInternal;
import com.android.server.wm.WindowManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tests for AccessibilityServiceConnection
 */
public class AccessibilityServiceConnectionTest {
    static final ComponentName COMPONENT_NAME = new ComponentName(
            "com.android.server.accessibility", "AccessibilityServiceConnectionTest");
    static final int SERVICE_ID = 42;

    // Mock package-private AccessibilityUserState class
    @Rule
    public final DexmakerShareClassLoaderRule mDexmakerShareClassLoaderRule =
            new DexmakerShareClassLoaderRule();

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    AccessibilityServiceConnection mConnection;

    @Mock AccessibilityUserState mMockUserState;
    @Mock Context mMockContext;
    AccessibilityServiceInfo mServiceInfo;
    @Mock ResolveInfo mMockResolveInfo;
    @Mock AccessibilitySecurityPolicy mMockSecurityPolicy;
    @Mock
    AccessibilityWindowManager mMockA11yWindowManager;
    @Mock
    ActivityTaskManagerInternal mMockActivityTaskManagerInternal;
    @Mock
    AbstractAccessibilityServiceConnection.SystemSupport mMockSystemSupport;
    @Mock
    AccessibilityTrace mMockA11yTrace;
    @Mock
    WindowManagerInternal mMockWindowManagerInternal;
    @Mock
    SystemActionPerformer mMockSystemActionPerformer;
    @Mock
    KeyEventDispatcher mMockKeyEventDispatcher;
    @Mock
    MagnificationProcessor mMockMagnificationProcessor;
    @Mock
    IBinder mMockIBinder;
    @Mock
    IAccessibilityServiceClient mMockServiceClient;
    @Mock
    IBrailleDisplayController mMockBrailleDisplayController;
    @Mock
    MotionEventInjector mMockMotionEventInjector;
    FakePermissionEnforcer mFakePermissionEnforcer = new FakePermissionEnforcer();

    MessageCapturingHandler mHandler = new MessageCapturingHandler(null);
    MockContentResolver mContentResolver;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        when(mMockSystemSupport.getKeyEventDispatcher()).thenReturn(mMockKeyEventDispatcher);
        when(mMockSystemSupport.getMagnificationProcessor())
                .thenReturn(mMockMagnificationProcessor);
        when(mMockSystemSupport.getMotionEventInjectorForDisplayLocked(
                Display.DEFAULT_DISPLAY)).thenReturn(mMockMotionEventInjector);

        mServiceInfo = spy(new AccessibilityServiceInfo());
        when(mServiceInfo.getResolveInfo()).thenReturn(mMockResolveInfo);
        mMockResolveInfo.serviceInfo = mock(ServiceInfo.class);
        mMockResolveInfo.serviceInfo.applicationInfo = mock(ApplicationInfo.class);
        mMockResolveInfo.serviceInfo.applicationInfo.packageName = COMPONENT_NAME.getPackageName();

        when(mMockIBinder.queryLocalInterface(any())).thenReturn(mMockServiceClient);
        when(mMockA11yTrace.isA11yTracingEnabled()).thenReturn(false);
        when(mMockContext.getSystemService(Context.DISPLAY_SERVICE))
                .thenReturn(new DisplayManager(mMockContext));
        when(mMockContext.getSystemService(Context.PERMISSION_ENFORCER_SERVICE))
                .thenReturn(mFakePermissionEnforcer);

        mContentResolver = new MockContentResolver();
        mContentResolver.addProvider(Settings.AUTHORITY, new FakeSettingsProvider());
        when(mMockContext.getContentResolver()).thenReturn(mContentResolver);

        mConnection = new AccessibilityServiceConnection(mMockUserState, mMockContext,
                        COMPONENT_NAME, mServiceInfo, SERVICE_ID, mHandler, new Object(),
                        mMockSecurityPolicy, mMockSystemSupport, mMockA11yTrace,
                        mMockWindowManagerInternal, mMockSystemActionPerformer,
                        mMockA11yWindowManager, mMockActivityTaskManagerInternal);
        when(mMockSecurityPolicy.canPerformGestures(mConnection)).thenReturn(true);
        when(mMockSecurityPolicy.checkAccessibilityAccess(mConnection)).thenReturn(true);
        when(mMockContext.bindServiceAsUser(any(), any(), anyInt(), any())).thenReturn(true);

        // Ensure the mock userState returns real collections so our add/remove calls work
        Set<ComponentName> bindingServices = new HashSet<>();
        Set<ComponentName> crashedServices = new HashSet<>();
        Set<AccessibilityServiceConnection> connections = new HashSet<>();
        when(mMockUserState.getBindingServicesLocked()).thenReturn(bindingServices);
        when(mMockUserState.getCrashedServicesLocked()).thenReturn(crashedServices);
        when(mMockUserState.getServiceConnections()).thenReturn(connections);
    }

    @After
    public void tearDown() {
        mHandler.removeAllMessages();
    }


    @Test
    public void bindAndConnect_happyPath_initializesService() throws RemoteException {
        // Setup global state so service is enabled and binding
        when(mMockUserState.getEnabledServicesLocked())
                .thenReturn(new HashSet<>(Arrays.asList(COMPONENT_NAME)));
        setServiceBinding(COMPONENT_NAME);

        // Start binding and trigger connection
        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);

        // Process the initialization message
        mHandler.sendAllMessages();

        // verify that the token was consumed
        assertThat(mMockUserState.getBindingServicesLocked()).isEmpty();
        // verify that the cross-process init call was made to the service
        verify(mMockServiceClient).init(any(), eq(SERVICE_ID), any());
        // verify that the connection state is healthy
        assertThat(mConnection.isConnectedLocked()).isTrue();
    }

    @Test
    public void bind_requestsContextToBindService() {
        mConnection.bindLocked();
        verify(mMockContext).bindServiceAsUser(any(Intent.class), eq(mConnection),
                eq(Context.BIND_AUTO_CREATE
                        | Context.BIND_FOREGROUND_SERVICE_WHILE_AWAKE
                        | Context.BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS
                        | Context.BIND_INCLUDE_CAPABILITIES),
                any(UserHandle.class));
    }

    @Test
    public void unbind_requestsContextToUnbindService() {
        mConnection.unbindLocked();
        verify(mMockContext).unbindService(mConnection);
    }

    @Test
    public void bindConnectUnbind_linksAndUnlinksToServiceDeath() throws RemoteException {
        setServiceBinding(COMPONENT_NAME);
        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);
        verify(mMockIBinder).linkToDeath(eq(mConnection), anyInt());
        mConnection.unbindLocked();
        verify(mMockIBinder).unlinkToDeath(eq(mConnection), anyInt());
    }

    @EnableFlags(Flags.FLAG_FIX_A11Y_SERVICE_CONNECTION_RACE)
    @Test
    public void onServiceConnected_calledTwiceWithSameBinder_queuesInitializeOnlyOnce() {
        setServiceBinding(COMPONENT_NAME);
        mConnection.bindLocked();

        // First callback from OS
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);
        // Second redundant callback from OS with the same binder
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);

        // Verify only one initialization message was queued
        assertThat(mHandler.timedMessages).hasSize(1);
    }

    /**
     * A connection is unbound (reset), but its delayed onServiceConnected or
     * initializeService message arrives later. This "Ghost" connection must not steal
     * the binding token from a new, healthy connection.
     */
    @EnableFlags(Flags.FLAG_FIX_A11Y_SERVICE_CONNECTION_RACE)
    @Test
    public void initializeService_ghostConnection_doesNotStealBindingToken()
            throws RemoteException {
        // 1. Connection A starts binding
        setServiceBinding(COMPONENT_NAME);
        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);

        // 2. Connection A is rapidly reset (unbound/crashed)
        mConnection.resetLocked();
        // Clear invocations because resetLocked() may call mClient.init(null) for cleanup.
        // We only want to verify that the subsequent initializeService() doesn't call it.
        Mockito.clearInvocations(mMockServiceClient);

        // 3. A new connection (Connection B) would have put the component back in bindingServices.
        // We simulate this by ensuring the component is in the set via stubbing.
        when(mMockUserState.getBindingServicesLocked())
                .thenReturn(new HashSet<>(Arrays.asList(COMPONENT_NAME)));

        // 4. Connection A's delayed initializeService() message finally runs.
        mHandler.sendAllMessages();

        // 5. VERIFICATION: Connection A (the ghost) should have realized it was reset
        // and exited early without removing the component from bindingServices.
        assertThat(mMockUserState.getBindingServicesLocked()).contains(COMPONENT_NAME);

        // Ensure that the ghost connection never attempted to perform the cross-process init.
        verify(mMockServiceClient, never()).init(any(), anyInt(), any());
    }

    /**
     * If a duplicate initialization message runs but the binding token is already gone
     * (because a previous message consumed it), it must not trigger a fake crash
     * if the connection itself is still healthy (mClient != null).
     */
    @EnableFlags(Flags.FLAG_FIX_A11Y_SERVICE_CONNECTION_RACE)
    @Test
    public void initializeService_missingTokenButHealthyClient_doesNotTriggerCrash() {
        setServiceBinding(COMPONENT_NAME);
        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);

        // Simulate that a previous initializeService message already consumed the token
        when(mMockUserState.getBindingServicesLocked()).thenReturn(new HashSet<>());
        when(mMockUserState.getCrashedServicesLocked()).thenReturn(new HashSet<>());

        // Run the duplicate initializeService message
        mHandler.sendAllMessages();

        // Verify that binderDied was NOT called. If it was called, crashed would be true
        // and resetLocked would have cleared the client.
        assertThat(mConnection.getServiceInfo().crashed).isFalse();
        assertThat(mConnection.isConnectedLocked()).isTrue();
    }

    @Test
    public void connectedServiceCrashedAndRestarted_crashReportedInServiceInfo() {
        setServiceBinding(COMPONENT_NAME);
        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);
        mHandler.sendAllMessages();
        assertThat(mConnection.getServiceInfo().crashed).isFalse();

        mConnection.binderDied();
        assertThat(mConnection.getServiceInfo().crashed).isTrue();

        // Simulate a new connection correctly by providing a new binder to represent the
        // restarted process.
        IBinder newMockBinder = mock(IBinder.class);
        when(newMockBinder.queryLocalInterface(any())).thenReturn(mMockServiceClient);

        // Stub the binding services to contain the component, as if the OS just requested
        // a restart.
        when(mMockUserState.getBindingServicesLocked())
                .thenReturn(new HashSet<>(Arrays.asList(COMPONENT_NAME)));

        mConnection.onServiceConnected(COMPONENT_NAME, newMockBinder);
        mHandler.sendAllMessages();
        assertThat(mConnection.getServiceInfo().crashed).isFalse();
    }


    @Test
    public void onServiceConnected_addsWindowTokens() {
        setServiceBinding(COMPONENT_NAME);
        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);

        DisplayManager displayManager =
                (DisplayManager) mMockContext.getSystemService(Context.DISPLAY_SERVICE);
        int displayCount = displayManager.getDisplays().length;
        verify(mMockWindowManagerInternal, times(displayCount)).addWindowToken(
                any(), eq(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY),
                anyInt(), eq(null));
    }

    private void setServiceBinding(ComponentName componentName) {
        when(mMockUserState.getBindingServicesLocked())
                .thenReturn(new HashSet<>(Arrays.asList(componentName)));
        when(mMockUserState.getCrashedServicesLocked())
                .thenReturn(new HashSet<>());
        when(mMockUserState.getServiceConnections())
                .thenReturn(new HashSet<>(Arrays.asList(mConnection)));
    }

    @Test
    public void binderDied_keysGetFlushed() {
        setServiceBinding(COMPONENT_NAME);
        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);
        mConnection.binderDied();
        assertThat(mConnection.getServiceInfo().crashed).isTrue();
        verify(mMockKeyEventDispatcher).flush(mConnection);
    }

    @Test
    public void unbindLocked_eventuallyFlushesPendingKeysByTimeout() {
        // 1. Setup a real dispatcher instead of a mock for this test
        final int msgSendFrameworkKeyEvent = 42;
        final MessageCapturingHandler inputFilterHandler =
                new MessageCapturingHandler(mHandler.getLooper(), null);
        final MessageCapturingHandler timeoutHandler =
                new MessageCapturingHandler(mHandler.getLooper(), null);
        // PowerManager is final and cannot be mocked, so we create a real one with mocked services
        final IPowerManager mockPowerManagerService = mock(IPowerManager.class);
        final IThermalService mockThermalService = mock(IThermalService.class);
        final PowerManager powerManager =
                new PowerManager(
                        mock(Context.class),
                        mockPowerManagerService,
                        mockThermalService,
                        new Handler(mHandler.getLooper()));
        final KeyEventDispatcher realDispatcher =
                new KeyEventDispatcher(
                        inputFilterHandler,
                        msgSendFrameworkKeyEvent,
                        new Object(),
                        powerManager,
                        timeoutHandler);
        when(mMockSystemSupport.getKeyEventDispatcher()).thenReturn(realDispatcher);
        // Bind service
        setServiceBinding(COMPONENT_NAME);
        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);
        // Configure the service to filter key events; otherwise, `pendingKeyEvent` will be null
        // inside the call of `notifyKeyEventLocked`
        mServiceInfo.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        mConnection.setDynamicallyConfigurableProperties(mServiceInfo);
        when(mServiceInfo.getCapabilities())
                .thenReturn(AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_FILTER_KEY_EVENTS);

        // 2. Send a key event that the service "receives" but doesn't handle yet
        final KeyEvent event = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE);
        boolean accepted =
                realDispatcher.notifyKeyEventLocked(
                        event, 0, Collections.singletonList(mConnection));
        assertThat(accepted).isTrue();
        // 3. Unbind the service (this is where our fix removed the immediate flush)
        mConnection.unbindLocked();
        // 4. Verify the key IS NOT flushed immediately (verifies our fix works)
        assertThat(inputFilterHandler.hasMessages(msgSendFrameworkKeyEvent)).isFalse();
        // 5. Simulate the timeout (500ms) by capturing the timeout message and handling it
        assertThat(timeoutHandler.timedMessages).hasSize(1);
        realDispatcher.handleMessage(timeoutHandler.timedMessages.get(0).first);

        // 6. Verify the key IS eventually flushed to the input filter by the dispatcher's timeout
        assertThat(inputFilterHandler.hasMessages(msgSendFrameworkKeyEvent)).isTrue();
    }

    @Test
    public void connectedService_notInEnabledServiceList_doNotInitClient()
            throws RemoteException {
        when(mMockUserState.getEnabledServicesLocked())
                .thenReturn(Collections.emptySet());
        setServiceBinding(COMPONENT_NAME);

        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);
        mHandler.sendAllMessages();
        verify(mMockSystemSupport, times(2)).onClientChangeLocked(false);
        verify(mMockServiceClient, times(0)).init(any(), anyInt(), any());
    }

    @Test
    public void sendGesture_touchableDevice_injectEvents_fromAccessibilityTool() {
        when(mMockWindowManagerInternal.isTouchOrFaketouchDevice()).thenReturn(true);
        when(mServiceInfo.isAccessibilityTool()).thenReturn(true);
        setServiceBinding(COMPONENT_NAME);
        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);

        ParceledListSlice parceledListSlice = mock(ParceledListSlice.class);
        List<GestureDescription.GestureStep> gestureSteps = mock(List.class);
        when(parceledListSlice.getList()).thenReturn(gestureSteps);
        mConnection.dispatchGesture(0, parceledListSlice, Display.DEFAULT_DISPLAY);

        verify(mMockMotionEventInjector).injectEvents(gestureSteps, mMockServiceClient, 0,
                Display.DEFAULT_DISPLAY, true);
    }

    @Test
    public void sendGesture_touchableDevice_injectEvents_fromNonTool() {
        when(mMockWindowManagerInternal.isTouchOrFaketouchDevice()).thenReturn(true);
        when(mServiceInfo.isAccessibilityTool()).thenReturn(false);
        setServiceBinding(COMPONENT_NAME);
        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);

        ParceledListSlice parceledListSlice = mock(ParceledListSlice.class);
        List<GestureDescription.GestureStep> gestureSteps = mock(List.class);
        when(parceledListSlice.getList()).thenReturn(gestureSteps);
        mConnection.dispatchGesture(0, parceledListSlice, Display.DEFAULT_DISPLAY);

        verify(mMockMotionEventInjector).injectEvents(gestureSteps, mMockServiceClient, 0,
                Display.DEFAULT_DISPLAY, false);
    }

    @Test
    public void sendGesture_untouchableDevice_performGestureResultFailed()
            throws RemoteException {
        when(mMockWindowManagerInternal.isTouchOrFaketouchDevice()).thenReturn(false);
        when(mServiceInfo.isAccessibilityTool()).thenReturn(true);
        setServiceBinding(COMPONENT_NAME);
        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);

        ParceledListSlice parceledListSlice = mock(ParceledListSlice.class);
        List<GestureDescription.GestureStep> gestureSteps = mock(List.class);
        when(parceledListSlice.getList()).thenReturn(gestureSteps);
        mConnection.dispatchGesture(0, parceledListSlice, Display.DEFAULT_DISPLAY);

        verify(mMockMotionEventInjector, never()).injectEvents(gestureSteps, mMockServiceClient, 0,
                Display.DEFAULT_DISPLAY, true);
        verify(mMockServiceClient).onPerformGestureResult(0, false);
    }

    @Test
    public void sendGesture_invalidDisplay_performGestureResultFailed()
            throws RemoteException {
        setServiceBinding(COMPONENT_NAME);
        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);

        ParceledListSlice parceledListSlice = mock(ParceledListSlice.class);
        List<GestureDescription.GestureStep> gestureSteps = mock(List.class);
        when(parceledListSlice.getList()).thenReturn(gestureSteps);
        mConnection.dispatchGesture(0, parceledListSlice, Display.INVALID_DISPLAY);

        verify(mMockServiceClient).onPerformGestureResult(0, false);
    }

    @Test
    public void unbind_resetAllMagnification() {
        mConnection.unbindLocked();
        verify(mMockMagnificationProcessor).resetAllIfNeeded(anyInt());
    }

    @Test
    public void binderDied_resetAllMagnification() {
        setServiceBinding(COMPONENT_NAME);
        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);

        mConnection.binderDied();

        verify(mMockMagnificationProcessor).resetAllIfNeeded(anyInt());
    }

    @Test
    @RequiresFlagsEnabled(android.view.accessibility.Flags.FLAG_BRAILLE_DISPLAY_HID)
    public void connectBluetoothBrailleDisplay() throws Exception {
        mFakePermissionEnforcer.grant(Manifest.permission.BLUETOOTH_CONNECT);
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        final String macAddress = "00:11:22:33:AA:BB";
        final byte[] descriptor = {0x05, 0x41};
        Bundle bd = new Bundle();
        bd.putString(BrailleDisplayController.TEST_BRAILLE_DISPLAY_HIDRAW_PATH, "/dev/null");
        bd.putByteArray(BrailleDisplayController.TEST_BRAILLE_DISPLAY_DESCRIPTOR, descriptor);
        bd.putString(BrailleDisplayController.TEST_BRAILLE_DISPLAY_UNIQUE_ID, macAddress);
        bd.putBoolean(BrailleDisplayController.TEST_BRAILLE_DISPLAY_BUS_BLUETOOTH, true);
        mConnection.setTestBrailleDisplayData(List.of(bd));

        mConnection.connectBluetoothBrailleDisplay(macAddress, mMockBrailleDisplayController);

        ArgumentCaptor<IBrailleDisplayConnection> connection =
                ArgumentCaptor.forClass(IBrailleDisplayConnection.class);
        verify(mMockBrailleDisplayController).onConnected(connection.capture(), eq(descriptor));
        // Cleanup the connection.
        connection.getValue().disconnect();
    }

    @Test
    @RequiresFlagsEnabled(android.view.accessibility.Flags.FLAG_BRAILLE_DISPLAY_HID)
    public void connectBluetoothBrailleDisplay_throwsForMissingBluetoothConnectPermission() {
        assertThrows(SecurityException.class,
                () -> mConnection.connectBluetoothBrailleDisplay("unused",
                        mMockBrailleDisplayController));
    }

    @Test
    @RequiresFlagsEnabled(android.view.accessibility.Flags.FLAG_BRAILLE_DISPLAY_HID)
    public void connectBluetoothBrailleDisplay_throwsForNullMacAddress() {
        mFakePermissionEnforcer.grant(Manifest.permission.BLUETOOTH_CONNECT);
        assertThrows(NullPointerException.class,
                () -> mConnection.connectBluetoothBrailleDisplay(null,
                        mMockBrailleDisplayController));
    }

    @Test
    @RequiresFlagsEnabled(android.view.accessibility.Flags.FLAG_BRAILLE_DISPLAY_HID)
    public void connectBluetoothBrailleDisplay_throwsForMisformattedMacAddress() {
        mFakePermissionEnforcer.grant(Manifest.permission.BLUETOOTH_CONNECT);
        assertThrows(IllegalArgumentException.class,
                () -> mConnection.connectBluetoothBrailleDisplay("12:34",
                        mMockBrailleDisplayController));
    }

    @Test
    @RequiresFlagsEnabled(android.view.accessibility.Flags.FLAG_BRAILLE_DISPLAY_HID)
    public void connectUsbBrailleDisplay() throws Exception {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        final String serialNumber = "myUsbDevice";
        final byte[] descriptor = {0x05, 0x41};
        Bundle bd = new Bundle();
        bd.putString(BrailleDisplayController.TEST_BRAILLE_DISPLAY_HIDRAW_PATH, "/dev/null");
        bd.putByteArray(BrailleDisplayController.TEST_BRAILLE_DISPLAY_DESCRIPTOR, descriptor);
        bd.putString(BrailleDisplayController.TEST_BRAILLE_DISPLAY_UNIQUE_ID, serialNumber);
        bd.putBoolean(BrailleDisplayController.TEST_BRAILLE_DISPLAY_BUS_BLUETOOTH, false);
        mConnection.setTestBrailleDisplayData(List.of(bd));
        UsbDevice usbDevice = Mockito.mock(UsbDevice.class);
        when(usbDevice.getSerialNumber()).thenReturn(serialNumber);
        UsbManager usbManager = Mockito.mock(UsbManager.class);
        when(mMockContext.getSystemService(Context.USB_SERVICE)).thenReturn(usbManager);
        when(usbManager.hasPermission(eq(usbDevice), eq(COMPONENT_NAME.getPackageName()),
                anyInt(), anyInt())).thenReturn(true);

        mConnection.connectUsbBrailleDisplay(usbDevice, mMockBrailleDisplayController);

        ArgumentCaptor<IBrailleDisplayConnection> connection =
                ArgumentCaptor.forClass(IBrailleDisplayConnection.class);
        verify(mMockBrailleDisplayController).onConnected(connection.capture(), eq(descriptor));
        // Cleanup the connection.
        connection.getValue().disconnect();
    }

    @Test
    @RequiresFlagsEnabled(android.view.accessibility.Flags.FLAG_BRAILLE_DISPLAY_HID)
    public void connectUsbBrailleDisplay_throwsForMissingUsbPermission() {
        UsbManager usbManager = Mockito.mock(UsbManager.class);
        when(mMockContext.getSystemService(Context.USB_SERVICE)).thenReturn(usbManager);
        when(usbManager.hasPermission(any(UsbDevice.class), eq(COMPONENT_NAME.getPackageName()),
                anyInt(), anyInt())).thenReturn(false);

        assertThrows(SecurityException.class,
                () -> mConnection.connectUsbBrailleDisplay(Mockito.mock(UsbDevice.class),
                        mMockBrailleDisplayController));
    }

    @Test
    @RequiresFlagsEnabled(android.view.accessibility.Flags.FLAG_BRAILLE_DISPLAY_HID)
    public void connectUsbBrailleDisplay_throwsForNullDevice() {
        assertThrows(NullPointerException.class,
                () -> mConnection.connectUsbBrailleDisplay(null, mMockBrailleDisplayController));
    }

    @Test
    @RequiresFlagsEnabled(android.view.accessibility.Flags.FLAG_BRAILLE_DISPLAY_HID)
    public void connectUsbBrailleDisplay_callsOnConnectionFailedForEmptySerialNumber()
            throws Exception {
        UsbManager usbManager = Mockito.mock(UsbManager.class);
        when(mMockContext.getSystemService(Context.USB_SERVICE)).thenReturn(usbManager);
        when(usbManager.hasPermission(any(UsbDevice.class), eq(COMPONENT_NAME.getPackageName()),
                anyInt(), anyInt())).thenReturn(true);
        UsbDevice usbDevice = Mockito.mock(UsbDevice.class);
        when(usbDevice.getSerialNumber()).thenReturn("");

        mConnection.connectUsbBrailleDisplay(usbDevice, mMockBrailleDisplayController);

        verify(mMockBrailleDisplayController).onConnectionFailed(
                BrailleDisplayController.BrailleDisplayCallback
                        .FLAG_ERROR_BRAILLE_DISPLAY_NOT_FOUND);
    }

    @Test
    public void binderDied_resetA11yServiceInfo() {
        final int flag = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        setServiceBinding(COMPONENT_NAME);
        mConnection.bindLocked();
        mConnection.onServiceConnected(COMPONENT_NAME, mMockIBinder);
        AccessibilityServiceInfo info = mConnection.getServiceInfo();
        assertThat(info.flags & flag).isEqualTo(0);

        info = mConnection.getServiceInfo();
        info.flags |= flag;
        mConnection.setServiceInfo(info);
        assertThat(mConnection.getServiceInfo().flags & flag).isEqualTo(flag);

        mConnection.binderDied();
        assertThat(mConnection.getServiceInfo().flags & flag).isEqualTo(0);
    }

    @Test
    public void setInputMethodEnabled_checksAccessWithProvidedImeIdAndUserId() {
        final String imeId = "test_ime_id";
        final int callingUserId = UserHandle.getCallingUserId();
        mConnection.setInputMethodEnabled(imeId, true);

        verify(mMockSecurityPolicy).canEnableDisableInputMethod(
                eq(imeId), any(), eq(callingUserId));
    }

    @Test
    @EnableFlags(
            com.android.server.accessibility.Flags.FLAG_ENABLE_BRAILLE_SUW_IMMEDIATE_CONNECTIONS)
    public void bindUnbindInSuw_registerUsbReceiver() {
        // Set USER_SETUP_COMPLETE = 0 to simulate running in SUW.
        Settings.Secure.putIntForUser(mContentResolver, Settings.Secure.USER_SETUP_COMPLETE, 0,
                mMockUserState.mUserId);

        mConnection.bindLocked();

        // Register the receiver.
        ArgumentCaptor<IntentFilter> intentFilterCaptor = ArgumentCaptor.forClass(
                IntentFilter.class);
        ArgumentCaptor<BroadcastReceiver> broadcastReceiverCaptor = ArgumentCaptor.forClass(
                BroadcastReceiver.class);
        verify(mMockContext).registerReceiver(broadcastReceiverCaptor.capture(),
                intentFilterCaptor.capture());
        IntentFilter intentFilter = intentFilterCaptor.getValue();
        assertThat(intentFilter.getAction(0)).isEqualTo(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        assertThat(intentFilter.getPriority()).isEqualTo(SYSTEM_HIGH_PRIORITY);

        // Unregister the receiver.
        mConnection.unbindLocked();
        verify(mMockContext).unregisterReceiver(same(broadcastReceiverCaptor.getValue()));
    }

    @Test
    @EnableFlags(
            com.android.server.accessibility.Flags.FLAG_ENABLE_BRAILLE_SUW_IMMEDIATE_CONNECTIONS)
    public void bindOutsideSuw_dontRegisterUsbReceiver() {
        // Set USER_SETUP_COMPLETE = 1 to simulate running outside of SUW.
        Settings.Secure.putIntForUser(mContentResolver, Settings.Secure.USER_SETUP_COMPLETE, 1,
                mMockUserState.mUserId);

        mConnection.bindLocked();

        verify(mMockContext, never()).registerReceiver(any(), any());
    }

    @Test
    @EnableFlags(
            com.android.server.accessibility.Flags.FLAG_ENABLE_BRAILLE_SUW_IMMEDIATE_CONNECTIONS)
    public void sendUsbAttachedIntentInSuw_grantPermissionToUsbDevice() {
        // Set USER_SETUP_COMPLETE = 0 to simulate running in SUW.
        Settings.Secure.putIntForUser(mContentResolver, Settings.Secure.USER_SETUP_COMPLETE, 0,
                mMockUserState.mUserId);

        mConnection.bindLocked();

        // Get the registered UsbDeviceReceiver.
        ArgumentCaptor<BroadcastReceiver> usbDeviceReceiverCaptor = ArgumentCaptor.forClass(
                BroadcastReceiver.class);
        verify(mMockContext).registerReceiver(usbDeviceReceiverCaptor.capture(), any());

        // Setup USB device attach intent.
        Intent intent = new Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        UsbDevice usbDevice = Mockito.mock(UsbDevice.class);
        intent.putExtra(UsbManager.EXTRA_DEVICE, usbDevice);

        int expectedUid = 74859;
        mMockResolveInfo.serviceInfo.applicationInfo.uid = expectedUid;

        // Send intent and verify permission is granted to the USB device.
        UsbManager usbManager = Mockito.mock(UsbManager.class);
        when(mMockContext.getSystemService(Context.USB_SERVICE)).thenReturn(usbManager);
        when(mMockContext.getSystemServiceName(UsbManager.class)).thenReturn(Context.USB_SERVICE);
        usbDeviceReceiverCaptor.getValue().onReceive(mMockContext, intent);
        verify(usbManager).grantPermission(usbDevice, COMPONENT_NAME.getPackageName(), expectedUid);
    }

    @Test
    @EnableFlags(
            com.android.server.accessibility.Flags.FLAG_ENABLE_BRAILLE_SUW_IMMEDIATE_CONNECTIONS)
    public void sendUsbAttachedIntentOutsideSuw_doNotGrantPermissionToUsbDevice() {
        // Set USER_SETUP_COMPLETE = 0 to simulate running in SUW.
        Settings.Secure.putIntForUser(mContentResolver, Settings.Secure.USER_SETUP_COMPLETE, 0,
                mMockUserState.mUserId);

        mConnection.bindLocked();

        // After registering the USB receiver in SUW, set USER_SETUP_COMPLETE = 1 to simulate
        // plugging in the USB device outside of SUW.
        Settings.Secure.putIntForUser(mContentResolver, Settings.Secure.USER_SETUP_COMPLETE, 1,
                mMockUserState.mUserId);

        // Get the registered UsbDeviceReceiver.
        ArgumentCaptor<BroadcastReceiver> usbDeviceReceiverCaptor = ArgumentCaptor.forClass(
                BroadcastReceiver.class);
        verify(mMockContext).registerReceiver(usbDeviceReceiverCaptor.capture(), any());

        // Setup USB device attach intent.
        Intent intent = new Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        UsbDevice usbDevice = Mockito.mock(UsbDevice.class);
        intent.putExtra(UsbManager.EXTRA_DEVICE, usbDevice);

        // Send intent and verify permission isn't granted to the USB device because it's outside
        // the SUW.
        UsbManager usbManager = Mockito.mock(UsbManager.class);
        when(mMockContext.getSystemService(Context.USB_SERVICE)).thenReturn(usbManager);
        when(mMockContext.getSystemServiceName(UsbManager.class)).thenReturn(Context.USB_SERVICE);
        usbDeviceReceiverCaptor.getValue().onReceive(mMockContext, intent);
        verify(usbManager, never()).grantPermission(any(UsbDevice.class), anyString(), anyInt());
    }

    @Test
    @EnableFlags(
            com.android.server.accessibility.Flags.FLAG_ENABLE_BRAILLE_SUW_IMMEDIATE_CONNECTIONS)
    public void sendUsbAttachedIntentOutsideSuw_grantPermissionToSavedUsbDevice() {
        // Set USER_SETUP_COMPLETE = 0 to simulate running in SUW.
        Settings.Secure.putIntForUser(mContentResolver, Settings.Secure.USER_SETUP_COMPLETE, 0,
                mMockUserState.mUserId);

        mConnection.bindLocked();

        ArgumentCaptor<BroadcastReceiver> usbDeviceReceiverCaptor = ArgumentCaptor.forClass(
                BroadcastReceiver.class);
        verify(mMockContext).registerReceiver(usbDeviceReceiverCaptor.capture(), any());

        // Create USB device with a serial number for identification.
        UsbDevice usbDevice = Mockito.mock(UsbDevice.class);
        when(usbDevice.getSerialNumber()).thenReturn("UsbSerialNo");

        // Setup USB device attach intent.
        Intent intent = new Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        intent.putExtra(UsbManager.EXTRA_DEVICE, usbDevice);

        // Send intent to simulate the USB device was unplugged and plugged in again and verify
        // permission is granted to the device because it was previously connected.
        UsbManager usbManager = Mockito.mock(UsbManager.class);
        when(mMockContext.getSystemService(Context.USB_SERVICE)).thenReturn(usbManager);
        when(mMockContext.getSystemServiceName(UsbManager.class)).thenReturn(Context.USB_SERVICE);
        usbDeviceReceiverCaptor.getValue().onReceive(mMockContext, intent);
        verify(usbManager, times(1)).grantPermission(usbDevice, COMPONENT_NAME.getPackageName(), 0);

        // After registering the USB device in the SUW, set USER_SETUP_COMPLETE = 1 to simulate
        // plugging in the USB device again outside of SUW.
        Settings.Secure.putIntForUser(mContentResolver, Settings.Secure.USER_SETUP_COMPLETE, 1,
                mMockUserState.mUserId);

        // Reset the USB manager mock for the next call.
        Mockito.clearInvocations(usbManager);

        // Send intent to simulate the USB device was unplugged and plugged in again and verify
        // permission is granted to the device because it was previously connected.
        usbDeviceReceiverCaptor.getValue().onReceive(mMockContext, intent);
        verify(usbManager, times(1)).grantPermission(usbDevice, COMPONENT_NAME.getPackageName(), 0);
    }
}
