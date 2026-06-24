/*
 * Copyright (C) 2020 The Android Open Source Project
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

import static android.hardware.devicestate.DeviceState.PROPERTY_EMULATED_ONLY;
import static android.hardware.devicestate.DeviceState.PROPERTY_FOLDABLE_DISPLAY_CONFIGURATION_INNER_PRIMARY;
import static android.hardware.devicestate.DeviceState.PROPERTY_FOLDABLE_DISPLAY_CONFIGURATION_OUTER_PRIMARY;
import static android.hardware.devicestate.DeviceState.PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED;
import static android.hardware.devicestate.DeviceState.PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_LID_CLOSED;
import static android.hardware.devicestate.DeviceState.PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_LID_OPEN;
import static android.hardware.devicestate.DeviceState.PROPERTY_POWER_CONFIGURATION_TRIGGER_SLEEP;
import static android.hardware.devicestate.DeviceState.PROPERTY_POWER_CONFIGURATION_TRIGGER_WAKE;
import static android.hardware.devicestate.DeviceStateManager.INVALID_DEVICE_STATE;
import static android.hardware.devicestate.feature.flags.Flags.deviceStatePropertyMigration;
import static android.view.Display.DEFAULT_DISPLAY;

import static com.android.server.display.DeviceStateToLayoutMap.STATE_DEFAULT;
import static com.android.server.display.DisplayDeviceInfo.FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY;
import static com.android.server.display.DisplayGroupAllocator.GROUP_TYPE_PRIMARY;
import static com.android.server.display.DisplayGroupAllocator.REASON_EXTENDED;
import static com.android.server.display.DisplayGroupAllocator.REASON_PROJECTED;
import static com.android.server.display.DisplayGroupAllocator.calculateGroupId;
import static com.android.server.display.DisplayGroupEvent.DISPLAY_GROUP_EVENT_ADDED;
import static com.android.server.display.DisplayGroupEvent.DISPLAY_GROUP_EVENT_CHANGED;
import static com.android.server.display.DisplayGroupEvent.DISPLAY_GROUP_EVENT_REMOVED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_BASIC_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_CONNECTED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_DISCONNECTED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_FRAME_RATE_OVERRIDES_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_ADDED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_REMOVED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_STATE_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_SWAPPED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_DEVICE_STATE_TRANSITION;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED;
import static com.android.server.display.layout.Layout.DEFAULT_DISPLAY_GROUP_NAME;
import static com.android.server.display.layout.Layout.Display.POSITION_UNKNOWN;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.hardware.devicestate.DeviceState;
import android.hardware.devicestate.DeviceStateManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.CopyOnWriteSparseArray;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.util.SparseIntArray;
import android.view.Display;
import android.view.DisplayAddress;
import android.view.DisplayInfo;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.display.feature.DisplayManagerFlags;
import com.android.server.display.feature.flags.Flags;
import com.android.server.display.layout.DisplayIdProducer;
import com.android.server.display.layout.Layout;
import com.android.server.display.utils.DebugUtils;
import com.android.server.policy.WindowManagerPolicy;
import com.android.server.utils.FoldSettingProvider;

import java.io.PrintWriter;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Responsible for creating {@link LogicalDisplay}s and associating them to the
 * {@link DisplayDevice} objects supplied through {@link DisplayAdapter.Listener}.
 *
 * Additionally this class will keep track of which {@link DisplayGroup} each
 * {@link LogicalDisplay} belongs to.
 *
 * For devices with a single internal display, the mapping is done once and left
 * alone. For devices with multiple built-in displays, such as foldable devices,
 * {@link LogicalDisplay}s can be remapped to different {@link DisplayDevice}s.
 */
class LogicalDisplayMapper implements DisplayDeviceRepository.Listener {
    private static final String TAG = "LogicalDisplayMapper";

    // To enable these logs, run:
    // 'adb shell setprop persist.log.tag.LogicalDisplayMapper DEBUG && adb reboot'
    private static final boolean DEBUG = DebugUtils.isDebuggable(TAG);

    private static final int TIMEOUT_STATE_TRANSITION_MILLIS = 500;

    private static final int MSG_TRANSITION_TO_PENDING_DEVICE_STATE = 1;

    private static int sNextNonDefaultDisplayId = DEFAULT_DISPLAY + 1;

    /**
     * Temporary display info, used for comparing display configurations.
     */
    private final DisplayInfo mTempDisplayInfo = new DisplayInfo();
    private final DisplayInfo mTempNonOverrideDisplayInfo = new DisplayInfo();

    /**
     * True if the display mapper service should pretend there is only one display
     * and only tell applications about the existence of the default logical display.
     * The display manager can still mirror content to secondary displays but applications
     * cannot present unique content on those displays.
     * Used for demonstration purposes only.
     */
    private final boolean mSingleDisplayDemoMode;

    /**
     * True if the device can have more than one internal display on at a time.
     */
    private final boolean mSupportsConcurrentInternalDisplays;

    /**
     * Wake the device when transitioning into these device state.
     */
    private final SparseBooleanArray mDeviceStatesOnWhichToWakeUp;

    /**
     * Sleep the device when transitioning into these device state.
     */
    private final SparseBooleanArray mDeviceStatesOnWhichToSelectiveSleep;

    /**
     * Map of all logical displays indexed by logical display id.
     * Any modification to mLogicalDisplays must invalidate the DisplayManagerGlobal cache.
     * TODO: multi-display - Move the aforementioned comment?
     */
    private final SparseArray<LogicalDisplay> mLogicalDisplays =
            new SparseArray<LogicalDisplay>();

    /** Map of all display groups indexed by display group id. */
    private final SparseArray<DisplayGroup> mDisplayGroups = new SparseArray<>();

    /**
     * Map of display groups which are linked to virtual devices (all displays in the group are
     * linked to that device). Keyed by virtual device unique id.
     */
    private final SparseIntArray mDeviceDisplayGroupIds = new SparseIntArray();

    /**
     * Map of display group ids indexed by display group name.
     */
    private final ArrayMap<String, Integer> mDisplayGroupIdsByName = new ArrayMap<>();

    private final DisplayDeviceRepository mDisplayDeviceRepo;
    private final DeviceStateToLayoutMap mDeviceStateToLayoutMap;
    private final LogicalDisplayEventController mLogicalDisplayEventController;
    private final Listener mListener;
    private final DisplayManagerService.SyncRoot mSyncRoot;
    private final LogicalDisplayMapperHandler mHandler;
    private final FoldSettingProvider mFoldSettingProvider;
    private final PowerManager mPowerManager;
    private final ModeRequestManager mModeRequestManager;

    /**
     * ArrayMap of display device unique ID to virtual device ID. Used in {@link
     * #updateLogicalDisplaysLocked} to establish which Virtual Devices own which Virtual Displays.
     */
    private final ArrayMap<String, Integer> mVirtualDeviceDisplayMapping = new ArrayMap<>();
    private WindowManagerPolicy mWindowManagerPolicy;

    private int mNextNonDefaultGroupId = Display.DEFAULT_DISPLAY_GROUP + 1;
    private final DisplayIdProducer mIdProducer = (isDefault) ->
            isDefault ? DEFAULT_DISPLAY : sNextNonDefaultDisplayId++;
    private Layout mCurrentLayout = null;
    private DeviceState mDeviceState = INVALID_DEVICE_STATE;
    private DeviceState mPendingDeviceState = INVALID_DEVICE_STATE;
    private DeviceState mDeviceStateToBeAppliedAfterBoot = INVALID_DEVICE_STATE;
    private boolean mBootCompleted = false;
    private boolean mIsInteractive;
    private final DisplayManagerFlags mFlags;
    private final Context mContext;
    private final DisplayGroupAllocator mDisplayGroupAllocator;
    private final Predicate<DisplayInfo> mIsDisplayAllowedInTopology;
    // Returns the unique ID of the display that was marked as the default display in the
    // topology that will be restored after the given display events.
    // 1st argument: list of displays to add
    // 2nd argument: list of displays to remove
    private final BiFunction<List<DisplayInfo>, List<DisplayInfo>, String>
            mUniqueIdOfNewDefaultDisplaySupplier;
    private final CopyOnWriteSparseArray<LogicalDisplay.CachedDisplayInfo> mDisplayInfoCache;

    LogicalDisplayMapper(@NonNull Context context, FoldSettingProvider foldSettingProvider,
                         @NonNull DisplayDeviceRepository repo,
                         @NonNull Listener listener,
                         @NonNull DisplayManagerService.SyncRoot syncRoot,
                         @NonNull Handler handler, DisplayManagerFlags flags,
                         Predicate<DisplayInfo> isDisplayAllowedInTopology,
                         BiFunction<List<DisplayInfo>, List<DisplayInfo>, String>
                                 uniqueIdOfNewDefaultDisplaySupplier,
                         CopyOnWriteSparseArray<LogicalDisplay.CachedDisplayInfo> displayInfoCache,
                         ModeRequestManager modeRequestManager) {
        this(context, foldSettingProvider, repo, listener, syncRoot, handler,
                new DeviceStateToLayoutMap(
                        (isDefault) -> isDefault ? DEFAULT_DISPLAY
                                : sNextNonDefaultDisplayId++),
                flags, new DisplayGroupAllocator(context),
                isDisplayAllowedInTopology, uniqueIdOfNewDefaultDisplaySupplier,
                displayInfoCache, modeRequestManager);
    }

    LogicalDisplayMapper(@NonNull Context context, FoldSettingProvider foldSettingProvider,
                         @NonNull DisplayDeviceRepository repo, @NonNull Listener listener,
                         @NonNull DisplayManagerService.SyncRoot syncRoot,
                         @NonNull Handler handler,
                         @NonNull DeviceStateToLayoutMap deviceStateToLayoutMap,
                         DisplayManagerFlags flags, DisplayGroupAllocator displayGroupAllocator,
                         Predicate<DisplayInfo> isDisplayAllowedInTopology,
                         BiFunction<List<DisplayInfo>, List<DisplayInfo>, String>
                                 uniqueIdOfNewDefaultDisplaySupplier,
                         CopyOnWriteSparseArray<LogicalDisplay.CachedDisplayInfo> displayInfoCache,
                         ModeRequestManager modeRequestManager) {
        mSyncRoot = syncRoot;
        mContext = context;
        mPowerManager = context.getSystemService(PowerManager.class);
        mIsInteractive = mPowerManager.isInteractive();
        mHandler = new LogicalDisplayMapperHandler(handler.getLooper());
        mDisplayDeviceRepo = repo;
        mListener = listener;
        mLogicalDisplayEventController = new LogicalDisplayEventController(new EventListener());
        mFoldSettingProvider = foldSettingProvider;
        mSingleDisplayDemoMode = SystemProperties.getBoolean("persist.demo.singledisplay", false);
        mSupportsConcurrentInternalDisplays = context.getResources().getBoolean(
                com.android.internal.R.bool.config_supportsConcurrentInternalDisplays);
        mDeviceStatesOnWhichToWakeUp = toSparseBooleanArray(context.getResources().getIntArray(
                com.android.internal.R.array.config_deviceStatesOnWhichToWakeUp));
        mDeviceStatesOnWhichToSelectiveSleep = toSparseBooleanArray(
                context.getResources().getIntArray(
                        com.android.internal.R.array.config_deviceStatesOnWhichToSleep));
        mDisplayDeviceRepo.addListener(this);
        mDeviceStateToLayoutMap = deviceStateToLayoutMap;
        mFlags = flags;
        mDisplayGroupAllocator = displayGroupAllocator;
        mIsDisplayAllowedInTopology = isDisplayAllowedInTopology;
        mUniqueIdOfNewDefaultDisplaySupplier = uniqueIdOfNewDefaultDisplaySupplier;
        mDisplayInfoCache = displayInfoCache;
        mModeRequestManager = modeRequestManager;
        mModeRequestManager.setLogicalDisplayGetter(this::getDisplayLocked);
    }

    @Override
    public void onDisplayDeviceEventLocked(DisplayDevice device, int event) {
        switch (event) {
            case DisplayDeviceRepository.DISPLAY_DEVICE_EVENT_ADDED:
                if (DEBUG) {
                    Slog.d(TAG, "Display device added: " + device.getDisplayDeviceInfoLocked());
                }
                handleDisplayDeviceAddedLocked(device);
                break;

            case DisplayDeviceRepository.DISPLAY_DEVICE_EVENT_REMOVED:
                if (DEBUG) {
                    Slog.d(TAG, "Display device removed: " + device.getDisplayDeviceInfoLocked());
                }
                handleDisplayDeviceRemovedLocked(device);
                updateLogicalDisplaysLocked();
                break;
        }
    }

    @Override
    public void onDisplayDeviceChangedLocked(DisplayDevice device, int diff) {
        if (DEBUG) {
            Slog.d(TAG, "Display device changed: " + device.getDisplayDeviceInfoLocked());
        }
        finishStateTransitionLocked(false /*force*/);
        updateLogicalDisplaysLocked(diff);
    }

    @Override
    public void onTraversalRequested() {
        mListener.onTraversalRequested();
    }

    public void onWindowManagerReady() {
        mWindowManagerPolicy = LocalServices.getService(WindowManagerPolicy.class);
    }

    public LogicalDisplay getDisplayLocked(int displayId) {
        return getDisplayLocked(displayId, /* includeDisabled= */ true);
    }

    public LogicalDisplay getDisplayLocked(int displayId, boolean includeDisabled) {
        LogicalDisplay display = mLogicalDisplays.get(displayId);
        if (display == null || display.isEnabledLocked() || includeDisabled) {
            return display;
        }
        return null;
    }

    public LogicalDisplay getDisplayLocked(DisplayDevice device) {
        return getDisplayLocked(device, /* includeDisabled= */ true);
    }

    public LogicalDisplay getDisplayLocked(DisplayDevice device, boolean includeDisabled) {
        if (device == null) {
            return null;
        }
        final int count = mLogicalDisplays.size();
        for (int i = 0; i < count; i++) {
            final LogicalDisplay display = mLogicalDisplays.valueAt(i);
            if (display.getPrimaryDisplayDeviceLocked() == device) {
                if (display.isEnabledLocked() || includeDisabled) {
                    return display;
                }
                return null;
            }
        }
        return null;
    }

    public int[] getDisplayIdsLocked(int callingUid, boolean includeDisabled) {
        final int count = mLogicalDisplays.size();
        int[] displayIds = new int[count];
        int n = 0;
        for (int i = 0; i < count; i++) {
            LogicalDisplay display = mLogicalDisplays.valueAt(i);
            if (display.isEnabledLocked() || includeDisabled) {
                DisplayInfo info = display.getDisplayInfoLocked();
                if (info.hasAccess(callingUid)) {
                    displayIds[n++] = mLogicalDisplays.keyAt(i);
                }
            }
        }
        if (n != count) {
            displayIds = Arrays.copyOfRange(displayIds, 0, n);
        }
        return displayIds;
    }

    public int[] getDisplayIdsForGroupLocked(int groupId) {
        DisplayGroup displayGroup = mDisplayGroups.get(groupId);
        if (displayGroup == null) {
            return new int[]{};
        }
        return displayGroup.getIdsLocked();
    }

    public SparseArray<int[]> getDisplayIdsByGroupIdLocked() {
        SparseArray<int[]> displayIdsByGroupIds = new SparseArray<>();
        for (int i = 0; i < mDisplayGroups.size(); i++) {
            final int displayGroupId = mDisplayGroups.keyAt(i);
            displayIdsByGroupIds.put(displayGroupId, getDisplayIdsForGroupLocked(displayGroupId));
        }
        return displayIdsByGroupIds;
    }

    public SparseIntArray getGroupIdsByDisplayIdsLocked() {
        final SparseIntArray mapping = new SparseIntArray(mLogicalDisplays.size());

        final int size = mLogicalDisplays.size();
        for (int i = 0; i < size; i++) {
            final var display = mLogicalDisplays.valueAt(i);
            mapping.put(display.getDisplayIdLocked(), display.getDisplayGroupIdLocked());
        }

        return mapping;
    }

    public void forEachLocked(Consumer<LogicalDisplay> consumer) {
        forEachLocked(consumer, /* includeDisabled= */ true);
    }

    public void forEachLocked(Consumer<LogicalDisplay> consumer, boolean includeDisabled) {
        final int count = mLogicalDisplays.size();
        for (int i = 0; i < count; i++) {
            LogicalDisplay display = mLogicalDisplays.valueAt(i);
            if (display.isEnabledLocked() || includeDisabled) {
                consumer.accept(display);
            }
        }
    }

    @VisibleForTesting
    public int getDisplayGroupIdFromDisplayIdLocked(int displayId) {
        final LogicalDisplay display = getDisplayLocked(displayId);
        if (display == null) {
            return Display.INVALID_DISPLAY_GROUP;
        }

        final int size = mDisplayGroups.size();
        for (int i = 0; i < size; i++) {
            final DisplayGroup displayGroup = mDisplayGroups.valueAt(i);
            if (displayGroup.containsLocked(display)) {
                return mDisplayGroups.keyAt(i);
            }
        }

        return Display.INVALID_DISPLAY_GROUP;
    }

    public DisplayGroup getDisplayGroupLocked(int groupId) {
        return mDisplayGroups.get(groupId);
    }

    /**
     * Returns the {@link DisplayInfo} for this device state, indicated by the given display id. The
     * DisplayInfo represents the attributes of the indicated display in the layout associated with
     * this state. This is used to get display information for various displays in various states;
     * e.g. to help apps preload resources for the possible display states.
     *
     * @param deviceState the state to query possible layouts for
     * @param displayId   the display id to retrieve
     * @return {@code null} if no corresponding {@link DisplayInfo} could be found, or the
     * {@link DisplayInfo} with a matching display id.
     */
    @Nullable
    public DisplayInfo getDisplayInfoForStateLocked(int deviceState, int displayId) {
        // Retrieve the layout for this particular state.
        final Layout layout = mDeviceStateToLayoutMap.get(deviceState);
        if (layout == null) {
            // TODO(b/352019542): remove the log once b/345960547 is fixed.
            Slog.d(TAG, "Cannot get layout for given state:" + deviceState);
            return null;
        }
        // Retrieve the details of the given display within this layout.
        Layout.Display display = layout.getById(displayId);
        if (display == null) {
            // TODO(b/352019542): remove the log once b/345960547 is fixed.
            Slog.d(TAG, "Cannot get display for given layout:" + layout);
            return null;
        }
        // Retrieve the display info for the display that matches the display id.
        final DisplayDevice device = mDisplayDeviceRepo.getByAddressLocked(display.getAddress());
        if (device == null) {
            Slog.w(TAG, "The display device (" + display.getAddress()
                    + "), is not available for the display state " + mDeviceState.getIdentifier());
            return null;
        }
        LogicalDisplay logicalDisplay = getDisplayLocked(device, /* includeDisabled= */ true);
        if (logicalDisplay == null) {
            Slog.w(TAG, "The logical display associated with address (" + display.getAddress()
                    + "), is not available for the display state " + mDeviceState);
            return null;
        }
        DisplayInfo displayInfo = new DisplayInfo(logicalDisplay.getDisplayInfoLocked());
        displayInfo.displayId = displayId;
        return displayInfo;
    }

    public boolean onUserPreferredModesRequestedLocked(
            @NonNull ModeRequestManager.UserPreferredModeRequest[] requests) {
        return mModeRequestManager.onUserPreferredModesRequestedLocked(requests, mLogicalDisplays);
    }

    public List<Integer> downgradePreferredModesLocked() {
        return mModeRequestManager.downgradePreferredModesLocked(mLogicalDisplays);
    }

    public void dumpLocked(PrintWriter pw) {
        pw.println("LogicalDisplayMapper:");
        pw.println("---------------------");
        IndentingPrintWriter ipw = new IndentingPrintWriter(pw, "  ");
        ipw.increaseIndent();

        ipw.println("mSingleDisplayDemoMode=" + mSingleDisplayDemoMode);
        ipw.println("mCurrentLayout=" + mCurrentLayout);
        ipw.println("mDeviceStatesOnWhichToWakeUp=" + mDeviceStatesOnWhichToWakeUp);
        ipw.println("mDeviceStatesOnWhichSelectiveSleep=" + mDeviceStatesOnWhichToSelectiveSleep);
        ipw.println("mIsInteractive=" + mIsInteractive);
        ipw.println("mBootCompleted=" + mBootCompleted);

        ipw.println();

        ipw.println("mDeviceState=" + mDeviceState.getIdentifier());
        ipw.println("mPendingDeviceState=" + mPendingDeviceState.getIdentifier());
        ipw.println("mDeviceStateToBeAppliedAfterBoot="
                + mDeviceStateToBeAppliedAfterBoot.getIdentifier());

        final int logicalDisplayCount = mLogicalDisplays.size();
        ipw.println();
        ipw.println("Logical Displays: size=" + logicalDisplayCount);
        for (int i = 0; i < logicalDisplayCount; i++) {
            int displayId = mLogicalDisplays.keyAt(i);
            LogicalDisplay display = mLogicalDisplays.valueAt(i);
            ipw.println("Display " + displayId + ":");
            ipw.increaseIndent();
            display.dumpLocked(ipw);
            ipw.decreaseIndent();
            ipw.println();
        }

        final int displayGroupCount = mDisplayGroups.size();
        ipw.println();
        ipw.println("Display Groups: size=" + displayGroupCount);
        for (int i = 0; i < displayGroupCount; i++) {
            int groupId = mDisplayGroups.keyAt(i);
            DisplayGroup displayGroup = mDisplayGroups.valueAt(i);
            ipw.println("Group " + groupId + ":");
            ipw.increaseIndent();
            displayGroup.dumpLocked(ipw);
            ipw.decreaseIndent();
            ipw.println();
        }


        mDeviceStateToLayoutMap.dumpLocked(ipw);
    }

    /**
     * Creates an association between a displayDevice and a virtual device. Any displays associated
     * with this virtual device will be grouped together in a single {@link DisplayGroup} unless
     * created with {@link Display.FLAG_OWN_DISPLAY_GROUP}.
     *
     * @param displayDevice the displayDevice to be linked
     * @param virtualDeviceUniqueId the unique ID of the virtual device.
     */
    void associateDisplayDeviceWithVirtualDevice(
            DisplayDevice displayDevice, int virtualDeviceUniqueId) {
        mVirtualDeviceDisplayMapping.put(displayDevice.getUniqueId(), virtualDeviceUniqueId);
    }

    void setDeviceState(DeviceState state) {
        // Because mIsInteractive is updated asynchronously, there is a rare chance that is might
        // be stale when we get a devicestate update. This can result in us not waking a device when
        // we unfold.  We update the interactive state here to match the true current state.
        // When the async update follows, it should result in an no-op.
        boolean isInteractive = mPowerManager.isInteractive();
        synchronized (mSyncRoot) {
            boolean changed = updateInteractivityLocked(isInteractive);
            if (DEBUG && changed) {
                Slog.d(TAG, "Stale interactive state caught, new state: " + isInteractive);
            }
            setDeviceStateLocked(state);
        }
    }

    private void setDeviceStateLocked(DeviceState state) {
        if (!mBootCompleted) {
            // The boot animation might still be in progress, we do not want to switch states now
            // as the boot animation would end up with an incorrect size.
            if (DEBUG) {
                Slog.d(TAG, "Postponing transition to state: "
                        + state.getIdentifier() + " until boot is completed");
            }
            mDeviceStateToBeAppliedAfterBoot = state;
            return;
        }

        if (mDeviceState.hasProperty(PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED)
                && !state.hasProperty(PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED)) {
            prepareForTransitionOutOfDockedStateLocked();
        } else if (!mDeviceState.hasProperty(PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED)
                && state.hasProperty(PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED)) {
            createLayoutWithDefaultSecondaryDisplayLocked(
                    getNewDefaultDisplayFromTopology(List.of(),
                            List.of(getDisplayLocked(DEFAULT_DISPLAY).getDisplayInfoLocked())),
                    state.getIdentifier());
        }

        // As part of a state transition, we may need to turn off some displays temporarily so that
        // the transition is smooth. Plus, on some devices, only one internal displays can be
        // on at a time. We use LogicalDisplay.setIsInTransition to mark a display that needs to be
        // temporarily turned off.
        resetLayoutLocked(mDeviceState, state, /* transitionValue= */ true);
        mPendingDeviceState = state;
        mDeviceStateToBeAppliedAfterBoot = INVALID_DEVICE_STATE;
        final boolean wakeDevice = shouldDeviceBeWoken(mPendingDeviceState, mDeviceState,
                mIsInteractive, mBootCompleted);
        final boolean sleepDevice = shouldDeviceBePutToSleep(mPendingDeviceState, mDeviceState,
                mIsInteractive, mBootCompleted);

        Slog.i(TAG, "Requesting Transition to state: " + state.getIdentifier() + ", from state="
                + mDeviceState.getIdentifier() + ", interactive=" + mIsInteractive
                + ", mBootCompleted=" + mBootCompleted + ", triggerWake=" + state.hasProperty(
                PROPERTY_POWER_CONFIGURATION_TRIGGER_WAKE) + ", triggerSleep=" + state.hasProperty(
                PROPERTY_POWER_CONFIGURATION_TRIGGER_SLEEP) + ", docked=" + state.hasProperty(
                PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED) + ", foldSetting="
                + mFoldSettingProvider.getFoldSettingValue() + ", wakeDevice=" + wakeDevice
                + ", sleepDevice=" + sleepDevice);

        // If all displays are off already, we can just transition here, unless we are trying to
        // wake or sleep the device as part of this transition. In that case defer the final
        // transition until later once the device is awake/asleep.
        if (areAllTransitioningDisplaysOffLocked() && !wakeDevice && !sleepDevice) {
            transitionToPendingStateLocked();
            return;
        }

        if (DEBUG) {
            Slog.d(TAG, "Postponing transition to state: " + mPendingDeviceState.getIdentifier());
        }
        // Send the transitioning phase updates to DisplayManager so that the displays can
        // start turning OFF in preparation for the new layout.
        updateLogicalDisplaysLocked();

        if (wakeDevice || sleepDevice) {
            if (wakeDevice) {
                // We already told the displays to turn off, now we need to wake the device as
                // we transition to this new state. We do it here so that the waking happens
                // between the transition from one layout to another.
                final int wakeReason;
                final String wakeDetails;
                if (state.hasProperty(PROPERTY_FOLDABLE_DISPLAY_CONFIGURATION_INNER_PRIMARY)) {
                    wakeReason = PowerManager.WAKE_REASON_UNFOLD_DEVICE;
                    wakeDetails = "server.display:unfold";
                } else if (state.hasProperty(PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_LID_OPEN)) {
                    wakeReason = PowerManager.WAKE_REASON_LID;
                    wakeDetails = "server.display:lid_open";
                } else {
                    wakeReason = PowerManager.GO_TO_SLEEP_REASON_UNKNOWN;
                    wakeDetails = "";
                }
                mHandler.post(() -> {
                    mPowerManager.wakeUp(SystemClock.uptimeMillis(), wakeReason, wakeDetails);
                });
            } else if (sleepDevice) {
                // Send the device to sleep when required.
                final int goToSleepReason;
                final int goToSleepFlag;
                if (state.hasProperty(PROPERTY_FOLDABLE_DISPLAY_CONFIGURATION_OUTER_PRIMARY)) {
                    goToSleepReason = PowerManager.GO_TO_SLEEP_REASON_DEVICE_FOLD;
                    goToSleepFlag = mFoldSettingProvider.shouldSleepOnFold() ? 0
                            : PowerManager.GO_TO_SLEEP_FLAG_SOFT_SLEEP;
                } else if (state.hasProperty(PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_LID_CLOSED)
                        || state.hasProperty(PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED)) {
                    goToSleepReason = PowerManager.GO_TO_SLEEP_REASON_LID_SWITCH;
                    goToSleepFlag = 0;
                } else {
                    goToSleepReason = PowerManager.GO_TO_SLEEP_REASON_UNKNOWN;
                    goToSleepFlag = 0;
                }
                mHandler.post(() -> {
                    mPowerManager.goToSleep(SystemClock.uptimeMillis(), goToSleepReason,
                            goToSleepFlag);
                });
            }
        }

        mHandler.sendEmptyMessageDelayed(MSG_TRANSITION_TO_PENDING_DEVICE_STATE,
                TIMEOUT_STATE_TRANSITION_MILLIS);
    }

    void onBootCompleted() {
        synchronized (mSyncRoot) {
            mBootCompleted = true;
            if (!mDeviceStateToBeAppliedAfterBoot.equals(INVALID_DEVICE_STATE)) {
                setDeviceStateLocked(mDeviceStateToBeAppliedAfterBoot);
            }
            mDisplayGroupAllocator.initLater(mContext);
        }
    }

    void onEarlyInteractivityChange(boolean globalIsInteractive) {
        // This callback tells us when the global interactivity changes, but we care about the
        // default display's interactivity. Otherwise, on foldable devices, we may not wake up on
        // unfold if there is an active secondary display group (like Android Auto virtual display).
        boolean interactive = mPowerManager.isInteractive();
        synchronized (mSyncRoot) {
            if (updateInteractivityLocked(interactive)) {
                finishStateTransitionLocked(false /*force*/);
            }
        }
    }

    /**
     * Updates interactivity.
     * @return true if the saved value changed.
     */
    boolean updateInteractivityLocked(boolean isInteractive) {
        if (mIsInteractive != isInteractive) {
            mIsInteractive = isInteractive;
            return true;
        }
        return false;
    }

    /**
     * Returns if the device should be woken up or not. Called to check if the device state we are
     * moving to is one that should awake the device, as well as if we are moving from a device
     * state that shouldn't have been already woken from.
     *
     * @param pendingState device state we are moving to
     * @param currentState device state we are currently in
     * @param isInteractive if the device is in an interactive state
     * @param isBootCompleted is the device fully booted
     *
     * @see #shouldDeviceBePutToSleep
     * @see #setDeviceStateLocked
     */
    private boolean shouldDeviceBeWoken(DeviceState pendingState, DeviceState currentState,
            boolean isInteractive, boolean isBootCompleted) {
        if (deviceStatePropertyMigration()) {
            if (currentState.hasProperties(PROPERTY_EMULATED_ONLY)
                    && !pendingState.hasProperties(PROPERTY_EMULATED_ONLY)) {
                // Do not wake the device, since this transition may occur due to the user pressing
                // the power button to exit an emulated state.
                return false;
            }

            return pendingState.hasProperty(PROPERTY_POWER_CONFIGURATION_TRIGGER_WAKE)
                    && !currentState.equals(INVALID_DEVICE_STATE)
                    && !currentState.hasProperty(PROPERTY_POWER_CONFIGURATION_TRIGGER_WAKE)
                    && !isInteractive && isBootCompleted;
        } else {
            return mDeviceStatesOnWhichToWakeUp.get(pendingState.getIdentifier())
                    && !mDeviceStatesOnWhichToWakeUp.get(currentState.getIdentifier())
                    && !isInteractive && isBootCompleted;
        }
    }

    /**
     * Returns if the device should be put to sleep or not.
     *
     * Includes a check to verify that the device state that we are moving to, {@code pendingState},
     * is the same as the physical state of the device, {@code baseState}. Also if the
     * 'Stay Awake On Fold' is not enabled. Different values for these parameters indicate a device
     * state override is active, and we shouldn't put the device to sleep to provide a better user
     * experience.
     *
     * If transitioning to the docked state, the device should go to sleep if no default
     * secondary display was found, i.e. no special layout was created for the docked state.
     *
     * @param pendingState device state we are moving to
     * @param currentState device state we are currently in
     * @param isInteractive if the device is in an interactive state
     * @param isBootCompleted is the device fully booted
     *
     * @see #shouldDeviceBeWoken
     * @see #setDeviceStateLocked
     */
    private boolean shouldDeviceBePutToSleep(DeviceState pendingState, DeviceState currentState,
            boolean isInteractive, boolean isBootCompleted) {
        if (android.hardware.devicestate.feature.flags.Flags.deviceStatePropertyMigration()) {
            return (pendingState.hasProperty(PROPERTY_POWER_CONFIGURATION_TRIGGER_SLEEP) || (
                    pendingState.hasProperty(PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED)
                            && mDeviceStateToLayoutMap.get(pendingState.getIdentifier())
                            == mDeviceStateToLayoutMap.get(STATE_DEFAULT)))
                    && !currentState.equals(INVALID_DEVICE_STATE)
                    && !currentState.hasProperty(PROPERTY_POWER_CONFIGURATION_TRIGGER_SLEEP)
                    && isInteractive
                    && isBootCompleted
                    && !(pendingState.hasProperty(
                    PROPERTY_FOLDABLE_DISPLAY_CONFIGURATION_OUTER_PRIMARY)
                    && mFoldSettingProvider.shouldStayAwakeOnFold());
        } else {
            return currentState.getIdentifier()
                    != DeviceStateManager.INVALID_DEVICE_STATE_IDENTIFIER
                    && pendingState.getIdentifier()
                    != DeviceStateManager.INVALID_DEVICE_STATE_IDENTIFIER
                    && mDeviceStatesOnWhichToSelectiveSleep.get(pendingState.getIdentifier())
                    && !mDeviceStatesOnWhichToSelectiveSleep.get(currentState.getIdentifier())
                    && isInteractive
                    && isBootCompleted
                    && !mFoldSettingProvider.shouldStayAwakeOnFold();
        }
    }

    private boolean areAllTransitioningDisplaysOffLocked() {
        final int count = mLogicalDisplays.size();
        for (int i = 0; i < count; i++) {
            final LogicalDisplay display = mLogicalDisplays.valueAt(i);
            if (!display.isInTransitionLocked()) {
                continue;
            }

            final DisplayDevice device = display.getPrimaryDisplayDeviceLocked();
            if (device != null) {
                final DisplayDeviceInfo info = device.getDisplayDeviceInfoLocked();
                if (info.state != Display.STATE_OFF) {
                    return false;
                }
            }
        }
        return true;
    }

    private void transitionToPendingStateLocked() {
        resetLayoutLocked(mDeviceState, mPendingDeviceState, /* transitionValue= */ false);
        mDeviceState = mPendingDeviceState;
        mPendingDeviceState = INVALID_DEVICE_STATE;
        applyLayoutLocked();
        updateLogicalDisplaysLocked();
    }

    private void finishStateTransitionLocked(boolean force) {
        if (mPendingDeviceState.equals(INVALID_DEVICE_STATE)) {
            return;
        }

        final boolean waitingToWakeDevice = shouldDeviceBeWoken(mPendingDeviceState, mDeviceState,
                mIsInteractive, mBootCompleted);
        // The device should only wait for sleep if #shouldStayAwakeOnFold method returns false.
        // If not, device should be marked ready for transition immediately.
        final boolean waitingToSleepDevice = shouldDeviceBePutToSleep(mPendingDeviceState,
                mDeviceState, mIsInteractive, mBootCompleted)
                && !shouldStayAwakeOnFold(mPendingDeviceState);

        final boolean displaysOff = areAllTransitioningDisplaysOffLocked();
        final boolean isReadyToTransition = displaysOff && !waitingToWakeDevice
                && !waitingToSleepDevice;

        if (isReadyToTransition || force) {
            transitionToPendingStateLocked();
            mHandler.removeMessages(MSG_TRANSITION_TO_PENDING_DEVICE_STATE);
        } else if (DEBUG) {
            Slog.d(TAG, "Not yet ready to transition to state=" + mPendingDeviceState
                    + " with displays-off=" + displaysOff + ", mIsInteractive=" + mIsInteractive);
        }
    }

    private void handleDisplayDeviceAddedLocked(DisplayDevice device) {
        DisplayDeviceInfo deviceInfo = device.getDisplayDeviceInfoLocked();
        // The default Display needs to have additional initialization.
        // This initializes a default dynamic display layout for the default
        // device, which is used as a fallback in case no static layout definitions
        // exist or cannot be loaded.
        if ((deviceInfo.flags & FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY) != 0) {
            initializeDefaultDisplayDeviceLocked(device);
        }

        // Create a logical display for the new display device
        createNewLogicalDisplayLocked(device, mIdProducer.getId(/* isDefault= */ false));

        if (mDeviceState.hasProperty(PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED)) {
            LogicalDisplay newDefaultDisplay = getNewDefaultDisplayFromTopology(
                    List.of(getDisplayLocked(device).getDisplayInfoLocked()), List.of());
            if (newDefaultDisplay != null
                    && newDefaultDisplay.getDisplayIdLocked() != DEFAULT_DISPLAY) {
                createLayoutWithDefaultSecondaryDisplayLocked(newDefaultDisplay,
                        mDeviceState.getIdentifier());
            }
        }
        applyLayoutLocked();
        updateLogicalDisplaysLocked();

        // Re-query logical display, since it might have changed since createNewLogicalDisplayLocked
        final LogicalDisplay display = getDisplayLocked(device);
        if (display == null) {
            Slog.e(TAG, "handleDisplayDeviceAddedLocked: logical display was not created "
                    + "for device " + deviceInfo);
            return;
        }
        if (display.isEnabledLocked()) {
            mModeRequestManager.mapAddedLogicalDisplay(device.getUniqueId(),
                display.getDisplayInfoLocked());
        }
    }

    private void handleDisplayDeviceRemovedLocked(DisplayDevice device) {
        LogicalDisplay display = getDisplayLocked(device, true);
        if (display != null) {
            mModeRequestManager.onDisplayRemoved(display.getDisplayIdLocked());
        }
        // Remove any virtual device mapping which exists for the display.
        mVirtualDeviceDisplayMapping.remove(device.getUniqueId());

        boolean layoutUpdated = false;
        if (mDeviceState.hasProperty(PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED)) {
            LogicalDisplay newDefaultDisplay = getNewDefaultDisplayFromTopology(List.of(),
                    List.of(getDisplayLocked(device).getDisplayInfoLocked()));
            if (newDefaultDisplay != null
                    && newDefaultDisplay.getDisplayIdLocked() != DEFAULT_DISPLAY
                    && newDefaultDisplay.getPrimaryDisplayDeviceLocked() != device) {
                createLayoutWithDefaultSecondaryDisplayLocked(newDefaultDisplay,
                        mDeviceState.getIdentifier());
                layoutUpdated = true;
            }
        }
        if (!layoutUpdated) {
            layoutUpdated = findNewDefaultSecondaryDisplayIfNeededLocked(device)
                    || findNewDefaultDisplayIfNeededLocked(device);
        }
        if (layoutUpdated) {
            applyLayoutLocked();
        }
    }

    @VisibleForTesting
    void updateLogicalDisplays() {
        synchronized (mSyncRoot) {
            updateLogicalDisplaysLocked();
        }
    }

    void updateLogicalDisplaysLocked() {
        updateLogicalDisplaysLocked(DisplayDeviceInfo.DIFF_EVERYTHING);
    }

    private void updateLogicalDisplaysLocked(int diff) {
        if (Flags.logicalDisplayEventControllerEnabled()) {
            updateLogicalDisplaysLocked(diff, /* isSecondLoop= */ false);
        } else {
            oldUpdateLogicalDisplaysLocked(diff, /* isSecondLoop= */ false);
        }
    }

    /**
     * Updates the rest of the display system once all the changes are applied for display
     * devices and logical displays. The includes releasing invalid/empty LogicalDisplays,
     * creating/adjusting/removing DisplayGroups, and notifying the rest of the system of the
     * relevant changes.
     *
     * @param diff The DisplayDeviceInfo.DIFF_* of what actually changed to enable finer-grained
     *             display update listeners
     * @param isSecondLoop If true, this is the second time this is called for the same change.
     */
    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    private void oldUpdateLogicalDisplaysLocked(int diff, boolean isSecondLoop) {
        boolean reloop = false;
        // Go through all the displays and figure out if they need to be updated.
        // Loops in reverse so that displays can be removed during the loop without affecting the
        // rest of the loop.
        for (int i = mLogicalDisplays.size() - 1; i >= 0; i--) {
            final int displayId = mLogicalDisplays.keyAt(i);
            LogicalDisplay display = mLogicalDisplays.valueAt(i);
            boolean wasDirty = display.isDirtyLocked();
            mTempDisplayInfo.copyFrom(display.getDisplayInfoLocked());
            display.getNonOverrideDisplayInfoLocked(mTempNonOverrideDisplayInfo);

            display.updateLocked(mDisplayDeviceRepo);
            assignDisplayGroupLocked(display);

            final DisplayInfo newDisplayInfo = display.getDisplayInfoLocked();
            final boolean wasPreviouslyUpdated =
                    mLogicalDisplayEventController.wasDisplayPreviouslyUpdatedLocked(displayId);
            final boolean wasPreviouslyEnabled =
                    mLogicalDisplayEventController.wasDisplayPreviouslyEnabledLocked(displayId);
            final boolean isCurrentlyEnabled = display.isEnabledLocked();
            int logicalDisplayEventMask =
                    mLogicalDisplayEventController.getPendingDisplayEventMaskLocked(displayId);
            boolean hasBasicInfoChanged =
                    !mTempDisplayInfo.equals(newDisplayInfo, /* compareOnlyBasicChanges */ true);

            // The display is no longer valid and needs to be removed.
            if (!display.isValidLocked()) {
                // Remove from group
                final DisplayGroup displayGroup = getDisplayGroupLocked(
                        getDisplayGroupIdFromDisplayIdLocked(displayId));
                if (displayGroup != null) {
                    displayGroup.removeDisplayLocked(display);
                }

                if (wasPreviouslyUpdated) {
                    // The display isn't actually removed from our internal data structures until
                    // after the notification is sent; see {@link #sendUpdatesForDisplaysLocked}.
                    if (wasPreviouslyEnabled) {
                        // We still need to send LOGICAL_DISPLAY_EVENT_DISCONNECTED
                        reloop = true;
                        logicalDisplayEventMask |= LOGICAL_DISPLAY_EVENT_REMOVED;
                    } else {
                        mLogicalDisplayEventController.removeDisplayStateLocked(displayId);
                        logicalDisplayEventMask |= LOGICAL_DISPLAY_EVENT_DISCONNECTED;
                    }
                } else {
                    // This display never left this class, safe to remove without notification
                    mLogicalDisplays.removeAt(i);
                    if (displayId != Display.DEFAULT_DISPLAY) {
                        mDisplayInfoCache.remove(displayId);
                    }
                }
                mLogicalDisplayEventController.setDisplayEventMaskLocked(displayId,
                        logicalDisplayEventMask);
                continue;

            // The display is new.
            } else if (!wasPreviouslyUpdated) {
                // We still need to send LOGICAL_DISPLAY_EVENT_ADDED
                reloop = true;
                logicalDisplayEventMask |= LOGICAL_DISPLAY_EVENT_CONNECTED;
            // Underlying displays device has changed to a different one.
            } else if (!TextUtils.equals(mTempDisplayInfo.uniqueId, newDisplayInfo.uniqueId)) {
                logicalDisplayEventMask |= LOGICAL_DISPLAY_EVENT_SWAPPED;

            // Something about the display device has changed.
            } else if (wasPreviouslyEnabled != isCurrentlyEnabled) {
                int event = isCurrentlyEnabled ? LOGICAL_DISPLAY_EVENT_ADDED :
                        LOGICAL_DISPLAY_EVENT_REMOVED;
                logicalDisplayEventMask |= event;
            } else if (wasDirty) {
                // If only the hdr/sdr ratio changed, then send just the event for that case
                if ((diff == DisplayDeviceInfo.DIFF_HDR_SDR_RATIO)) {
                    logicalDisplayEventMask |= LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED;
                } else {
                    logicalDisplayEventMask |= LOGICAL_DISPLAY_EVENT_BASIC_CHANGED
                            | LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED
                            | LOGICAL_DISPLAY_EVENT_STATE_CHANGED;
                }
            } else if (hasBasicInfoChanged
                    || LogicalDisplayEvent.hasRefreshRateChanges(mTempDisplayInfo, newDisplayInfo)
                    || mTempDisplayInfo.committedState != newDisplayInfo.committedState) {
                // If only the hdr/sdr ratio changed, then send just the event for that case
                if ((diff == DisplayDeviceInfo.DIFF_HDR_SDR_RATIO)) {
                    logicalDisplayEventMask |= LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED;
                } else {
                    if (hasBasicInfoChanged) {
                        logicalDisplayEventMask |= LOGICAL_DISPLAY_EVENT_BASIC_CHANGED;
                    }
                    logicalDisplayEventMask |=
                            LogicalDisplayEvent.forNonBasicDisplayPropertyChanges(
                                    mTempDisplayInfo, newDisplayInfo);
                }

            // The display is involved in a display layout transition
            } else if (mLogicalDisplayEventController.isDisplayStateInTransitionLocked(displayId)) {
                logicalDisplayEventMask |= LOGICAL_DISPLAY_EVENT_DEVICE_STATE_TRANSITION;

            // Display frame rate overrides changed.
            } else if (!display.getPendingFrameRateOverrideUids().isEmpty()) {
                logicalDisplayEventMask |= LOGICAL_DISPLAY_EVENT_FRAME_RATE_OVERRIDES_CHANGED;

            // Non-override display values changed.
            } else {
                // While application shouldn't know nor care about the non-overridden info, we
                // still need to let WindowManager know so it can update its own internal state for
                // things like display cutouts.
                display.getNonOverrideDisplayInfoLocked(mTempDisplayInfo);
                if (!mTempNonOverrideDisplayInfo.equals(mTempDisplayInfo,
                        /* compareOnlyBasicChanges */ true)) {
                    logicalDisplayEventMask |= LOGICAL_DISPLAY_EVENT_BASIC_CHANGED;
                }
                logicalDisplayEventMask |=
                        LogicalDisplayEvent.forNonBasicDisplayPropertyChanges(
                                mTempNonOverrideDisplayInfo, mTempDisplayInfo);
            }
            mLogicalDisplayEventController.setDisplayEventMaskLocked(displayId,
                    logicalDisplayEventMask);
            mLogicalDisplayEventController.setDisplayStateUpdatedLocked(displayId);
        }

        // Go through the groups and do the same thing. We do this after displays since group
        // information can change in the previous loop.
        // Loops in reverse so that groups can be removed during the loop without affecting the
        // rest of the loop.
        for (int i = mDisplayGroups.size() - 1; i >= 0; i--) {
            final int groupId = mDisplayGroups.keyAt(i);
            final DisplayGroup group = mDisplayGroups.valueAt(i);
            final boolean wasPreviouslyUpdated =
                    mLogicalDisplayEventController.wasDisplayGroupPreviouslyUpdatedLocked(groupId);
            final int changeCount = group.getChangeCountLocked();
            final int previousChangeCount =
                    mLogicalDisplayEventController.getDisplayGroupPreviousChangeCountLocked(
                            groupId);

            if (group.isEmptyLocked()) {
                mLogicalDisplayEventController.removeDisplayGroupChangeCountLocked(groupId);
                if (wasPreviouslyUpdated) {
                    mLogicalDisplayEventController.setDisplayGroupEventLocked(groupId,
                            DISPLAY_GROUP_EVENT_REMOVED);
                }
                continue;
            } else if (!wasPreviouslyUpdated) {
                mLogicalDisplayEventController.setDisplayGroupEventLocked(groupId,
                        DISPLAY_GROUP_EVENT_ADDED);
            } else if (previousChangeCount != changeCount) {
                mLogicalDisplayEventController.setDisplayGroupEventLocked(groupId,
                        DISPLAY_GROUP_EVENT_CHANGED);
            }
            mLogicalDisplayEventController.setDisplayGroupChangeCountLocked(groupId, changeCount);
        }

        // Send the multi-display listener updates, here the order of the events does not matter,
        // since we have only single event whenever any change like addition/removal/update happens.
        sendDisplaysListenerUpdates();

        // Send the display and display group updates in order by message type. This is important
        // to ensure that addition and removal notifications happen in the right order.
        sendUpdatesForDisplaysLocked(LOGICAL_DISPLAY_EVENT_DEVICE_STATE_TRANSITION);
        sendUpdatesForGroupsLocked(DISPLAY_GROUP_EVENT_ADDED);
        if (Flags.enableDisplayEventMerging()) {
            sendUpdatesForDisplaysLocked(LOGICAL_DISPLAY_EVENT_REMOVED
                    | LOGICAL_DISPLAY_EVENT_DISCONNECTED
                    | LOGICAL_DISPLAY_EVENT_BASIC_CHANGED
                    | LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED
                    | LOGICAL_DISPLAY_EVENT_STATE_CHANGED
                    | LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED
                    | LOGICAL_DISPLAY_EVENT_FRAME_RATE_OVERRIDES_CHANGED
                    | LOGICAL_DISPLAY_EVENT_SWAPPED
                    | LOGICAL_DISPLAY_EVENT_CONNECTED
                    | LOGICAL_DISPLAY_EVENT_ADDED
                    | LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED
            );
        } else {
            sendUpdatesForDisplaysLocked(LOGICAL_DISPLAY_EVENT_REMOVED);
            sendUpdatesForDisplaysLocked(LOGICAL_DISPLAY_EVENT_DISCONNECTED);
            sendUpdatesForDisplaysLocked(LOGICAL_DISPLAY_EVENT_BASIC_CHANGED);
            sendUpdatesForDisplaysLocked(LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED);
            sendUpdatesForDisplaysLocked(LOGICAL_DISPLAY_EVENT_STATE_CHANGED);
            sendUpdatesForDisplaysLocked(LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED);
            sendUpdatesForDisplaysLocked(LOGICAL_DISPLAY_EVENT_FRAME_RATE_OVERRIDES_CHANGED);
            sendUpdatesForDisplaysLocked(LOGICAL_DISPLAY_EVENT_SWAPPED);
            sendUpdatesForDisplaysLocked(LOGICAL_DISPLAY_EVENT_CONNECTED);
            sendUpdatesForDisplaysLocked(LOGICAL_DISPLAY_EVENT_ADDED);
            sendUpdatesForDisplaysLocked(LOGICAL_DISPLAY_EVENT_HDR_SDR_RATIO_CHANGED);
        }
        sendUpdatesForGroupsLocked(DISPLAY_GROUP_EVENT_CHANGED);
        sendUpdatesForGroupsLocked(DISPLAY_GROUP_EVENT_REMOVED);

        mLogicalDisplayEventController.clearPendingEventsLocked();

        if (reloop) {
            if (isSecondLoop) {
                Slog.wtf(TAG, "Trying to loop a third time");
                return;
            }
            oldUpdateLogicalDisplaysLocked(diff, /* isSecondLoop= */ true);
        }
    }

    /**
     * Updates the rest of the display system once all the changes are applied for display devices
     * and logical displays. The includes releasing invalid/empty LogicalDisplays,
     * creating/adjusting/removing DisplayGroups, and notifying the rest of the system of the
     * relevant changes.
     *
     * @param diff The DisplayDeviceInfo.DIFF_* of what actually changed to enable finer-grained
     *     display update listeners
     * @param isSecondLoop If true, this is the second time this is called for the same change.
     */
    private void updateLogicalDisplaysLocked(int diff, boolean isSecondLoop) {
        boolean reloop = false;
        // Go through all the displays and figure out if they need to be updated.
        // Loops in reverse so that displays can be removed during the loop without affecting the
        // rest of the loop.
        for (int i = mLogicalDisplays.size() - 1; i >= 0; i--) {
            final int displayId = mLogicalDisplays.keyAt(i);
            LogicalDisplay display = mLogicalDisplays.valueAt(i);
            boolean wasDirty = display.isDirtyLocked();
            mTempDisplayInfo.copyFrom(display.getDisplayInfoLocked());
            display.getNonOverrideDisplayInfoLocked(mTempNonOverrideDisplayInfo);

            display.updateLocked(mDisplayDeviceRepo);
            assignDisplayGroupLocked(display);

            // The display is no longer valid and needs to be removed.
            if (!display.isValidLocked()) {
                // Remove from group
                final DisplayGroup displayGroup =
                        getDisplayGroupLocked(getDisplayGroupIdFromDisplayIdLocked(displayId));
                if (displayGroup != null) {
                    displayGroup.removeDisplayLocked(display);
                }

                // The display isn't actually removed from our internal data structures until
                // after the notification is sent; see {@link #sendUpdatesForDisplaysLocked},
                // unless the display never left this class and can be removed right away.
                if (!mLogicalDisplayEventController.wasDisplayPreviouslyUpdatedLocked(displayId)) {
                    mLogicalDisplays.removeAt(i);
                    if (displayId != Display.DEFAULT_DISPLAY) {
                        mDisplayInfoCache.remove(displayId);
                    }
                }
            }

            // If the update is not complete for any display then it needs to reloop.
            reloop |= !mLogicalDisplayEventController.updateLogicalDisplayStateLocked(display,
                    mTempDisplayInfo, mTempNonOverrideDisplayInfo, diff, wasDirty);
        }

        // Go through the groups and do the same thing. We do this after displays since group
        // information can change in the previous loop.
        // Loops in reverse so that groups can be removed during the loop without affecting the
        // rest of the loop.
        for (int i = mDisplayGroups.size() - 1; i >= 0; i--) {
            mLogicalDisplayEventController.updateDisplayGroupStateLocked(mDisplayGroups.valueAt(i));
        }

        // Send all pending events before doing a second loop.
        mLogicalDisplayEventController.sendPendingEventsLocked();

        if (reloop) {
            if (isSecondLoop) {
                Slog.wtf(TAG, "Trying to loop a third time");
                return;
            }
            updateLogicalDisplaysLocked(diff, /* isSecondLoop= */ true);
        }
    }

    /**
     * Send the specified message for all relevant displays in the specified display-to-message map.
     */
    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    private void sendUpdatesForDisplaysLocked(int eventMask) {
        SparseIntArray logicalDisplaysToUpdate =
                mLogicalDisplayEventController.getPendingLogicalDisplayEventsLocked();
        for (int i = logicalDisplaysToUpdate.size() - 1; i >= 0; --i) {
            final int logicalDisplayEventMask = logicalDisplaysToUpdate.valueAt(i);
            final int eventsToDispatch = eventMask & logicalDisplayEventMask;
            if (eventsToDispatch == 0) {
                continue;
            }

            final int id = logicalDisplaysToUpdate.keyAt(i);
            final LogicalDisplay display = getDisplayLocked(id);
            if (DEBUG) {
                final DisplayDevice device = display.getPrimaryDisplayDeviceLocked();
                final String uniqueId = device == null ? "null" : device.getUniqueId();
                Slog.d(TAG, "Sending " + LogicalDisplayEvent.toString(eventsToDispatch) + " for "
                        + "display=" + id + " with device=" + uniqueId);
            }

            if ((eventsToDispatch & LOGICAL_DISPLAY_EVENT_ADDED) != 0) {
                mLogicalDisplayEventController.setDisplayEnabledLocked(id);
            } else if ((eventsToDispatch & LOGICAL_DISPLAY_EVENT_REMOVED) != 0) {
                mLogicalDisplayEventController.removeDisplayEnabledLocked(id);
            }

            if ((eventsToDispatch & LOGICAL_DISPLAY_EVENT_DISCONNECTED) != 0) {
                mLogicalDisplays.delete(id);
                if (id != Display.DEFAULT_DISPLAY) {
                    mDisplayInfoCache.remove(id);
                }
            }

            mListener.onLogicalDisplayEventLocked(display, eventsToDispatch);
        }
    }

    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    private void sendDisplaysListenerUpdates() {
        if (mLogicalDisplayEventController.hasPendingDisplaysChangedEventLocked()) {
            mListener.onDisplaysChangedLocked();
        }
    }

    /**
     * Send the specified message for all relevant display groups in the specified message map.
     */
    // TODO(b/377856043): Remove this once display_event_controller_enabled is enabled.
    private void sendUpdatesForGroupsLocked(int msg) {
        SparseIntArray displayGroupsToUpdate =
                mLogicalDisplayEventController.getPendingDisplayGroupEventsLocked();
        for (int i = displayGroupsToUpdate.size() - 1; i >= 0; --i) {
            final int currMsg = displayGroupsToUpdate.valueAt(i);
            if (currMsg != msg) {
                continue;
            }

            final int id = displayGroupsToUpdate.keyAt(i);
            mListener.onDisplayGroupEventLocked(id, msg);
            if (msg == DISPLAY_GROUP_EVENT_REMOVED) {
                // We wait until we sent the EVENT_REMOVED event before actually removing the
                // group.
                mDisplayGroups.delete(id);
                // Remove possible reference to the removed group.
                int deviceIndex = mDeviceDisplayGroupIds.indexOfValue(id);
                if (deviceIndex >= 0) {
                    mDeviceDisplayGroupIds.removeAt(deviceIndex);
                }
            }
        }
    }

    /** This method should be called before LogicalDisplay.updateLocked,
     * DisplayInfo in LogicalDisplay (display.getDisplayInfoLocked()) is not updated yet,
     * and should not be used directly or indirectly in this method */
    private void assignDisplayGroupLocked(LogicalDisplay display) {
        if (!display.isValidLocked()) { // null check for display.mPrimaryDisplayDevice
            return;
        }
        // updated primary device directly from LogicalDisplay (not from DisplayInfo)
        final DisplayDevice displayDevice = display.getPrimaryDisplayDeviceLocked();
        // final in LogicalDisplay
        final int displayId = display.getDisplayIdLocked();
        final String primaryDisplayUniqueId = displayDevice.getUniqueId();
        final Integer linkedDeviceUniqueId =
                mVirtualDeviceDisplayMapping.get(primaryDisplayUniqueId);

        // Get current display group data
        int groupId = getDisplayGroupIdFromDisplayIdLocked(displayId);
        Integer deviceDisplayGroupId = null;
        if (linkedDeviceUniqueId != null
                && mDeviceDisplayGroupIds.indexOfKey(linkedDeviceUniqueId) > 0) {
            deviceDisplayGroupId = mDeviceDisplayGroupIds.get(linkedDeviceUniqueId);
        }
        final DisplayGroup oldGroup = getDisplayGroupLocked(groupId);

        // groupName directly from LogicalDisplay (not from DisplayInfo)
        String groupName = display.getLayoutGroupNameLocked();
        // DisplayDeviceInfo is safe to use, it is updated earlier
        final DisplayDeviceInfo displayDeviceInfo = displayDevice.getDisplayDeviceInfoLocked();

        int decidedGroupId = Display.INVALID_DISPLAY_GROUP;

        // Choose a display group based on the content mode type of the display.
        String requiredGroupType = GROUP_TYPE_PRIMARY;

        if (mFlags.isSeparateTimeoutsEnabled() && TextUtils.isEmpty(groupName)) {
            requiredGroupType = mDisplayGroupAllocator.decideRequiredGroupTypeLocked(
                    display, displayDeviceInfo.type);
            decidedGroupId = calculateGroupId(requiredGroupType, mDisplayGroups);
            groupName = requiredGroupType;
        }
        // Get the new display group if a change is needed, if display group name is empty and
        // {@code DisplayDeviceInfo.FLAG_OWN_DISPLAY_GROUP} is not set, and required group type
        // has not been decided, the display is assigned to the default display group.
        final boolean needsOwnDisplayGroup =
                (displayDeviceInfo.flags & DisplayDeviceInfo.FLAG_OWN_DISPLAY_GROUP) != 0
                        || !TextUtils.isEmpty(groupName);
        final boolean hasOwnDisplayGroup = groupId != Display.DEFAULT_DISPLAY_GROUP;
        final boolean needsDeviceDisplayGroup =
                !needsOwnDisplayGroup && linkedDeviceUniqueId != null;
        final boolean hasDeviceDisplayGroup =
                deviceDisplayGroupId != null && groupId == deviceDisplayGroupId;
        if (groupId == Display.INVALID_DISPLAY_GROUP
                || hasOwnDisplayGroup != needsOwnDisplayGroup
                || hasDeviceDisplayGroup != needsDeviceDisplayGroup
                || decidedGroupId != Display.INVALID_DISPLAY_GROUP) {
            groupId =
                    assignDisplayGroupIdLocked(needsDeviceDisplayGroup, needsOwnDisplayGroup,
                            display.getLayoutGroupNameLocked(), needsDeviceDisplayGroup,
                            linkedDeviceUniqueId, decidedGroupId);
        }

        // Create a new group if needed
        DisplayGroup newGroup = getDisplayGroupLocked(groupId);
        if (newGroup == null) {
            newGroup = new DisplayGroup(groupId);
            newGroup.setGroupName(groupName);
            mDisplayGroups.append(groupId, newGroup);

            int reason = mDisplayGroupAllocator.getContentModeForDisplayLocked(
                    display, displayDeviceInfo.type);

            // We set the flag only if the group being created is a non-default group, is internal
            // or external or virtual, and is explicitly being used for a desktop style content
            // mode.
            boolean shouldBeAdjacent = false;
            if (displayDeviceInfo.type == Display.TYPE_INTERNAL
                    || displayDeviceInfo.type == Display.TYPE_EXTERNAL) {
                shouldBeAdjacent = (reason == REASON_PROJECTED || reason == REASON_EXTENDED);
            } else if (Flags.virtualDisplaysSupportDesktopMode()
                    && displayDeviceInfo.type == Display.TYPE_VIRTUAL) {
                shouldBeAdjacent = (reason == REASON_EXTENDED || reason == REASON_PROJECTED);
            }

            if (groupId != Display.DEFAULT_DISPLAY_GROUP && shouldBeAdjacent) {
                newGroup.setFlags(DisplayGroup.FLAG_DEFAULT_GROUP_ADJACENT);
            }
        }
        if (oldGroup != newGroup) {
            if (oldGroup != null) {
                oldGroup.removeDisplayLocked(display);
            }
            newGroup.addDisplayLocked(display);
            display.updateDisplayGroupIdLocked(groupId);
            Slog.i(TAG, "Setting new display group " + groupId + " for display "
                    + displayId + ", from previous group: "
                    + (oldGroup != null ? oldGroup.getGroupId() : "null")
                    + ", for reason: " + mDisplayGroupAllocator.getReason()
                    + ", with flags: " + newGroup.getFlags());
        }
    }

    /**
     * Goes through all the displays used in the layouts for the specified {@code fromState} and
     * {@code toState} and un/marks them for transition. When a new layout is requested, we
     * mark the displays that will change into a transitional phase so that they can all be turned
     * OFF. Once all are confirmed OFF, then this method gets called again to reset transition
     * marker. This helps to ensure that all display-OFF requests are made before
     * display-ON which in turn hides any resizing-jank windows might incur when switching displays.
     *
     * @param fromState The state we are switching from.
     * @param toState The state we are switching to.
     * @param transitionValue The value to mark the transition state: true == transitioning.
     */
    private void resetLayoutLocked(DeviceState fromState, DeviceState toState,
            boolean transitionValue) {
        if (Flags.skipTransitionPhaseForDockedDeviceState() && (fromState.hasProperty(
                PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED) || toState.hasProperty(
                PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED))) {
            // Skip the transition phase for docked state on desktop devices - it's not needed
            // for external displays.
            return;
        }
        final Layout fromLayout = mDeviceStateToLayoutMap.get(fromState.getIdentifier());
        final Layout toLayout = mDeviceStateToLayoutMap.get(toState.getIdentifier());

        final int count = mLogicalDisplays.size();
        for (int i = 0; i < count; i++) {
            final LogicalDisplay logicalDisplay = mLogicalDisplays.valueAt(i);
            final int displayId = logicalDisplay.getDisplayIdLocked();
            final DisplayDevice device = logicalDisplay.getPrimaryDisplayDeviceLocked();
            if (device == null) {
                // If there's no device, then the logical display is due to be removed. Ignore it.
                continue;
            }

            // Grab the display associations this display-device has in the old layout and the
            // new layout.
            final DisplayAddress address = device.getDisplayDeviceInfoLocked().address;

            // Virtual displays do not have addresses, so account for nulls.
            final Layout.Display fromDisplay =
                    address != null ? fromLayout.getByAddress(address) : null;
            final Layout.Display toDisplay =
                    address != null ? toLayout.getByAddress(address) : null;

            // If the display is in one of the layouts but not the other, then the content will
            // change, so in this case we also want to blank the displays to avoid jank.
            final boolean displayNotInBothLayouts = (fromDisplay == null) != (toDisplay == null);

            // If a layout doesn't mention a display-device at all, then the display-device defaults
            // to enabled. This is why we treat null as "enabled" in the code below.
            final boolean wasEnabled = fromDisplay == null || fromDisplay.isEnabled();
            final boolean willBeEnabled = toDisplay == null || toDisplay.isEnabled();

            final boolean deviceHasNewLogicalDisplayId = fromDisplay != null && toDisplay != null
                    && fromDisplay.getLogicalDisplayId() != toDisplay.getLogicalDisplayId();

            // We consider a display-device as changing/transition if
            // 1) It's already marked as transitioning
            // 2) It's going from enabled to disabled, or vice versa
            // 3) It's enabled, but it's mapped to a new logical display ID. To the user this
            //    would look like apps moving from one screen to another since task-stacks stay
            //    with the logical display [ID].
            // 4) It's in one layout but not the other, so the content will change.
            final boolean isTransitioning =
                    logicalDisplay.isInTransitionLocked()
                    || (wasEnabled != willBeEnabled)
                    || deviceHasNewLogicalDisplayId
                    || displayNotInBothLayouts;

            if (isTransitioning) {
                if (transitionValue != logicalDisplay.isInTransitionLocked()) {
                    Slog.i(TAG, "Set isInTransition on display " + displayId + ": "
                            + transitionValue);
                }
                // This will either mark the display as "transitioning" if we are starting to change
                // the device state, or remove the transitioning marker if the state change is
                // ending.
                logicalDisplay.setIsInTransitionLocked(transitionValue);
                mLogicalDisplayEventController.setDisplayStateInTransitionLocked(displayId);
            }
        }
    }

    /**
     * Apply (or reapply) the currently selected display layout.
     */
    private void applyLayoutLocked() {
        final Layout oldLayout = mCurrentLayout;
        mCurrentLayout = mDeviceStateToLayoutMap.get(mDeviceState.getIdentifier());
        Slog.i(TAG, "Applying layout: " + mCurrentLayout + ", Previous layout: " + oldLayout);

        // Go through each of the displays in the current layout set.
        final int size = mCurrentLayout.size();
        for (int i = 0; i < size; i++) {
            final Layout.Display displayLayout = mCurrentLayout.getAt(i);

            // If the underlying display-device we want to use for this display
            // doesn't exist, then skip it. This can happen at startup as display-devices
            // trickle in one at a time. When the new display finally shows up, the layout is
            // recalculated so that the display is properly added to the current layout.
            final DisplayAddress address = displayLayout.getAddress();
            final DisplayDevice device = mDisplayDeviceRepo.getByAddressLocked(address);
            if (device == null) {
                Slog.w(TAG, "applyLayoutLocked: The display device (" + address + "), is not "
                        + "available for the display state " + mDeviceState.getIdentifier());
                continue;
            }

            // Now that we have a display-device, we need a LogicalDisplay to map it to. Find the
            // right one, if it doesn't exist, create a new one.
            final int logicalDisplayId = displayLayout.getLogicalDisplayId();

            LogicalDisplay newDisplay = getDisplayLocked(logicalDisplayId);
            boolean newDisplayCreated = false;
            if (newDisplay == null) {
                newDisplay = createNewLogicalDisplayLocked(
                        null /*displayDevice*/, logicalDisplayId);
                newDisplayCreated = true;
            }

            // Now swap the underlying display devices between the old display and the new display
            final LogicalDisplay oldDisplay = getDisplayLocked(device);
            if (newDisplay != oldDisplay) {
                // Display is swapping, notify WindowManager, so it can prepare for
                // the display switch
                if (!newDisplayCreated && mWindowManagerPolicy != null) {
                    mWindowManagerPolicy.onDisplaySwitchStart(newDisplay.getDisplayIdLocked());
                }

                newDisplay.swapDisplaysLocked(oldDisplay);
            }
            DisplayDeviceConfig config = device.getDisplayDeviceConfig();

            newDisplay.setDevicePositionLocked(displayLayout.getPosition());
            newDisplay.setLeadDisplayLocked(displayLayout.getLeadDisplayId());
            newDisplay.updateLayoutLimitedRefreshRateLocked(
                    config.getRefreshRange(displayLayout.getRefreshRateZoneId())
            );
            newDisplay.updateThermalRefreshRateThrottling(
                    config.getThermalRefreshRateThrottlingData(
                            displayLayout.getRefreshRateThermalThrottlingMapId()
                    )
            );
            setEnabledLocked(newDisplay, displayLayout.isEnabled());
            newDisplay.setThermalBrightnessThrottlingDataIdLocked(
                    displayLayout.getThermalBrightnessThrottlingMapId() == null
                            ? DisplayDeviceConfig.DEFAULT_ID
                            : displayLayout.getThermalBrightnessThrottlingMapId());
            newDisplay.setPowerThrottlingDataIdLocked(
                    displayLayout.getPowerThrottlingMapId() == null
                            ? DisplayDeviceConfig.DEFAULT_ID
                            : displayLayout.getPowerThrottlingMapId());
            newDisplay.setDisplayGroupNameLocked(displayLayout.getDisplayGroupName());
        }
    }

    /**
     * Creates a new logical display for the specified device and display Id and adds it to the list
     * of logical displays.
     *
     * @param device The device to associate with the LogicalDisplay.
     * @param displayId The display ID to give the new display. If invalid, a new ID is assigned.
     * @return The new logical display if created, null otherwise.
     */
    private LogicalDisplay createNewLogicalDisplayLocked(DisplayDevice device, int displayId) {
        final int layerStack = assignLayerStackLocked(displayId);
        final LogicalDisplay display = new LogicalDisplay(displayId, layerStack, device,
                mFlags.isSyncedResolutionSwitchEnabled(), mDisplayInfoCache);
        display.updateLocked(mDisplayDeviceRepo);

        final DisplayInfo info = display.getDisplayInfoLocked();
        if (info.type == Display.TYPE_INTERNAL && mDeviceStateToLayoutMap.size() > 1) {
            // If this is an internal display and the device uses a display layout configuration,
            // the display should be disabled as later we will receive a device state update, which
            // will tell us which internal displays should be enabled and which should be disabled.
            display.setEnabledLocked(false);
        }

        mLogicalDisplays.put(displayId, display);
        return display;
    }

    void setEnabledLocked(LogicalDisplay display, boolean isEnabled) {
        final int displayId = display.getDisplayIdLocked();
        final DisplayInfo info = display.getDisplayInfoLocked();

        final boolean disallowSecondaryDisplay = mSingleDisplayDemoMode
                && (info.type != Display.TYPE_INTERNAL);
        if (isEnabled && disallowSecondaryDisplay) {
            Slog.i(TAG, "Not creating a logical display for a secondary display because single"
                    + " display demo mode is enabled: " + display.getDisplayInfoLocked());
            isEnabled = false;
        }

        if (display.isEnabledLocked() != isEnabled) {
            Slog.i(TAG, "SetEnabled on display " + displayId + ": " + isEnabled);
            display.setEnabledLocked(isEnabled);
            if (isEnabled) {
                mModeRequestManager.addEnabledDisplay(
                        displayId, display.getDisplayInfoLocked());
            } else {
                mModeRequestManager.onDisplayRemoved(displayId);
            }
        }
    }

    boolean isEnabledInLayoutLocked(LogicalDisplay display) {
        final DisplayInfo info = display.getDisplayInfoLocked();
        Layout layout = mCurrentLayout != null
                ? mCurrentLayout : mDeviceStateToLayoutMap.get(mDeviceState.getIdentifier());
        Layout.Display displayLayout = layout.getByAddress(info.address);
        return displayLayout != null && displayLayout.isEnabled();
    }

    private int assignDisplayGroupIdLocked(boolean needsDeviceDisplayGroup,
            boolean isOwnDisplayGroup, String displayGroupName,
            boolean isDeviceDisplayGroup, Integer linkedDeviceUniqueId, int decidedGroupId) {
        if (decidedGroupId != Display.INVALID_DISPLAY_GROUP && !needsDeviceDisplayGroup) {
            return decidedGroupId;
        }
        if (isDeviceDisplayGroup && linkedDeviceUniqueId != null) {
            int deviceDisplayGroupId = mDeviceDisplayGroupIds.get(linkedDeviceUniqueId);
            // A value of 0 indicates that no device display group was found.
            if (deviceDisplayGroupId == 0) {
                deviceDisplayGroupId = mNextNonDefaultGroupId++;
                mDeviceDisplayGroupIds.put(linkedDeviceUniqueId, deviceDisplayGroupId);
            }
            return deviceDisplayGroupId;
        }
        if (!isOwnDisplayGroup) return Display.DEFAULT_DISPLAY_GROUP;
        Integer displayGroupId = mDisplayGroupIdsByName.get(displayGroupName);
        if (displayGroupId == null) {
            displayGroupId = Integer.valueOf(mNextNonDefaultGroupId++);
            mDisplayGroupIdsByName.put(displayGroupName, displayGroupId);
        }
        return displayGroupId;
    }

    private void initializeDefaultDisplayDeviceLocked(DisplayDevice device) {
        // We always want to make sure that our default layout creates a logical
        // display for the default display device that is found.
        // To that end, when we are notified of a new default display, we add it to
        // the default layout definition if it is not already there.
        final Layout layout = mDeviceStateToLayoutMap.get(STATE_DEFAULT);
        if (layout.getById(DEFAULT_DISPLAY) != null) {
            // The layout should only have one default display
            return;
        }
        final DisplayDeviceInfo info = device.getDisplayDeviceInfoLocked();
        layout.createDefaultDisplayLocked(info.address, mIdProducer);
    }

    private int assignLayerStackLocked(int displayId) {
        // Currently layer stacks and display ids are the same.
        // This need not be the case.
        return displayId;
    }

    private SparseBooleanArray toSparseBooleanArray(int[] input) {
        final SparseBooleanArray retval = new SparseBooleanArray(2);
        for (int i = 0; input != null && i < input.length; i++) {
            retval.put(input[i], true);
        }
        return retval;
    }

    /**
     * Returns true if the device would definitely have outer display ON/Stay Awake on fold based on
     * the value of `Continue using app on fold` setting
     */
    private boolean shouldStayAwakeOnFold(DeviceState pendingState) {
        return pendingState.hasProperty(PROPERTY_FOLDABLE_DISPLAY_CONFIGURATION_OUTER_PRIMARY)
                && (mFoldSettingProvider.shouldStayAwakeOnFold()
                || mFoldSettingProvider.shouldSelectiveStayAwakeOnFold());
    }

    void setDisplayEnabledLocked(@NonNull LogicalDisplay display, boolean enabled) {
        boolean isEnabled = display.isEnabledLocked();
        if (isEnabled == enabled) {
            Slog.w(TAG, "Display is already " + (isEnabled ? "enabled" : "disabled") + ": "
                    + display.getDisplayIdLocked());
            return;
        }
        setEnabledLocked(display, enabled);
        updateLogicalDisplaysLocked();
    }

    /**
     * If transitioning out of the docked state, enable all the displays that were disabled by this
     * state. Also, remove its layout so that a fresh one is created the next time, because the
     * default secondary display might be disconnected in the meantime.
     */
    private void prepareForTransitionOutOfDockedStateLocked() {
        for (int i = 0; i < mCurrentLayout.size(); i++) {
            Layout.Display layoutDisplay = mCurrentLayout.getAt(i);
            DisplayDevice device = mDisplayDeviceRepo.getByAddressLocked(
                    layoutDisplay.getAddress());
            if (device == null) {
                continue;
            }
            getDisplayLocked(device).setEnabledLocked(true);
        }
        mDeviceStateToLayoutMap.remove(mDeviceState.getIdentifier());
    }

    /**
     * Get the display that will be marked as the default display in the restored topology after
     * the given display events.
     */
    @Nullable
    private LogicalDisplay getNewDefaultDisplayFromTopology(List<DisplayInfo> displaysToAdd,
            List<DisplayInfo> displaysToRemove) {
        String uniqueId = mUniqueIdOfNewDefaultDisplaySupplier.apply(displaysToAdd,
                displaysToRemove);
        if (uniqueId == null) {
            return null;
        }
        DisplayDevice displayDevice = mDisplayDeviceRepo.getByUniqueIdLocked(uniqueId);
        if (displayDevice == null) {
            return null;
        }
        return getDisplayLocked(displayDevice);
    }

    /**
     * Create a layout where the internal display is disabled and there is a secondary display that
     * is the default display and is enabled.
     *
     * @param newDefaultDisplayFromTopology The display marked as the default display in the
     *                                      topology. If null, the new default display is picked
     *                                      from the list of available displays.
     * @param identifier                    The identifier of the layout
     */
    private void createLayoutWithDefaultSecondaryDisplayLocked(
            @Nullable LogicalDisplay newDefaultDisplayFromTopology, int identifier) {
        LogicalDisplay defaultDisplay = null;
        if (newDefaultDisplayFromTopology != null) {
            defaultDisplay = newDefaultDisplayFromTopology;
            Slog.i(TAG, "Restoring the default secondary display from the topology: "
                    + newDefaultDisplayFromTopology.getDisplayInfoLocked().uniqueId);
        } else {
            for (int i = 0; i < mLogicalDisplays.size(); i++) {
                LogicalDisplay display = mLogicalDisplays.valueAt(i);
                if (isDisplayAllowedToBeDefaultSecondaryLocked(display)) {
                    defaultDisplay = display;
                    break;
                }
            }
        }
        if (defaultDisplay == null) {
            return;
        }
        Layout layout = new Layout();

        // Default, enabled secondary display
        layout.createDefaultDisplayLocked(defaultDisplay.getPrimaryDisplayDeviceLocked()
                .getDisplayDeviceInfoLocked().address, mIdProducer);

        // Disabled internal display
        layout.createDisplayLocked(mDeviceStateToLayoutMap.get(STATE_DEFAULT).getById(
                        DEFAULT_DISPLAY).getAddress(), /* isDefault= */ false,
                /* isEnabled= */ false, DEFAULT_DISPLAY_GROUP_NAME, mIdProducer,
                POSITION_UNKNOWN, /* leadDisplayAddress= */ null,
                /* brightnessThrottlingMapId= */ null, /* refreshRateZoneId= */ null,
                /* refreshRateThermalThrottlingMapId= */ null,
                /* powerThrottlingMapId= */ null);

        mDeviceStateToLayoutMap.put(identifier, layout);
    }

    private boolean isDisplayAllowedToBeDefaultSecondaryLocked(LogicalDisplay display) {
        DisplayDevice device = display.getPrimaryDisplayDeviceLocked();
        if (device == null) {
            return false;
        }
        DisplayInfo displayInfo = display.getDisplayInfoLocked();
        return displayInfo.type != Display.TYPE_INTERNAL && display.isEnabledLocked()
                && mIsDisplayAllowedInTopology.test(displayInfo)
                && (device.getDisplayDeviceInfoLocked().flags & FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY)
                != 0;
    }

    /**
     * Find a new default secondary display if the current one is being removed. If none can be
     * found, remove the docked state layout so that the default layout is applied instead.
     * @param removedDisplayDevice The display device being removed
     * @return True if the current layout has been modified and needs to be re-applied.
     */
    private boolean findNewDefaultSecondaryDisplayIfNeededLocked(
            DisplayDevice removedDisplayDevice) {
        if (!mDeviceState.hasProperty(PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED)) {
            return false;
        }

        final Layout layout = mDeviceStateToLayoutMap.get(mDeviceState.getIdentifier());
        Layout.Display layoutDefaultDisplay = layout.getById(DEFAULT_DISPLAY);
        DisplayDeviceInfo removedDeviceInfo = removedDisplayDevice.getDisplayDeviceInfoLocked();
        if (layoutDefaultDisplay == null || !layoutDefaultDisplay.getAddress().equals(
                removedDeviceInfo.address)) {
            return false;
        }
        layout.removeDisplayLocked(DEFAULT_DISPLAY);

        // Need to find another secondary display and make it default
        boolean found = false;
        for (int i = 0; i < mLogicalDisplays.size(); i++) {
            LogicalDisplay nextDisplay = mLogicalDisplays.valueAt(i);
            DisplayDevice nextDevice = nextDisplay.getPrimaryDisplayDeviceLocked();
            if (nextDevice == null) {
                continue;
            }
            DisplayDeviceInfo nextDeviceInfo = nextDevice.getDisplayDeviceInfoLocked();

            if (isDisplayAllowedToBeDefaultSecondaryLocked(nextDisplay)
                    && !nextDeviceInfo.address.equals(removedDeviceInfo.address)) {
                layout.createDefaultDisplayLocked(nextDeviceInfo.address, mIdProducer);
                found = true;
                break;
            }
        }

        if (!found) {
            // If no secondary display can be default, go back to the default layout and put
            // the device to sleep.
            mDeviceStateToLayoutMap.remove(mDeviceState.getIdentifier());
            mHandler.post(() -> mPowerManager.goToSleep(SystemClock.uptimeMillis(),
                    PowerManager.GO_TO_SLEEP_REASON_DISPLAY_GROUP_REMOVED, /* flags= */ 0));
        }
        return true;
    }

    /**
     * Find a new default display if the current one is being removed.
     * @param removedDisplayDevice The display device being removed
     * @return True if the current layout has been modified and needs to be re-applied.
     */
    private boolean findNewDefaultDisplayIfNeededLocked(DisplayDevice removedDisplayDevice) {
        final Layout layout = mDeviceStateToLayoutMap.get(STATE_DEFAULT);
        Layout.Display layoutDefaultDisplay = layout.getById(DEFAULT_DISPLAY);
        DisplayDeviceInfo removedDeviceInfo = removedDisplayDevice.getDisplayDeviceInfoLocked();

        if (layoutDefaultDisplay == null || !layoutDefaultDisplay.getAddress().equals(
                removedDeviceInfo.address)) {
            return false;
        }
        layout.removeDisplayLocked(DEFAULT_DISPLAY);

        // Need to find another local display and make it default
        for (int i = 0; i < mLogicalDisplays.size(); i++) {
            LogicalDisplay nextDisplay = mLogicalDisplays.valueAt(i);
            DisplayDevice nextDevice = nextDisplay.getPrimaryDisplayDeviceLocked();
            if (nextDevice == null) {
                continue;
            }
            DisplayDeviceInfo nextDeviceInfo = nextDevice.getDisplayDeviceInfoLocked();

            if ((nextDeviceInfo.flags & DisplayDeviceInfo.FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY)
                    != 0 && !nextDeviceInfo.address.equals(removedDeviceInfo.address)) {
                layout.createDefaultDisplayLocked(nextDeviceInfo.address, mIdProducer);
                return true;
            }
        }
        return false;
    }

    public interface Listener {
        void onLogicalDisplayEventLocked(LogicalDisplay display, int eventMask);
        void onDisplaysChangedLocked();
        void onDisplayGroupEventLocked(int groupId, int event);
        void onTraversalRequested();
    }

    private class LogicalDisplayMapperHandler extends Handler {
        LogicalDisplayMapperHandler(Looper looper) {
            super(looper, null, true /*async*/);
        }

        @Override
        public void handleMessage(Message msg) {
            switch (msg.what) {
                case MSG_TRANSITION_TO_PENDING_DEVICE_STATE:
                    synchronized (mSyncRoot) {
                        finishStateTransitionLocked(true /*force*/);
                    }
                    break;
            }
        }
    }

    /**
     * Listens for display and display group events and forwards them to the {@link Listener},
     * handling any state changes that are relevant to the mapper, such as removing displays or
     * display groups.
     */
    private class EventListener implements LogicalDisplayEventController.Listener {
        @Override
        public void onDisplaysChangedLocked() {
            mListener.onDisplaysChangedLocked();
        }

        @Override
        public void onLogicalDisplayEventLocked(int displayId, int eventMask) {
            final LogicalDisplay display = getDisplayLocked(displayId);
            if (DEBUG) {
                final DisplayDevice device = display.getPrimaryDisplayDeviceLocked();
                final String uniqueId = device == null ? "null" : device.getUniqueId();
                Slog.d(TAG, "Sending " + LogicalDisplayEvent.toString(eventMask)
                        + " for display=" + displayId + " with device=" + uniqueId);
            }
            if ((eventMask & LOGICAL_DISPLAY_EVENT_DISCONNECTED) != 0) {
                mLogicalDisplays.delete(displayId);
                if (displayId != Display.DEFAULT_DISPLAY) {
                    mDisplayInfoCache.remove(displayId);
                }
            }
            mListener.onLogicalDisplayEventLocked(display, eventMask);
        }

        @Override
        public void onDisplayGroupEventLocked(int groupId, int event) {
            // We wait until we sent the EVENT_REMOVED event before actually removing the group.
            mListener.onDisplayGroupEventLocked(groupId, event);
            if (event == DISPLAY_GROUP_EVENT_REMOVED) {
                mDisplayGroups.delete(groupId);
                // Remove possible reference to the removed group.
                int deviceIndex = mDeviceDisplayGroupIds.indexOfValue(groupId);
                if (deviceIndex >= 0) {
                    mDeviceDisplayGroupIds.removeAt(deviceIndex);
                }
            }
        }
    }
}
