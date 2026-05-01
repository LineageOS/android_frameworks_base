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

package com.android.server.display;

import static com.android.server.display.DisplayDeviceInfo.DIFF_EVERYTHING;
import static com.android.server.display.DisplayDeviceInfo.DIFF_HDR_SDR_RATIO;
import static com.android.server.display.DisplayGroupEvent.DISPLAY_GROUP_EVENT_ADDED;
import static com.android.server.display.DisplayGroupEvent.DISPLAY_GROUP_EVENT_CHANGED;
import static com.android.server.display.DisplayGroupEvent.DISPLAY_GROUP_EVENT_REMOVED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_ADDED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_BASIC_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_CONNECTED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_DEVICE_STATE_TRANSITION;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_DISCONNECTED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_FRAME_RATE_OVERRIDES_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_REMOVED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_STATE_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_SWAPPED;
import static com.android.server.display.persistence.PersistentDataStoreTestUtilsKt.createInMemoryPersistentDataStore;

import static com.google.common.truth.Truth.assertThat;

import android.app.PropertyInvalidatedCache;
import android.content.Context;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.Display;
import android.view.DisplayEventReceiver.FrameRateOverride;
import android.view.DisplayInfo;
import android.util.CopyOnWriteSparseArray;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.display.feature.DisplayManagerFlags;
import com.android.server.display.feature.flags.Flags;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class LogicalDisplayEventControllerTest {
    private static final int UID = 123;
    private static final int DISPLAY_ID = 0;
    private static final int GROUP_ID = 10;
    private static final String DISPLAY_UNIQUE_ID = "uniqueId";
    private static final int DISPLAY_WIDTH = 100;
    private static final int DISPLAY_HEIGHT = 200;
    private static final float DISPLAY_REFRESH_RATE = 60.0f;
    private static final int MODE_ID = 1;
    private static final int LAYER_STACK = 0;

    @Rule public final SetFlagsRule setFlagsRule = new SetFlagsRule();

    private final Context mContext = InstrumentationRegistry.getInstrumentation().getContext();

    private DisplayDeviceRepository mDeviceRepo;
    private FakeDisplayDevice mDisplayDevice;
    private LogicalDisplay mLogicalDisplay;
    private DisplayGroup mDisplayGroup;

    private TestListener mListener;
    private LogicalDisplayEventController mController;

    @Before
    public void setUp() {
        // Disable binder caches in this process.
        PropertyInvalidatedCache.disableForTestMode();

        mDeviceRepo = new DisplayDeviceRepository(
                new DisplayManagerService.SyncRoot(), createInMemoryPersistentDataStore());

        mDisplayDevice = createDisplayDevice(DISPLAY_UNIQUE_ID);
        mLogicalDisplay = createLogicalDisplay(DISPLAY_ID, GROUP_ID, mDisplayDevice);
        mDisplayGroup = new DisplayGroup(GROUP_ID);
        mDisplayGroup.addDisplayLocked(mLogicalDisplay);

        mListener = new TestListener();
        mController = new LogicalDisplayEventController(mListener);
    }

    @Test
    public void testGroup_sendsEvent() {
        // Add group.
        updateGroupAndSendEvents(mDisplayGroup);

        // Change cound updated twice.
        DisplayDevice secondDisplayDevice = createDisplayDevice("uniqueId2");
        LogicalDisplay secondDisplay = createLogicalDisplay(2, GROUP_ID, secondDisplayDevice);
        mDisplayGroup.addDisplayLocked(secondDisplay);
        updateGroupAndSendEvents(mDisplayGroup);

        // Remove group.
        mDisplayGroup.removeDisplayLocked(mLogicalDisplay);
        mDisplayGroup.removeDisplayLocked(secondDisplay);
        updateGroupAndSendEvents(mDisplayGroup);

        assertThat(mListener.mEvents)
                .containsExactly(
                        displayGroupEvent(DISPLAY_GROUP_EVENT_ADDED),
                        displayGroupEvent(DISPLAY_GROUP_EVENT_CHANGED),
                        displayGroupEvent(DISPLAY_GROUP_EVENT_REMOVED))
                .inOrder();
    }

    @Test
    public void testGroupNameChange_changeIgnored() {
        // Add group.
        updateGroupAndSendEvents(mDisplayGroup);

        // Change ignored.
        mDisplayGroup.setGroupName("new name");
        updateGroupAndSendEvents(mDisplayGroup);

        assertThat(mListener.mEvents).containsExactly(displayGroupEvent(DISPLAY_GROUP_EVENT_ADDED));
    }

    @Test
    public void testDisplayAdd_requiresSecondUpdate() {
        // Connect display.
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay)).isFalse();
        // Add display.
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay)).isTrue();

        assertThat(mListener.mEvents)
                .containsExactly(
                        logicalDisplayEvent(LOGICAL_DISPLAY_EVENT_CONNECTED),
                        displaysChangedEvent(), // with LOGICAL_DISPLAY_EVENT_ADDED.
                        logicalDisplayEvent(LOGICAL_DISPLAY_EVENT_ADDED))
                .inOrder();
    }

    @Test
    public void testDisplayRemoveBeforeAdded_requiresSingleUpdate() {
        // Connect display.
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay)).isFalse();

        // Remove the display device from the logical display before it's added.
        mLogicalDisplay.setPrimaryDisplayDeviceLocked(null);
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay)).isTrue();

        assertThat(mListener.mEvents)
                .containsExactly(
                        logicalDisplayEvent(LOGICAL_DISPLAY_EVENT_CONNECTED),
                        logicalDisplayEvent(LOGICAL_DISPLAY_EVENT_DISCONNECTED))
                .inOrder();
    }

    @Test
    public void testDisplayRemoveAfterAdded_requiresSecondUpdate() {
        // Connect and add display.
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay)).isFalse();
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay)).isTrue();

        // Remove the display device from the logical display.
        mLogicalDisplay.setPrimaryDisplayDeviceLocked(null);
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay)).isFalse();
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay)).isTrue();

        assertThat(mListener.mEvents)
                .containsExactly(
                        logicalDisplayEvent(LOGICAL_DISPLAY_EVENT_CONNECTED),
                        displaysChangedEvent(), // with LOGICAL_DISPLAY_EVENT_ADDED.
                        logicalDisplayEvent(LOGICAL_DISPLAY_EVENT_ADDED),
                        displaysChangedEvent(), // with LOGICAL_DISPLAY_EVENT_REMOVED.
                        logicalDisplayEvent(LOGICAL_DISPLAY_EVENT_REMOVED),
                        logicalDisplayEvent(LOGICAL_DISPLAY_EVENT_DISCONNECTED))
                .inOrder();
    }

    @Test
    public void testDisplayUpdateUniqueId_sendsSwapEvent() {
        addDisplayAndClearEvents(mLogicalDisplay);

        // Update the unique id of the device.
        DisplayInfo oldDisplayInfo = copyDisplayInfo(mLogicalDisplay);
        updateDisplayDeviceInfo(info -> {
            info.uniqueId = "newUniqueId";
        });
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay, oldDisplayInfo)).isTrue();

        assertThat(mListener.mEvents)
                .containsExactly(logicalDisplayEvent(LOGICAL_DISPLAY_EVENT_SWAPPED))
                .inOrder();
    }

    @Test
    public void testDisplayDirty_diffHdrSdrRatio_sendsOnlyHdrSdrRatioChangedEvent() {
        addDisplayAndClearEvents(mLogicalDisplay);

        DisplayInfo oldDisplayInfo = copyDisplayInfo(mLogicalDisplay);
        updateDisplayDeviceInfo(info -> {
            info.hdrSdrRatio = 0.5f;
        });
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay, oldDisplayInfo,
                DIFF_HDR_SDR_RATIO, /* wasDirty= */ true)).isTrue();

        assertThat(mListener.mEvents)
                .containsExactly(logicalDisplayEvent(LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED))
                .inOrder();
    }

    @Test
    public void testDisplayDirty_diffEverything_sendsStateChangedEventMask() {
        addDisplayAndClearEvents(mLogicalDisplay);

        DisplayInfo oldDisplayInfo = copyDisplayInfo(mLogicalDisplay);
        updateDisplayDeviceInfo(info -> {
            info.name = "newName";
            info.renderFrameRate = 120.0f;
            info.state = Display.STATE_OFF;
        });
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay, oldDisplayInfo,
                DIFF_EVERYTHING, /* wasDirty= */ true)).isTrue();

        assertThat(mListener.mEvents)
                .containsExactly(
                        displaysChangedEvent(), // with LOGICAL_DISPLAY_EVENT_BASIC_CHANGED.
                        logicalDisplayEvent(
                                  LOGICAL_DISPLAY_EVENT_BASIC_CHANGED
                                | LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED
                                | LOGICAL_DISPLAY_EVENT_STATE_CHANGED
                ))
                .inOrder();
    }

    @Test
    public void testDisplayBasicPropertyChanges_diffHdrSdrRatio_sendsOnlyHdrSdrRatioChangedEvent() {
        addDisplayAndClearEvents(mLogicalDisplay);

        DisplayInfo oldDisplayInfo = copyDisplayInfo(mLogicalDisplay);
        updateDisplayDeviceInfo(info -> {
            info.hdrSdrRatio = 0.5f;
        });
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay, oldDisplayInfo,
                DIFF_HDR_SDR_RATIO, /* wasDirty= */ false)).isTrue();

        assertThat(mListener.mEvents)
                .containsExactly(logicalDisplayEvent(LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED))
                .inOrder();
    }

    @EnableFlags({
            Flags.FLAG_ENABLE_DISPLAY_EVENT_MERGING,
            Flags.FLAG_DISPLAY_LISTENER_PERFORMANCE_IMPROVEMENTS,
            Flags.FLAG_COMMITTED_STATE_SEPARATE_EVENT,
    })
    @Test
    public void testDisplayBasicPropertyChanges_diffEverything_sendsBasicInfoChangedEventMask() {
        addDisplayAndClearEvents(mLogicalDisplay);

        DisplayInfo oldDisplayInfo = copyDisplayInfo(mLogicalDisplay);
        updateDisplayDeviceInfo(info -> {
            info.name = "newName";
            info.renderFrameRate = 120.0f;
            info.state = Display.STATE_OFF;
            info.committedState = Display.STATE_OFF;
        });
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay, oldDisplayInfo,
                DIFF_EVERYTHING, /* wasDirty= */ false)).isTrue();

        assertThat(mListener.mEvents)
                .containsExactly(
                        displaysChangedEvent(), // with LOGICAL_DISPLAY_EVENT_BASIC_CHANGED.
                        logicalDisplayEvent(
                                  LOGICAL_DISPLAY_EVENT_BASIC_CHANGED
                                | LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED
                                | LOGICAL_DISPLAY_EVENT_STATE_CHANGED
                                | LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED))
                .inOrder();
    }

    @Test
    public void testDisplayRefreshRateChange_sendsOnlyRefreshRateChangedEvent() {
        addDisplayAndClearEvents(mLogicalDisplay);

        DisplayInfo oldDisplayInfo = copyDisplayInfo(mLogicalDisplay);
        updateDisplayDeviceInfo(info -> {
            info.renderFrameRate = 120.0f;
        });
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay, oldDisplayInfo)).isTrue();

        assertThat(mListener.mEvents)
                .containsExactly(logicalDisplayEvent(LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED))
                .inOrder();
    }

    @Test
    public void testDisplayStateTransition_sendsStateTransitionEvent() {
        addDisplayAndClearEvents(mLogicalDisplay);

        mController.setDisplayStateInTransitionLocked(DISPLAY_ID);
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay)).isTrue();

        assertThat(mListener.mEvents)
                .containsExactly(logicalDisplayEvent(LOGICAL_DISPLAY_EVENT_DEVICE_STATE_TRANSITION))
                .inOrder();
    }

    @Test
    public void testDisplayFrameRateOverridesChanged_sendsFrameRateOverridesChangedEvent() {
        addDisplayAndClearEvents(mLogicalDisplay);

        DisplayInfo oldDisplayInfo = copyDisplayInfo(mLogicalDisplay);
        updateDisplayDeviceInfo(info -> {
            info.frameRateOverrides = new FrameRateOverride[]{
                new FrameRateOverride(UID, 120.0f),
            };
        });
        assertThat(updateDisplayAndSendEvents(mLogicalDisplay, oldDisplayInfo)).isTrue();

        assertThat(mListener.mEvents)
                .containsExactly(
                        logicalDisplayEvent(LOGICAL_DISPLAY_EVENT_FRAME_RATE_OVERRIDES_CHANGED))
                .inOrder();
    }

    @EnableFlags({
            Flags.FLAG_ENABLE_DISPLAY_EVENT_MERGING,
            Flags.FLAG_DISPLAY_LISTENER_PERFORMANCE_IMPROVEMENTS,
            Flags.FLAG_COMMITTED_STATE_SEPARATE_EVENT,
    })
    @Test
    public void testMultipleDisplays_sendsSeparateEvents() {
        int otherDisplayId = 2;
        FakeDisplayDevice otherDisplayDevice = createDisplayDevice("otherUniqueId");
        LogicalDisplay otherDisplay = createLogicalDisplay(otherDisplayId, GROUP_ID,
                otherDisplayDevice);

        // First batch of events: connect first display.
        assertThat(updateDisplay(mLogicalDisplay)).isFalse();
        mController.sendPendingEventsLocked();

        // Second batch of events: add first display and connect second display.
        assertThat(updateDisplay(mLogicalDisplay)).isTrue();
        assertThat(updateDisplay(otherDisplay)).isFalse();
        mController.sendPendingEventsLocked();

        // Third batch of events: update the refresh rate of first display and add second display.
        DisplayInfo oldDisplayInfo = copyDisplayInfo(mLogicalDisplay);
        updateDisplayDeviceInfo(info -> {
            info.renderFrameRate = 120.0f;
        });
        assertThat(updateDisplay(mLogicalDisplay, oldDisplayInfo)).isTrue();
        assertThat(updateDisplay(otherDisplay)).isTrue();
        mController.sendPendingEventsLocked();

        // Fourth batch of events: remove first display and update name of second display.
        mLogicalDisplay.setPrimaryDisplayDeviceLocked(null);
        assertThat(updateDisplay(mLogicalDisplay)).isFalse();
        oldDisplayInfo = copyDisplayInfo(otherDisplay);
        updateDisplayDeviceInfo(otherDisplay, otherDisplayDevice, info -> {
            info.name = "newName";
            info.state = Display.STATE_OFF;
            info.committedState = Display.STATE_OFF;
        });
        assertThat(updateDisplay(otherDisplay, oldDisplayInfo)).isTrue();
        mController.sendPendingEventsLocked();

        // Fifth batch of events: disconnect first display.
        assertThat(updateDisplay(mLogicalDisplay)).isTrue();
        mController.sendPendingEventsLocked();

        assertThat(mListener.mEvents)
                .containsExactly(
                        // First batch of events.
                        logicalDisplayEvent(DISPLAY_ID, LOGICAL_DISPLAY_EVENT_CONNECTED),
                        // Second batch of events.
                        displaysChangedEvent(), // from first display.
                        logicalDisplayEvent(otherDisplayId, LOGICAL_DISPLAY_EVENT_CONNECTED),
                        logicalDisplayEvent(DISPLAY_ID, LOGICAL_DISPLAY_EVENT_ADDED),
                        // Third batch of events.
                        displaysChangedEvent(), // from second display.
                        logicalDisplayEvent(otherDisplayId, LOGICAL_DISPLAY_EVENT_ADDED),
                        logicalDisplayEvent(DISPLAY_ID, LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED),
                        // Fourth batch of events.
                        displaysChangedEvent(), // from first and second displays.
                        logicalDisplayEvent(otherDisplayId,
                                  LOGICAL_DISPLAY_EVENT_BASIC_CHANGED
                                | LOGICAL_DISPLAY_EVENT_STATE_CHANGED
                                | LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED),
                        logicalDisplayEvent(DISPLAY_ID, LOGICAL_DISPLAY_EVENT_REMOVED),
                        // Fifth batch of events.
                        logicalDisplayEvent(DISPLAY_ID, LOGICAL_DISPLAY_EVENT_DISCONNECTED))
                .inOrder();
    }

    private boolean updateDisplayAndSendEvents(LogicalDisplay display) {
        return updateDisplayAndSendEvents(display, display.getDisplayInfoLocked());
    }

    private boolean updateDisplayAndSendEvents(LogicalDisplay display, DisplayInfo oldDisplayInfo) {
        return updateDisplayAndSendEvents(display, oldDisplayInfo, DIFF_EVERYTHING,
                /* wasDirty= */ false);
    }

    private boolean updateDisplayAndSendEvents(LogicalDisplay display, DisplayInfo oldDisplayInfo,
            int diff, boolean wasDirty) {
        boolean isUpdateComplete = updateDisplay(display, oldDisplayInfo, diff, wasDirty);
        mController.sendPendingEventsLocked();
        return isUpdateComplete;
    }

    private boolean updateDisplay(LogicalDisplay display) {
        return updateDisplay(display, display.getDisplayInfoLocked());
    }

    private boolean updateDisplay(LogicalDisplay display, DisplayInfo oldDisplayInfo) {
        return updateDisplay(display, oldDisplayInfo, DIFF_EVERYTHING, /* wasDirty= */ false);
    }

    private boolean updateDisplay(LogicalDisplay display, DisplayInfo oldDisplayInfo,
            int diff, boolean wasDirty) {
        return mController.updateLogicalDisplayStateLocked(display,
                oldDisplayInfo, oldDisplayInfo, diff, wasDirty);
    }

    private void updateGroupAndSendEvents(DisplayGroup displayGroup) {
        mController.updateDisplayGroupStateLocked(displayGroup);
        mController.sendPendingEventsLocked();
    }

    private static Event displaysChangedEvent() {
        return new Event(Event.Type.DISPLAYS_CHANGED, 0, 0, 0, 0);
    }

    private static Event logicalDisplayEvent(int eventMask) {
        return logicalDisplayEvent(DISPLAY_ID, eventMask);
    }

    private static Event logicalDisplayEvent(int displayId, int eventMask) {
        return new Event(Event.Type.LOGICAL_DISPLAY_EVENT, displayId, eventMask, 0, 0);
    }

    private static Event displayGroupEvent(int event) {
        return displayGroupEvent(GROUP_ID, event);
    }

    private static Event displayGroupEvent(int groupId, int event) {
        return new Event(Event.Type.DISPLAY_GROUP_EVENT, 0, 0, groupId, event);
    }

    private LogicalDisplay createLogicalDisplay(int displayId, int groupId,
            DisplayDevice displayDevice) {
        LogicalDisplay display = new LogicalDisplay(displayId, LAYER_STACK, displayDevice,
                new CopyOnWriteSparseArray<>());
        display.updateDisplayGroupIdLocked(groupId);
        display.updateLocked(mDeviceRepo);
        return display;
    }

    private FakeDisplayDevice createDisplayDevice(String uniqueId) {
        DisplayDeviceConfig displayDeviceConfig = DisplayDeviceConfig.create(mContext,
                /* useConfigXml= */ false, new DisplayManagerFlags());
        FakeDisplayDevice device = new FakeDisplayDevice(createDisplayDeviceInfo(uniqueId),
                displayDeviceConfig, mContext);
        mDeviceRepo.onDisplayDeviceEvent(device, DisplayAdapter.DISPLAY_DEVICE_EVENT_ADDED);
        return device;
    }

    private static DisplayDeviceInfo createDisplayDeviceInfo(String uniqueId) {
        DisplayDeviceInfo displayDeviceInfo = new DisplayDeviceInfo();
        displayDeviceInfo.uniqueId = uniqueId;
        displayDeviceInfo.width = DISPLAY_WIDTH;
        displayDeviceInfo.height = DISPLAY_HEIGHT;
        displayDeviceInfo.touch = DisplayDeviceInfo.TOUCH_INTERNAL;
        displayDeviceInfo.modeId = MODE_ID;
        displayDeviceInfo.state = Display.STATE_ON;
        displayDeviceInfo.committedState = Display.STATE_ON;
        displayDeviceInfo.renderFrameRate = DISPLAY_REFRESH_RATE;
        displayDeviceInfo.hdrSdrRatio = 1.0f;
        displayDeviceInfo.supportedModes = new Display.Mode[] {
                new Display.Mode(MODE_ID, DISPLAY_WIDTH, DISPLAY_HEIGHT, DISPLAY_REFRESH_RATE)
        };
        return displayDeviceInfo;
    }

    private void updateDisplayDeviceInfo(Consumer<DisplayDeviceInfo> updateFn) {
        updateDisplayDeviceInfo(mLogicalDisplay, mDisplayDevice, updateFn);
    }

    private void updateDisplayDeviceInfo(LogicalDisplay display, FakeDisplayDevice device,
            Consumer<DisplayDeviceInfo> updateFn) {
        updateFn.accept(device.mInfo);
        display.updateLocked(mDeviceRepo);
    }

    private void addDisplayAndClearEvents(LogicalDisplay display) {
        // Connect and add display.
        assertThat(updateDisplayAndSendEvents(display)).isFalse();
        assertThat(updateDisplayAndSendEvents(display)).isTrue();

        int displayId = display.getDisplayIdLocked();
        assertThat(mListener.mEvents)
                .containsExactly(
                        logicalDisplayEvent(displayId, LOGICAL_DISPLAY_EVENT_CONNECTED),
                        displaysChangedEvent(), // with LOGICAL_DISPLAY_EVENT_ADDED.
                        logicalDisplayEvent(displayId, LOGICAL_DISPLAY_EVENT_ADDED))
                .inOrder();
        mListener.mEvents.clear();
    }

    private DisplayInfo copyDisplayInfo(LogicalDisplay display) {
        DisplayInfo copy = new DisplayInfo();
        copy.copyFrom(display.getDisplayInfoLocked());
        return copy;
    }

    /** Represents a single event sent by the controller. */
    private record Event(Type type, int displayId, int displayEventMask, int groupId,
                            int groupEvent) {
        enum Type {
            DISPLAYS_CHANGED,
            LOGICAL_DISPLAY_EVENT,
            DISPLAY_GROUP_EVENT
        }
    }

    /** Test listener to capture events in order for verification. */
    private static class TestListener implements LogicalDisplayEventController.Listener {
        private final List<Event> mEvents = new ArrayList<>();

        @Override
        public void onDisplaysChangedLocked() {
            mEvents.add(displaysChangedEvent());
        }

        @Override
        public void onLogicalDisplayEventLocked(int displayId, int eventMask) {
            mEvents.add(logicalDisplayEvent(displayId, eventMask));
        }

        @Override
        public void onDisplayGroupEventLocked(int groupId, int event) {
            mEvents.add(displayGroupEvent(groupId, event));
        }
    }

    /** Fake display device for testing. */
    private static class FakeDisplayDevice extends DisplayDevice {
        private final DisplayDeviceInfo mInfo;
        private final DisplayDeviceConfig mConfig;

        FakeDisplayDevice(DisplayDeviceInfo info, DisplayDeviceConfig config, Context context) {
            super(/* displayAdapter= */ null, /* displayToken= */ null, info.uniqueId, context);
            mInfo = info;
            mConfig = config;
        }

        @Override
        public boolean hasStableUniqueId() {
            return mInfo.uniqueId != null;
        }

        @Override
        public DisplayDeviceInfo getDisplayDeviceInfoLocked() {
            DisplayDeviceInfo info = new DisplayDeviceInfo();
            info.copyFrom(mInfo);
            return info;
        }

        @Override
        public DisplayDeviceConfig getDisplayDeviceConfig() {
            return mConfig;
        }
    }
}
