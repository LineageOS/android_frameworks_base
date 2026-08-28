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

package com.android.server.input;

import static android.content.PermissionChecker.PERMISSION_GRANTED;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.virtualdevice.flags.Flags;
import android.graphics.PointF;
import android.hardware.display.DisplayManagerInternal;
import android.hardware.input.AidlViewBehaviorConfig;
import android.hardware.input.AidlVirtualTouchpadButtonEvent;
import android.hardware.input.IInputDevicesChangedListener;
import android.hardware.input.IVirtualDpad;
import android.hardware.input.IVirtualKeyboard;
import android.hardware.input.IVirtualMouse;
import android.hardware.input.IVirtualTouchpad;
import android.hardware.input.IVirtualTouchscreen;
import android.hardware.input.InputManagerGlobal;
import android.hardware.input.ViewBehaviorConfig;
import android.hardware.input.VirtualGamepadMotionEvent;
import android.hardware.input.VirtualKeyEvent;
import android.hardware.input.VirtualMouseButtonEvent;
import android.hardware.input.VirtualMouseRelativeEvent;
import android.hardware.input.VirtualMouseScrollEvent;
import android.hardware.input.VirtualTouchEvent;
import android.os.Binder;
import android.os.Handler;
import android.os.RemoteException;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.testing.AndroidTestingRunner;
import android.testing.TestableContext;
import android.testing.TestableLooper;
import android.util.SparseArray;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.android.server.LocalServices;
import com.android.server.wm.WindowManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

@Presubmit
@RunWith(AndroidTestingRunner.class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
public class VirtualInputDeviceControllerTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final Binder TOKEN_1 = new Binder("deviceToken1");
    private static final Binder TOKEN_2 = new Binder("deviceToken2");
    private static final int DISPLAY_ID_1 = 1;
    private static final int DISPLAY_ID_2 = 2;
    private static final int PRODUCT_ID = 3;
    private static final int VENDOR_ID = 4;
    private static final long PTR = 5;
    private static final String LANGUAGE_TAG = "en-US";
    private static final String LAYOUT_TYPE = "qwerty";
    private static final String NAME = "testInputDeviceName";
    private static final String NAME_2 = "testInputDeviceName2";
    private static final long EVENT_TIMESTAMP = 5000L;

    private VirtualInputDeviceController mInputController;
    private TestableLooper mTestableLooper;
    private InputManagerGlobal.TestSession mInputSession;
    private final List<InputDevice> mDevices = new ArrayList<>();
    private IInputDevicesChangedListener mDevicesChangedListener;
    // deviceId -> phys
    private final SparseArray<String> mPhysByDeviceId = new SparseArray<>();
    // uniqueId -> displayId
    private final Map<String, Integer> mDisplayIdMapping = new HashMap<>();
    // phys -> uniqueId
    private final Map<String, String> mUniqueIdAssociationByPort = new HashMap<>();
    private final Set<String> mVirtualDevices = new HashSet<>();

    @Rule
    public final TestableContext mContext = spy(
            new TestableContext(getInstrumentation().getContext()));

    @Mock
    private DisplayManagerInternal mDisplayManagerInternalMock;

    private VirtualInputDeviceController.NativeWrapper mNativeWrapperMock;
    @Mock
    private InputManagerService mInputManagerService;
    @Mock
    private WindowManagerInternal mWindowManagerInternalMock;

    @Captor
    private ArgumentCaptor<InputManagerService.ConfigurationOverride> mConfigurationOverrideCaptor;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mTestableLooper = TestableLooper.get(this);
        mNativeWrapperMock = spy(new TestNativeWrapper());

        doAnswer(inv -> mDevicesChangedListener = inv.getArgument(0))
                .when(mInputManagerService).registerInputDevicesChangedListener(notNull());
        doAnswer(inv -> mDevices.stream().mapToInt(InputDevice::getId).toArray())
                .when(mInputManagerService).getInputDeviceIds();
        doAnswer(inv -> mDevices.get(inv.getArgument(0)))
                .when(mInputManagerService).getInputDevice(anyInt());
        doAnswer(inv -> mUniqueIdAssociationByPort.put(inv.getArgument(0), inv.getArgument(1)))
                .when(mInputManagerService).addUniqueIdAssociationByPort(anyString(), anyString());
        doAnswer(inv -> mUniqueIdAssociationByPort.remove(inv.getArgument(0)))
                .when(mInputManagerService).removeUniqueIdAssociationByPort(anyString());
        doAnswer(inv -> mVirtualDevices.add(inv.getArgument(0)))
                .when(mInputManagerService).addVirtualDevice(anyString());
        doAnswer(inv -> mVirtualDevices.remove(inv.getArgument(0)))
                .when(mInputManagerService).removeVirtualDevice(anyString());
        doAnswer(inv -> mPhysByDeviceId.get(inv.getArgument(0)))
                .when(mInputManagerService).getPhysicalLocationPath(anyInt());

        // Set a new instance of InputManager for testing that uses the IInputManager mock as the
        // interface to the server.
        mInputSession = InputManagerGlobal.createTestSession(mInputManagerService);

        setUpDisplay(DISPLAY_ID_1);
        setUpDisplay(DISPLAY_ID_2);
        LocalServices.removeServiceForTest(DisplayManagerInternal.class);
        LocalServices.addService(DisplayManagerInternal.class, mDisplayManagerInternalMock);
        LocalServices.removeServiceForTest(WindowManagerInternal.class);
        LocalServices.addService(WindowManagerInternal.class, mWindowManagerInternalMock);
        doReturn(Display.INVALID_DISPLAY).when(mDisplayManagerInternalMock)
                .getDisplayIdToMirror(anyInt());

        // Allow virtual devices to be created on the looper thread for testing.
        final VirtualInputDeviceController.DeviceCreationThreadVerifier threadVerifier = () -> true;
        mInputController = new VirtualInputDeviceController(mContext, mNativeWrapperMock,
                new Handler(TestableLooper.get(this).getLooper()), mInputManagerService,
                threadVerifier);
    }

    @After
    public void tearDown() {
        mInputSession.close();
        LocalServices.removeServiceForTest(WindowManagerInternal.class);
    }

    private void setUpDisplay(int displayId) {
        final String uniqueId = "uniqueId:" + displayId;
        doAnswer((inv) -> {
            final DisplayInfo displayInfo = new DisplayInfo();
            displayInfo.uniqueId = uniqueId;
            return displayInfo;
        }).when(mDisplayManagerInternalMock).getDisplayInfo(eq(displayId));
        mDisplayIdMapping.put(uniqueId, displayId);
    }

    private class TestNativeWrapper extends VirtualInputDeviceController.NativeWrapper {
        @Override
        public long openUinputMouse(String deviceName, int vendorId, int productId, String phys) {
            return addTestInputDevice(deviceName, vendorId, productId, phys);
        }

        @Override
        public long openUinputDpad(String deviceName, int vendorId, int productId, String phys) {
            return addTestInputDevice(deviceName, vendorId, productId, phys);
        }

        @Override
        public long openUinputKeyboard(String deviceName, int vendorId, int productId,
                String phys) {
            return addTestInputDevice(deviceName, vendorId, productId, phys);
        }

        @Override
        public long openUinputTouchscreen(String deviceName, int vendorId, int productId,
                String phys, int height, int width) {
            return addTestInputDevice(deviceName, vendorId, productId, phys);
        }

        @Override
        public long openUinputTouchpad(String deviceName, int vendorId,
                int productId, String phys, int height, int width, int densityXDpi,
                int densityYDpi) {
            return addTestInputDevice(deviceName, vendorId, productId, phys);
        }

        @Override
        public long openUinputGamepad(String deviceName, int vendorId,
                int productId, String phys, boolean registerTriggerAxes) {
            return addTestInputDevice(deviceName, vendorId, productId, phys);
        }

        @Override
        public long openUinputStylus(String deviceName, int vendorId, int productId, String phys,
                int height, int width) {
            return addTestInputDevice(deviceName, vendorId, productId, phys);
        }

        @Override
        public long openUinputRotaryEncoder(String deviceName, int vendorId, int productId,
                String phys) {
            return addTestInputDevice(deviceName, vendorId, productId, phys);
        }

        @Override
        public void closeUinput(long ptr) {
            // No-op for tests.
        }

        @Override
        public boolean writeDpadKeyEvent(long ptr, int androidKeyCode, int action,
                long eventTimeNanos) {
            return true;
        }

        @Override
        public boolean writeKeyEvent(long ptr, int androidKeyCode, int action,
                long eventTimeNanos) {
            return true;
        }

        @Override
        public boolean writeGamepadKeyEvent(long ptr, int androidKeyCode, int action,
                long eventTimeNanos) {
            return true;
        }

        @Override
        public boolean writeGamepadMotionEvent(long ptr, VirtualGamepadMotionEvent event) {
            return true;
        }

        @Override
        public boolean writeButtonEvent(long ptr, int buttonCode, int action,
                long eventTimeNanos) {
            return true;
        }

        @Override
        public boolean writeTouchEvent(long ptr, int pointerId, int toolType, int action,
                float locationX, float locationY, float pressure, float majorAxisSize,
                long eventTimeNanos) {
            return true;
        }

        @Override
        public boolean writeTouchpadEvent(long ptr, int pointerId, int toolType, int action,
                float locationX, float locationY, float pressure, float majorAxisSize,
                long eventTimeNanos) {
            return true;
        }

        @Override
        public boolean writeTouchpadButtonEvent(long ptr, int buttonCode, int action,
                long eventTimeNanos) {
            return true;
        }

        @Override
        public boolean writeSyncTouchpadEvent(long ptr, long eventTimeNanos) {
            return true;
        }

        @Override
        public boolean writeRelativeEvent(long ptr, float relativeX, float relativeY,
                long eventTimeNanos) {
            return true;
        }

        @Override
        public boolean writeScrollEvent(long ptr, float xAxisMovement, float yAxisMovement,
                long eventTimeNanos) {
            return true;
        }

        @Override
        public boolean writeStylusMotionEvent(long ptr, int toolType, int action, int locationX,
                int locationY, int pressure, int tiltX, int tiltY, long eventTimeNanos) {
            return true;
        }

        @Override
        public boolean writeStylusButtonEvent(long ptr, int buttonCode, int action,
                long eventTimeNanos) {
            return true;
        }

        @Override
        public boolean writeRotaryEncoderScrollEvent(long ptr, float scrollAmount,
                long eventTimeNanos) {
            return true;
        }
    }

    private long addTestInputDevice(String name, int vendorId, int productId, String phys) {
        final int displayId = mUniqueIdAssociationByPort.containsKey(phys)
                ? mDisplayIdMapping.get(mUniqueIdAssociationByPort.get(phys)) :
                Display.INVALID_DISPLAY;
        final InputDevice device = new InputDevice.Builder()
                .setId(mDevices.size())
                .setName(name)
                .setVendorId(vendorId)
                .setProductId(productId)
                .setDescriptor(phys)
                .setExternal(true)
                .setIsVirtualDevice(mVirtualDevices.contains(phys))
                .setAssociatedDisplayId(displayId)
                .build();
        mDevices.add(device);
        mPhysByDeviceId.put(device.getId(), phys);
        try {
            mDevicesChangedListener.onInputDevicesChanged(
                    mDevices.stream().flatMapToInt(
                            d -> IntStream.of(d.getId(), d.getGeneration())).toArray());
        } catch (RemoteException ignored) {
        }
        // Process the device added notification.
        mTestableLooper.processAllMessages();
        // Return a placeholder pointer to the native input device.
        return PTR;
    }

    @Test
    public void createInputDevice_openUinput() {
        mInputController.createMouse(NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1,
                /* viewBehaviorConfig= */ null);
        verify(mNativeWrapperMock)
                .openUinputMouse(eq(NAME), eq(VENDOR_ID), eq(PRODUCT_ID), anyString());
    }

    @Test
    public void createStylus_opensUinput() {
        final int height = 50;
        final int width = 60;
        mInputController.createStylus(NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1,
                height, width, /* viewBehaviorConfig= */ null);
        verify(mNativeWrapperMock)
                .openUinputStylus(eq(NAME), eq(VENDOR_ID), eq(PRODUCT_ID), anyString(), eq(height),
                        eq(width));
    }

    @Test
    public void createVirtualTouchpad_opensUinput() {
        final int height = 50;
        final int width = 60;
        final int density = 160;
        mInputController.createVirtualTouchpad(NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1,
                height, width, density, density);
        verify(mNativeWrapperMock)
                .openUinputTouchpad(eq(NAME), eq(VENDOR_ID), eq(PRODUCT_ID), anyString(),
                        eq(height), eq(width), eq(density), eq(density));
    }

    @Test
    public void createRotaryEncoder_opensUinput() {
        mInputController.createRotaryEncoder(
                NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* viewBehaviorConfig= */ null);
        verify(mNativeWrapperMock)
                .openUinputRotaryEncoder(eq(NAME), eq(VENDOR_ID), eq(PRODUCT_ID), anyString());
    }

    @Test
    public void createNavigationTouchpad_setsDeviceConfigurationAssociation() {
        ViewBehaviorConfig viewBehaviorConfig = createViewBehaviorConfig();
        mInputController.createNavigationTouchpad(NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1,
                DISPLAY_ID_1, /* height= */ 50, /* width= */ 50,
                viewBehaviorConfig.toAidl());
        verify(mInputManagerService).setConfigurationOverride(
                startsWith("virtualNavigationTouchpad:"), mConfigurationOverrideCaptor.capture());
        assertThat(mConfigurationOverrideCaptor.getValue().getDeviceType()).isEqualTo(
                "touchNavigation");
        assertViewBehaviorConfigsEqual(
                viewBehaviorConfig,
                mConfigurationOverrideCaptor.getValue().getViewBehaviorConfig());

        mInputController.unregisterInputDevice(TOKEN_1);
        verify(mInputManagerService).unsetConfigurationOverride(
                startsWith("virtualNavigationTouchpad:"));
    }

    @Test
    public void createTouchscreen_setsDeviceConfigurationAssociation() {
        ViewBehaviorConfig viewBehaviorConfig = createViewBehaviorConfig();
        mInputController.createTouchscreen(NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1,
                /* height= */ 50, /* width= */ 50, viewBehaviorConfig.toAidl());
        verify(mInputManagerService).setConfigurationOverride(
                startsWith("virtualTouchscreen:"), mConfigurationOverrideCaptor.capture());
        assertThat(mConfigurationOverrideCaptor.getValue().getDeviceType()).isNull();
        assertViewBehaviorConfigsEqual(
                viewBehaviorConfig,
                mConfigurationOverrideCaptor.getValue().getViewBehaviorConfig());

        mInputController.unregisterInputDevice(TOKEN_1);
        verify(mInputManagerService).unsetConfigurationOverride(
                startsWith("virtualTouchscreen:"));
    }

    @Test
    public void createKeyboard_addsAndRemovesKeyboardLayoutAssociation() {
        mInputController.createKeyboard(NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1,
                LANGUAGE_TAG, LAYOUT_TYPE, /* viewBehaviorConfig= */ null);
        verify(mInputManagerService).addKeyboardLayoutAssociation(
                startsWith("virtualKeyboard:"), eq(LANGUAGE_TAG), eq(LAYOUT_TYPE));

        mInputController.unregisterInputDevice(TOKEN_1);
        verify(mInputManagerService).removeKeyboardLayoutAssociation(
                startsWith("virtualKeyboard:"));
    }

    @Test
    public void createInputDevice_duplicateNamesAreNotAllowed() {
        mInputController.createDpad(NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1,
                /* viewBehaviorConfig= */ null);
        assertThrows("Device names need to be unique",
                IllegalArgumentException.class,
                () -> mInputController.createDpad(
                        NAME, VENDOR_ID, PRODUCT_ID, TOKEN_2, DISPLAY_ID_2,
                        /* viewBehaviorConfig= */ null));
    }

    @Test
    public void createInputDevice_duplicateTokensAreNotAllowed() {
        mInputController.createDpad(NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1,
                /* viewBehaviorConfig= */ null);
        assertThrows("Device tokens need to be unique",
                IllegalArgumentException.class,
                () -> mInputController.createDpad(
                        NAME_2, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_2,
                        /* viewBehaviorConfig= */ null));
    }

    @Test
    public void createInputDevice_differentDevices_haveUniquePhys() throws RemoteException {
        final int d1 = mInputController.createDpad(NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1,
                DISPLAY_ID_1, /* viewBehaviorConfig= */ null).getInputDeviceId();
        final int d2 = mInputController.createDpad(NAME_2, VENDOR_ID, PRODUCT_ID, TOKEN_2,
                DISPLAY_ID_1, /* viewBehaviorConfig= */ null).getInputDeviceId();

        final String phys1 = mPhysByDeviceId.get(d1);
        final String phys2 = mPhysByDeviceId.get(d2);
        assertThat(phys1).isNotEmpty();
        assertThat(phys2).isNotEmpty();
        assertThat(phys1).isNotEqualTo(phys2);
    }

    @Test
    public void getCursorPosition_returnsPositionFromService() throws Exception {
        IVirtualMouse mouse = mInputController.createMouse(
                NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* viewBehaviorConfig= */ null);
        final PointF physicalPoint = new PointF(10.0f, 20.0f);
        when(mouse.getCursorPositionInPhysicalDisplay()).thenReturn(physicalPoint);
        final PointF logicalPoint = new PointF(30.0f, 40.0f);
        when(mouse.getCursorPositionInLogicalDisplay()).thenReturn(logicalPoint);

        assertThat(mouse.getCursorPositionInPhysicalDisplay()).isEqualTo(physicalPoint);
        verify(mInputManagerService).getCursorPositionInPhysicalDisplay(DISPLAY_ID_1);

        assertThat(mouse.getCursorPositionInLogicalDisplay()).isEqualTo(logicalPoint);
        verify(mInputManagerService).getCursorPositionInLogicalDisplay(DISPLAY_ID_1);
    }

    @Test
    public void sendDpadKeyEvent_writesEvent() throws Exception {
        IVirtualDpad dpad = mInputController.createDpad(
                NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* viewBehaviorConfig= */ null);
        when(mNativeWrapperMock.writeDpadKeyEvent(
                PTR, KeyEvent.KEYCODE_BACK, VirtualKeyEvent.ACTION_UP, EVENT_TIMESTAMP))
                .thenReturn(true);

        assertThat(dpad.sendDpadKeyEvent(
                new VirtualKeyEvent.Builder()
                        .setKeyCode(KeyEvent.KEYCODE_BACK)
                        .setAction(VirtualKeyEvent.ACTION_UP)
                        .setEventTimeNanos(EVENT_TIMESTAMP)
                        .build()))
                .isTrue();
        verify(mNativeWrapperMock).writeDpadKeyEvent(
                PTR, KeyEvent.KEYCODE_BACK, VirtualKeyEvent.ACTION_UP, EVENT_TIMESTAMP);
    }

    @Test
    public void sendKeyEvent_writesEvent() throws Exception {
        IVirtualKeyboard keyboard = mInputController.createKeyboard(NAME, VENDOR_ID, PRODUCT_ID,
                TOKEN_1, DISPLAY_ID_1, LANGUAGE_TAG, LAYOUT_TYPE, /* viewBehaviorConfig= */ null);
        when(mNativeWrapperMock.writeKeyEvent(
                PTR, KeyEvent.KEYCODE_A, VirtualKeyEvent.ACTION_UP, EVENT_TIMESTAMP))
                .thenReturn(true);

        assertThat(keyboard.sendKeyEvent(
                new VirtualKeyEvent.Builder()
                        .setKeyCode(KeyEvent.KEYCODE_A)
                        .setAction(VirtualKeyEvent.ACTION_UP)
                        .setEventTimeNanos(EVENT_TIMESTAMP)
                        .build()))
                .isTrue();
        verify(mNativeWrapperMock).writeKeyEvent(
                PTR, KeyEvent.KEYCODE_A, VirtualKeyEvent.ACTION_UP, EVENT_TIMESTAMP);
    }

    @Test
    public void sendMouseButtonEvent_writesEvent() throws Exception {
        IVirtualMouse mouse = mInputController.createMouse(
                NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* viewBehaviorConfig= */ null);
        when(mNativeWrapperMock.writeButtonEvent(
                PTR, VirtualMouseButtonEvent.BUTTON_BACK,
                VirtualMouseButtonEvent.ACTION_BUTTON_PRESS, EVENT_TIMESTAMP))
                .thenReturn(true);

        assertThat(mouse.sendMouseButtonEvent(
                new VirtualMouseButtonEvent.Builder()
                        .setButtonCode(VirtualMouseButtonEvent.BUTTON_BACK)
                        .setAction(VirtualMouseButtonEvent.ACTION_BUTTON_PRESS)
                        .setEventTimeNanos(EVENT_TIMESTAMP)
                        .build()))
                .isTrue();
        verify(mNativeWrapperMock).writeButtonEvent(PTR, VirtualMouseButtonEvent.BUTTON_BACK,
                VirtualMouseButtonEvent.ACTION_BUTTON_PRESS, EVENT_TIMESTAMP);
    }

    @Test
    public void sendMouseRelativeEvent_writesEvent() throws Exception {
        IVirtualMouse mouse = mInputController.createMouse(
                NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* viewBehaviorConfig= */ null);
        final float x = -0.2f;
        final float y = 0.7f;
        when(mNativeWrapperMock.writeRelativeEvent(PTR, x, y, EVENT_TIMESTAMP)).thenReturn(true);

        assertThat(mouse.sendMouseRelativeEvent(
                new VirtualMouseRelativeEvent.Builder()
                        .setRelativeX(x)
                        .setRelativeY(y)
                        .setEventTimeNanos(EVENT_TIMESTAMP)
                        .build()))
                .isTrue();
        verify(mNativeWrapperMock).writeRelativeEvent(PTR, x, y, EVENT_TIMESTAMP);
    }

    @Test
    public void sendMouseScrollEvent_writesEvent() throws Exception {
        IVirtualMouse mouse = mInputController.createMouse(
                NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* viewBehaviorConfig= */ null);
        final float x = 0.5f;
        final float y = 1f;
        when(mNativeWrapperMock.writeScrollEvent(PTR, x, y, EVENT_TIMESTAMP)).thenReturn(true);

        assertThat(mouse.sendMouseScrollEvent(
                new VirtualMouseScrollEvent.Builder()
                        .setXAxisMovement(x)
                        .setYAxisMovement(y)
                        .setEventTimeNanos(EVENT_TIMESTAMP)
                        .build()))
                .isTrue();
        verify(mNativeWrapperMock).writeScrollEvent(PTR, x, y, EVENT_TIMESTAMP);
    }

    @Test
    public void sendTouchpadEvent_writesEvent() throws Exception {
        IVirtualTouchpad touchpad = mInputController.createVirtualTouchpad(NAME, VENDOR_ID,
                PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* height= */ 50, /* width= */ 50,
                /* densityXDpi= */ 160, /* densityYDpi= */ 160);
        final int pointerId = 1;
        final float x = 10.5f;
        final float y = 20.5f;
        final float pressure = 1.0f;
        final float majorAxisSize = 10.0f;
        when(mNativeWrapperMock.writeTouchpadEvent(PTR, pointerId,
                VirtualTouchEvent.TOOL_TYPE_FINGER, VirtualTouchEvent.ACTION_DOWN, x, y, pressure,
                majorAxisSize, EVENT_TIMESTAMP))
                .thenReturn(true);
        when(mNativeWrapperMock.writeSyncTouchpadEvent(PTR, EVENT_TIMESTAMP))
                .thenReturn(true);

        assertThat(touchpad.sendTouchEvents(new VirtualTouchEvent[] {
                new VirtualTouchEvent.Builder()
                        .setX(x)
                        .setY(y)
                        .setAction(VirtualTouchEvent.ACTION_DOWN)
                        .setPointerId(pointerId)
                        .setToolType(VirtualTouchEvent.TOOL_TYPE_FINGER)
                        .setPressure(pressure)
                        .setMajorAxisSize(majorAxisSize)
                        .setEventTimeNanos(EVENT_TIMESTAMP)
                        .build()
                }))
                .isTrue();
        verify(mNativeWrapperMock).writeTouchpadEvent(PTR, pointerId,
                VirtualTouchEvent.TOOL_TYPE_FINGER, VirtualTouchEvent.ACTION_DOWN, x, y, pressure,
                majorAxisSize, EVENT_TIMESTAMP);
        verify(mNativeWrapperMock).writeSyncTouchpadEvent(PTR, EVENT_TIMESTAMP);
    }

    @Test
    public void sendTouchEvent_writesEvent() throws Exception {
        IVirtualTouchscreen touchscreen = mInputController.createTouchscreen(NAME, VENDOR_ID,
                PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* height= */ 50, /* width= */ 50,
                /* viewBehaviorConfig= */ null);
        final int pointerId = 5;
        final float x = 100.5f;
        final float y = 200.5f;
        final float pressure = 1.0f;
        final float majorAxisSize = 10.0f;
        when(mNativeWrapperMock.writeTouchEvent(PTR, pointerId, VirtualTouchEvent.TOOL_TYPE_FINGER,
                VirtualTouchEvent.ACTION_UP, x, y, pressure, majorAxisSize, EVENT_TIMESTAMP))
                .thenReturn(true);

        assertThat(touchscreen.sendTouchEvent(
                new VirtualTouchEvent.Builder()
                        .setX(x)
                        .setY(y)
                        .setAction(VirtualTouchEvent.ACTION_UP)
                        .setPointerId(pointerId)
                        .setToolType(VirtualTouchEvent.TOOL_TYPE_FINGER)
                        .setPressure(pressure)
                        .setMajorAxisSize(majorAxisSize)
                        .setEventTimeNanos(EVENT_TIMESTAMP)
                        .build()))
                .isTrue();
        verify(mNativeWrapperMock).writeTouchEvent(PTR, pointerId,
                VirtualTouchEvent.TOOL_TYPE_FINGER, VirtualTouchEvent.ACTION_UP, x, y, pressure,
                majorAxisSize, EVENT_TIMESTAMP);
    }

    @Test
    public void sendTouchEvent_withoutPressureOrMajorAxisSize_writesEvent() throws Exception {
        IVirtualTouchscreen touchscreen = mInputController.createTouchscreen(NAME, VENDOR_ID,
                PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* height= */ 50, /* width= */ 50,
                /* viewBehaviorConfig= */ null);
        final int pointerId = 5;
        final float x = 100.5f;
        final float y = 200.5f;
        when(mNativeWrapperMock.writeTouchEvent(PTR, pointerId, VirtualTouchEvent.TOOL_TYPE_FINGER,
                VirtualTouchEvent.ACTION_UP, x, y, Float.NaN, Float.NaN, EVENT_TIMESTAMP))
                .thenReturn(true);

        assertThat(touchscreen.sendTouchEvent(
                new VirtualTouchEvent.Builder()
                        .setX(x)
                        .setY(y)
                        .setAction(VirtualTouchEvent.ACTION_UP)
                        .setPointerId(pointerId)
                        .setToolType(VirtualTouchEvent.TOOL_TYPE_FINGER)
                        .setEventTimeNanos(EVENT_TIMESTAMP)
                        .build()))
                .isTrue();
        verify(mNativeWrapperMock).writeTouchEvent(PTR, pointerId,
                VirtualTouchEvent.TOOL_TYPE_FINGER, VirtualTouchEvent.ACTION_UP, x, y, Float.NaN,
                Float.NaN, EVENT_TIMESTAMP);
    }

    @Test
    public void sendTouchpadEvent_withoutPressureOrMajorAxisSize_writesEvent() throws Exception {
        IVirtualTouchpad touchpad = mInputController.createVirtualTouchpad(NAME, VENDOR_ID,
                PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* height= */ 50, /* width= */ 50,
                /* densityXDpi= */ 160, /* densityYDpi= */ 160);
        final int pointerId = 1;
        final float x = 10.5f;
        final float y = 20.5f;
        when(mNativeWrapperMock.writeTouchpadEvent(PTR, pointerId,
                VirtualTouchEvent.TOOL_TYPE_FINGER, VirtualTouchEvent.ACTION_DOWN, x, y, Float.NaN,
                Float.NaN, EVENT_TIMESTAMP))
                .thenReturn(true);
        when(mNativeWrapperMock.writeSyncTouchpadEvent(PTR, EVENT_TIMESTAMP))
                .thenReturn(true);

        assertThat(touchpad.sendTouchEvents(new VirtualTouchEvent[] {
                new VirtualTouchEvent.Builder()
                        .setX(x)
                        .setY(y)
                        .setAction(VirtualTouchEvent.ACTION_DOWN)
                        .setPointerId(pointerId)
                        .setToolType(VirtualTouchEvent.TOOL_TYPE_FINGER)
                        .setEventTimeNanos(EVENT_TIMESTAMP)
                        .build()
                }))
                .isTrue();
        verify(mNativeWrapperMock).writeTouchpadEvent(PTR, pointerId,
                VirtualTouchEvent.TOOL_TYPE_FINGER, VirtualTouchEvent.ACTION_DOWN, x, y, Float.NaN,
                Float.NaN, EVENT_TIMESTAMP);
        verify(mNativeWrapperMock).writeSyncTouchpadEvent(PTR, EVENT_TIMESTAMP);
    }

    @Test
    public void sendTouchpadEvent_emptyEvents_throwsException() throws Exception {
        IVirtualTouchpad touchpad = mInputController.createVirtualTouchpad(NAME, VENDOR_ID,
                PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* height= */ 50, /* width= */ 50,
                /* densityXDpi= */ 160, /* densityYDpi= */ 160);

        assertThrows(IllegalArgumentException.class,
                () -> touchpad.sendTouchEvents(new VirtualTouchEvent[0]));
    }

    @Test
    public void sendTouchpadEvent_nullEvent_throwsException() throws Exception {
        IVirtualTouchpad touchpad = mInputController.createVirtualTouchpad(NAME, VENDOR_ID,
                PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* height= */ 50, /* width= */ 50,
                /* densityXDpi= */ 160, /* densityYDpi= */ 160);

        assertThrows(IllegalArgumentException.class,
                () -> touchpad.sendTouchEvents(new VirtualTouchEvent[] { null }));
    }

    @Test
    public void sendTouchpadEvent_inconsistentTimestamps_throwsException() throws Exception {
        IVirtualTouchpad touchpad = mInputController.createVirtualTouchpad(NAME, VENDOR_ID,
                PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* height= */ 50, /* width= */ 50,
                /* densityXDpi= */ 160, /* densityYDpi= */ 160);

        assertThrows(IllegalArgumentException.class,
                () -> touchpad.sendTouchEvents(new VirtualTouchEvent[] {
                        new VirtualTouchEvent.Builder()
                                .setX(10f)
                                .setY(20f)
                                .setAction(VirtualTouchEvent.ACTION_DOWN)
                                .setPointerId(1)
                                .setToolType(VirtualTouchEvent.TOOL_TYPE_FINGER)
                                .setEventTimeNanos(EVENT_TIMESTAMP)
                                .build(),
                        new VirtualTouchEvent.Builder()
                                .setX(30f)
                                .setY(40f)
                                .setAction(VirtualTouchEvent.ACTION_DOWN)
                                .setPointerId(2)
                                .setToolType(VirtualTouchEvent.TOOL_TYPE_FINGER)
                                .setEventTimeNanos(EVENT_TIMESTAMP + 1)
                                .build()
                }));
    }

    @Test
    public void sendTouchpadEvent_multiplePointersWriteFailure_sendsSyncEvent() throws Exception {
        IVirtualTouchpad touchpad = mInputController.createVirtualTouchpad(NAME, VENDOR_ID,
                PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* height= */ 50, /* width= */ 50,
                /* densityXDpi= */ 160, /* densityYDpi= */ 160);

        // Failure for first pointer, success for second.
        when(mNativeWrapperMock.writeTouchpadEvent(eq(PTR), eq(1), anyInt(), anyInt(),
                anyFloat(), anyFloat(), anyFloat(), anyFloat(), eq(EVENT_TIMESTAMP)))
                .thenReturn(false);
        when(mNativeWrapperMock.writeTouchpadEvent(eq(PTR), eq(2), anyInt(), anyInt(),
                anyFloat(), anyFloat(), anyFloat(), anyFloat(), eq(EVENT_TIMESTAMP)))
                .thenReturn(true);
        when(mNativeWrapperMock.writeSyncTouchpadEvent(PTR, EVENT_TIMESTAMP))
                .thenReturn(true);

        VirtualTouchEvent event1 = new VirtualTouchEvent.Builder()
                .setPointerId(1)
                .setToolType(VirtualTouchEvent.TOOL_TYPE_FINGER)
                .setAction(VirtualTouchEvent.ACTION_DOWN)
                .setX(10f).setY(20f).setEventTimeNanos(EVENT_TIMESTAMP).build();
        VirtualTouchEvent event2 = new VirtualTouchEvent.Builder()
                .setPointerId(2)
                .setToolType(VirtualTouchEvent.TOOL_TYPE_FINGER)
                .setAction(VirtualTouchEvent.ACTION_DOWN)
                .setX(30f).setY(40f).setEventTimeNanos(EVENT_TIMESTAMP).build();

        assertThat(touchpad.sendTouchEvents(new VirtualTouchEvent[] { event1, event2 }))
                .isFalse();

        verify(mNativeWrapperMock).writeTouchpadEvent(PTR, 1,
                VirtualTouchEvent.TOOL_TYPE_FINGER, VirtualTouchEvent.ACTION_DOWN, 10f, 20f,
                Float.NaN, Float.NaN, EVENT_TIMESTAMP);
        verify(mNativeWrapperMock).writeTouchpadEvent(PTR, 2,
                VirtualTouchEvent.TOOL_TYPE_FINGER, VirtualTouchEvent.ACTION_DOWN, 30f, 40f,
                Float.NaN, Float.NaN, EVENT_TIMESTAMP);
        verify(mNativeWrapperMock).writeSyncTouchpadEvent(PTR, EVENT_TIMESTAMP);
    }

    @Test
    @DisabledOnRavenwood(reason = "AidlVirtualTouchpadButtonEvent is not supported on Ravenwood")
    public void sendTouchpadButtonEvent_writesEvent() throws Exception {
        IVirtualTouchpad touchpad = mInputController.createVirtualTouchpad(NAME, VENDOR_ID,
                PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* height= */ 50, /* width= */ 50,
                /* densityXDpi= */ 160, /* densityYDpi= */ 160);
        when(mNativeWrapperMock.writeTouchpadButtonEvent(PTR,
                MotionEvent.BUTTON_PRIMARY,
                MotionEvent.ACTION_BUTTON_PRESS,
                EVENT_TIMESTAMP))
                .thenReturn(true);

        AidlVirtualTouchpadButtonEvent event = new AidlVirtualTouchpadButtonEvent();
        event.action = MotionEvent.ACTION_BUTTON_PRESS;
        event.buttonCode = MotionEvent.BUTTON_PRIMARY;
        event.eventTimeNanos = EVENT_TIMESTAMP;

        assertThat(touchpad.sendButtonEvent(event)).isTrue();
        verify(mNativeWrapperMock).writeTouchpadButtonEvent(PTR,
                MotionEvent.BUTTON_PRIMARY,
                MotionEvent.ACTION_BUTTON_PRESS,
                EVENT_TIMESTAMP);
    }

    @Test
    @DisabledOnRavenwood(reason = "AidlVirtualTouchpadButtonEvent is not supported on Ravenwood")
    public void sendTouchpadButtonEvent_invalidAction_throwsException() throws Exception {
        IVirtualTouchpad touchpad = mInputController.createVirtualTouchpad(NAME, VENDOR_ID,
                PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* height= */ 50, /* width= */ 50,
                /* densityXDpi= */ 160, /* densityYDpi= */ 160);
        AidlVirtualTouchpadButtonEvent event = new AidlVirtualTouchpadButtonEvent();
        event.action = -1;
        event.buttonCode = MotionEvent.BUTTON_PRIMARY;
        event.eventTimeNanos = EVENT_TIMESTAMP;

        assertThrows(IllegalArgumentException.class, () -> touchpad.sendButtonEvent(event));
    }

    @Test
    @DisabledOnRavenwood(reason = "AidlVirtualTouchpadButtonEvent is not supported on Ravenwood")
    public void sendTouchpadButtonEvent_invalidButtonCode_throwsException() throws Exception {
        IVirtualTouchpad touchpad = mInputController.createVirtualTouchpad(NAME, VENDOR_ID,
                PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* height= */ 50, /* width= */ 50,
                /* densityXDpi= */ 160, /* densityYDpi= */ 160);
        AidlVirtualTouchpadButtonEvent event = new AidlVirtualTouchpadButtonEvent();
        event.action = MotionEvent.ACTION_BUTTON_PRESS;
        event.buttonCode = -1;
        event.eventTimeNanos = EVENT_TIMESTAMP;

        assertThrows(IllegalArgumentException.class, () -> touchpad.sendButtonEvent(event));
    }

    @Test
    @DisabledOnRavenwood(reason = "AidlVirtualTouchpadButtonEvent is not supported on Ravenwood")
    public void sendTouchpadButtonEvent_negativeEventTime_throwsException() throws Exception {
        IVirtualTouchpad touchpad = mInputController.createVirtualTouchpad(NAME, VENDOR_ID,
                PRODUCT_ID, TOKEN_1, DISPLAY_ID_1, /* height= */ 50, /* width= */ 50,
                /* densityXDpi= */ 160, /* densityYDpi= */ 160);
        AidlVirtualTouchpadButtonEvent event = new AidlVirtualTouchpadButtonEvent();
        event.action = MotionEvent.ACTION_BUTTON_PRESS;
        event.buttonCode = MotionEvent.BUTTON_PRIMARY;
        event.eventTimeNanos = -1L;

        assertThrows(IllegalArgumentException.class, () -> touchpad.sendButtonEvent(event));
    }

    @Test
    public void createKeyboard_noDisplayAssociation_injectKeyEventsPermission() {
        mContext.getTestablePermissions().setPermission(
                android.Manifest.permission.INJECT_KEY_EVENTS,
                PERMISSION_GRANTED);

        mInputController.createKeyboard(NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1,
                Display.INVALID_DISPLAY, LANGUAGE_TAG, LAYOUT_TYPE, /* viewBehaviorConfig= */ null);

        verify(mInputManagerService).addKeyboardLayoutAssociation(
                startsWith("virtualKeyboard:"), eq(LANGUAGE_TAG), eq(LAYOUT_TYPE));
        mInputController.unregisterInputDevice(TOKEN_1);
        verify(mInputManagerService).removeKeyboardLayoutAssociation(
                startsWith("virtualKeyboard:"));
    }

    @Test
    public void createKeyboard_noDisplayAssociation_injectEventsPermission() {
        mContext.getTestablePermissions().setPermission(
                android.Manifest.permission.INJECT_EVENTS,
                PERMISSION_GRANTED);

        mInputController.createKeyboard(NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1,
                Display.INVALID_DISPLAY, LANGUAGE_TAG, LAYOUT_TYPE, /* viewBehaviorConfig= */ null);

        verify(mInputManagerService).addKeyboardLayoutAssociation(
                startsWith("virtualKeyboard:"), eq(LANGUAGE_TAG), eq(LAYOUT_TYPE));
        mInputController.unregisterInputDevice(TOKEN_1);
        verify(mInputManagerService).removeKeyboardLayoutAssociation(
                startsWith("virtualKeyboard:"));
    }

    @Test
    @EnableFlags(Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void overrideDisplayForNonPointerVirtualInputDevice_nonPointerDevices_areRedirected()
            throws RemoteException {
        // Create Keyboard
        final int keyboardId = mInputController.createKeyboard(
                NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1,
                LANGUAGE_TAG, LAYOUT_TYPE, /* viewBehaviorConfig= */ null)
                .getInputDeviceId();
        final String keyboardPhys = mPhysByDeviceId.get(keyboardId);

        // Create Dpad
        final int dpadId = mInputController.createDpad(
                NAME_2, VENDOR_ID, PRODUCT_ID, TOKEN_2, DISPLAY_ID_1,
                /* viewBehaviorConfig= */ null).getInputDeviceId();
        final String dpadPhys = mPhysByDeviceId.get(dpadId);

        // Create Rotary Encoder
        final Binder token3 = new Binder("deviceToken3");
        final int rotaryId = mInputController.createRotaryEncoder(
                "rotary", VENDOR_ID, PRODUCT_ID, token3, DISPLAY_ID_1,
                /* viewBehaviorConfig= */ null).getInputDeviceId();
        final String rotaryPhys = mPhysByDeviceId.get(rotaryId);

        // Trigger display association change
        clearInvocations(mInputManagerService);
        mInputController.overrideDisplayForNonPointerVirtualInputDevice(DISPLAY_ID_1, DISPLAY_ID_2);

        // Verify all are redirected
        verify(mInputManagerService).addUniqueIdAssociationByPort(
                eq(keyboardPhys), eq("uniqueId:" + DISPLAY_ID_2));
        verify(mInputManagerService).addUniqueIdAssociationByPort(
                eq(dpadPhys), eq("uniqueId:" + DISPLAY_ID_2));
        verify(mInputManagerService).addUniqueIdAssociationByPort(
                eq(rotaryPhys), eq("uniqueId:" + DISPLAY_ID_2));

        mInputController.unregisterInputDevice(TOKEN_1);
        mInputController.unregisterInputDevice(TOKEN_2);
        mInputController.unregisterInputDevice(token3);
    }

    @Test
    @EnableFlags(Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void overrideDisplayForNonPointerVirtualInputDevice_pointerDevices_areNotRedirected()
            throws RemoteException {
        // Create Mouse
        final int mouseId = mInputController.createMouse(
                NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1,
                /* viewBehaviorConfig= */ null).getInputDeviceId();
        final String mousePhys = mPhysByDeviceId.get(mouseId);

        // Create Touchscreen
        final int touchscreenId = mInputController.createTouchscreen(
                NAME_2, VENDOR_ID, PRODUCT_ID, TOKEN_2, DISPLAY_ID_1,
                /* height= */ 50, /* width= */ 50, /* viewBehaviorConfig= */ null)
                .getInputDeviceId();
        final String touchscreenPhys = mPhysByDeviceId.get(touchscreenId);

        // Create Stylus
        final Binder token3 = new Binder("deviceToken3");
        final int stylusId = mInputController.createStylus(
                "stylus", VENDOR_ID, PRODUCT_ID, token3, DISPLAY_ID_1,
                /* height= */ 50, /* width= */ 50, /* viewBehaviorConfig= */ null)
                .getInputDeviceId();
        final String stylusPhys = mPhysByDeviceId.get(stylusId);

        // Trigger display association change
        clearInvocations(mInputManagerService);
        mInputController.overrideDisplayForNonPointerVirtualInputDevice(DISPLAY_ID_1, DISPLAY_ID_2);

        // Verify none of them are redirected
        verify(mInputManagerService, never()).addUniqueIdAssociationByPort(
                eq(mousePhys), anyString());
        verify(mInputManagerService, never()).addUniqueIdAssociationByPort(
                eq(touchscreenPhys), anyString());
        verify(mInputManagerService, never()).addUniqueIdAssociationByPort(
                eq(stylusPhys), anyString());

        mInputController.unregisterInputDevice(TOKEN_1);
        mInputController.unregisterInputDevice(TOKEN_2);
        mInputController.unregisterInputDevice(token3);
    }

    @Test
    @EnableFlags(Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void clearDisplayOverrideForNonPointerVirtualInputDevice_resetsToOriginalDisplay()
            throws RemoteException {
        final int keyboardId = mInputController.createKeyboard(
                NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1,
                LANGUAGE_TAG, LAYOUT_TYPE, /* viewBehaviorConfig= */ null)
                .getInputDeviceId();
        final String keyboardPhys = mPhysByDeviceId.get(keyboardId);

        // Redirect first
        mInputController.overrideDisplayForNonPointerVirtualInputDevice(DISPLAY_ID_1, DISPLAY_ID_2);

        clearInvocations(mInputManagerService);
        // Clear association to reset back to original virtual display
        mInputController.clearDisplayOverrideForNonPointerVirtualInputDevice(DISPLAY_ID_1);

        verify(mInputManagerService).addUniqueIdAssociationByPort(
                eq(keyboardPhys), eq("uniqueId:" + DISPLAY_ID_1));

        mInputController.unregisterInputDevice(TOKEN_1);
    }

    @Test
    @EnableFlags(Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void onDisplayRemoved_clearsDisplayOverride() throws RemoteException {
        // Set association override
        mInputController.overrideDisplayForNonPointerVirtualInputDevice(DISPLAY_ID_1, DISPLAY_ID_2);

        // Simulate display removal
        mInputController.onDisplayRemoved(DISPLAY_ID_1);

        // Create a new device on DISPLAY_ID_1
        final int keyboardId = mInputController.createKeyboard(
                NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1,
                LANGUAGE_TAG, LAYOUT_TYPE, /* viewBehaviorConfig= */ null)
                .getInputDeviceId();
        final String keyboardPhys = mPhysByDeviceId.get(keyboardId);

        // Verify it is NOT redirected to DISPLAY_ID_2, but maps to DISPLAY_ID_1 instead
        verify(mInputManagerService).addUniqueIdAssociationByPort(
                eq(keyboardPhys), eq("uniqueId:" + DISPLAY_ID_1));

        mInputController.unregisterInputDevice(TOKEN_1);
    }

    @Test
    @EnableFlags(Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void associateVirtualInputDeviceToDisplay_remountsDeviceToTargetDisplay()
            throws RemoteException {
        final int keyboardId = mInputController.createKeyboard(
                NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1,
                LANGUAGE_TAG, LAYOUT_TYPE, /* viewBehaviorConfig= */ null)
                .getInputDeviceId();
        final String keyboardPhys = mPhysByDeviceId.get(keyboardId);

        clearInvocations(mInputManagerService);
        mInputController.associateVirtualInputDeviceToDisplay(TOKEN_1, DISPLAY_ID_2);

        verify(mInputManagerService).addUniqueIdAssociationByPort(
                eq(keyboardPhys), eq("uniqueId:" + DISPLAY_ID_2));

        mInputController.unregisterInputDevice(TOKEN_1);
    }

    @Test
    @EnableFlags(Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void createDevice_afterOverride_routesToTargetDisplay()
            throws RemoteException {
        mInputController.overrideDisplayForNonPointerVirtualInputDevice(DISPLAY_ID_1, DISPLAY_ID_2);

        final int keyboardId = mInputController.createKeyboard(
                NAME, VENDOR_ID, PRODUCT_ID, TOKEN_1, DISPLAY_ID_1,
                LANGUAGE_TAG, LAYOUT_TYPE, /* viewBehaviorConfig= */ null)
                .getInputDeviceId();
        final String keyboardPhys = mPhysByDeviceId.get(keyboardId);

        verify(mInputManagerService).addUniqueIdAssociationByPort(
                eq(keyboardPhys), eq("uniqueId:" + DISPLAY_ID_2));

        mInputController.unregisterInputDevice(TOKEN_1);
    }

    private static void assertViewBehaviorConfigsEqual(
            ViewBehaviorConfig expected, AidlViewBehaviorConfig actual) {
        assertThat(actual.primaryDirectionalMotionAxis).isEqualTo(
                expected.getPrimaryDirectionalMotionAxis());
        assertThat(actual.shouldSmoothScroll).isEqualTo(expected.shouldSmoothScroll());
    }

    private static ViewBehaviorConfig createViewBehaviorConfig() {
        return new ViewBehaviorConfig.Builder()
                .setShouldSmoothScroll(true)
                .setPrimaryDirectionalMotionAxis(MotionEvent.AXIS_X)
                .build();
    }
}
