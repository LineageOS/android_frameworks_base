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

package com.android.server.accessibility;

import static android.accessibilityservice.AccessibilityService.SHOW_MODE_AUTO;
import static android.accessibilityservice.AccessibilityService.SHOW_MODE_HARD_KEYBOARD_ORIGINAL_VALUE;
import static android.accessibilityservice.AccessibilityService.SHOW_MODE_HARD_KEYBOARD_OVERRIDDEN;
import static android.accessibilityservice.AccessibilityService.SHOW_MODE_HIDDEN;
import static android.accessibilityservice.AccessibilityService.SHOW_MODE_IGNORE_HARD_KEYBOARD;
import static android.accessibilityservice.AccessibilityService.SHOW_MODE_MASK;
import static android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN;
import static android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_NONE;
import static android.view.Display.DEFAULT_DISPLAY;

import static com.android.internal.accessibility.AccessibilityShortcutController.MAGNIFICATION_CONTROLLER_NAME;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.GESTURE;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.HARDWARE;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.KEY_GESTURE;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.QUICK_ACCESS;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.QUICK_SETTINGS;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.SOFTWARE;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.TOP_ROW_KEY;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.TRIPLETAP;

import android.accessibilityservice.AccessibilityService.SoftKeyboardShowMode;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.AccessibilityShortcutInfo;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Binder;
import android.os.RemoteCallbackList;
import android.provider.Settings;
import android.provider.Settings.Secure.AccessibilityMagnificationCursorFollowingMode;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseIntArray;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.IAccessibilityManagerClient;

import com.android.internal.R;
import com.android.internal.accessibility.AccessibilityShortcutController;
import com.android.internal.accessibility.common.ShortcutConstants;
import com.android.internal.accessibility.util.ShortcutUtils;
import com.android.internal.annotations.VisibleForTesting;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Class that hold states and settings per user and share between
 * {@link AccessibilityManagerService} and {@link AccessibilityServiceConnection}.
 */
@VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
public class AccessibilityUserState {
    private static final String LOG_TAG = AccessibilityUserState.class.getSimpleName();

    final int mUserId;
    final UiAutomationManager mUiAutomationManager;

    // Non-transient state.

    final RemoteCallbackList<IAccessibilityManagerClient> mUserClients = new RemoteCallbackList<>();

    // Transient state.

    final ArrayList<AccessibilityServiceConnection> mBoundServices = new ArrayList<>();

    final Map<ComponentName, AccessibilityServiceConnection> mComponentNameToServiceMap =
            new HashMap<>();

    final Map<ComponentName, AccessibilityServiceInfo> mInstalledServicesMap = new HashMap<>();
    final List<AccessibilityShortcutInfo> mInstalledShortcuts = new ArrayList<>();

    final Set<ComponentName> mBindingServices = new HashSet<>();

    final Set<ComponentName> mCrashedServices = new HashSet<>();

    final Set<ComponentName> mEnabledServices = new HashSet<>();

    // All service connections currently bound or binding, including crashed ones.
    private final Set<AccessibilityServiceConnection> mServiceConnections = new HashSet<>();

    private Set<String> mPermittedAccessibilityServices = null;

    final Set<ComponentName> mTouchExplorationGrantedServices = new HashSet<>();

    private final HashMap<Integer, ArraySet<String>> mShortcutTargets = new HashMap<>();

    /**
     * The QuickSettings tiles in the QS Panel. This can be different from the QS targets in
     * {@link #mShortcutTargets} in that {@link #mA11yTilesInQsPanel} stores the
     * TileService's or the a11y framework tile component names (e.g.
     * {@link AccessibilityShortcutController#COLOR_INVERSION_TILE_COMPONENT_NAME}) instead of the
     * A11y Feature's component names.
     * <p/>
     * In addition, {@link #mA11yTilesInQsPanel} stores what's on the QS Panel, whereas
     * {@link #mShortcutTargets} stores the targets that configured qs as their shortcut and
     * also grant full device control permission.
     */
    private final ArraySet<ComponentName> mA11yTilesInQsPanel = new ArraySet<>();

    private final ServiceInfoChangeListener mServiceInfoChangeListener;

    private ComponentName mServiceChangingSoftKeyboardMode;

    private String mTargetAssignedToAccessibilityButton;

    private boolean mBindInstantServiceAllowed;
    private boolean mIsAudioDescriptionByDefaultRequested;
    private boolean mIsAutoclickEnabled;
    private boolean mIsMagnificationSingleFingerTripleTapEnabled;
    private boolean mIsFilterKeyEventsEnabled;
    private boolean mIsPerformGesturesEnabled;
    private boolean mAccessibilityFocusOnlyInActiveWindow;
    private boolean mIsTextHighContrastEnabled;
    private boolean mIsTouchExplorationEnabled;
    private boolean mServiceHandlesDoubleTap;
    private boolean mRequestMultiFingerGestures;
    private boolean mRequestTwoFingerPassthrough;
    private boolean mSendMotionEventsEnabled;
    private SparseArray<Boolean> mServiceDetectsGestures = new SparseArray<>(0);
    private int mUserInteractiveUiTimeout;
    private int mUserNonInteractiveUiTimeout;
    private int mNonInteractiveUiTimeout = 0;
    private int mInteractiveUiTimeout = 0;
    private int mLastSentClientState = -1;

    // The magnification modes on displays.
    private final SparseIntArray mMagnificationModes = new SparseIntArray();
    // The magnification capabilities used to know magnification mode could be switched.
    private int mMagnificationCapabilities = ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN;
    // The magnification cursor following mode.
    @AccessibilityMagnificationCursorFollowingMode
    private int mMagnificationCursorFollowingMode =
            Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CURSOR_FOLLOWING_MODE_CONTINUOUS;
    // Whether the following typing focus feature for magnification is enabled.
    private boolean mMagnificationFollowTypingEnabled = true;
    // Whether the following keyboard focus feature for magnification is enabled.
    private boolean mMagnificationFollowKeyboardEnabled = true;
    // Whether the always on magnification feature is enabled.
    private boolean mAlwaysOnMagnificationEnabled = false;
    // Whether to show the magnification floating panel button.
    private boolean mMagnificationPanelButtonEnabled = true;

    /** The stroke width of the focus rectangle in pixels */
    private int mFocusStrokeWidth;
    /** The color of the focus rectangle */
    private int mFocusColor;
    // The default value of the focus stroke width.
    private final int mFocusStrokeWidthDefaultValue;
    // The default value of the focus color.
    private final int mFocusColorDefaultValue;
    /** Whether mouse keys feature is enabled. */
    private boolean mMouseKeysEnabled = false;
    /** Whether gamepad mouse feature is enabled. */
    private boolean mGamepadMouseEnabled = false;
    private final Map<ComponentName, ComponentName> mA11yServiceToTileService = new ArrayMap<>();
    private final Map<ComponentName, ComponentName> mA11yActivityToTileService = new ArrayMap<>();

    private Context mContext;
    private final boolean mWindowMagnificationSupported;

    @SoftKeyboardShowMode
    private int mSoftKeyboardShowMode = SHOW_MODE_AUTO;

    boolean isValidMagnificationModeLocked(int displayId) {
        final int mode = getMagnificationModeLocked(displayId);
        if (!mWindowMagnificationSupported
                && mode == Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW) {
            return false;
        }
        return (mMagnificationCapabilities & mode) != 0;
    }

    interface ServiceInfoChangeListener {
        void onServiceInfoChangedLocked(AccessibilityUserState userState);
    }

    AccessibilityUserState(int userId, @NonNull Context context,
            @NonNull ServiceInfoChangeListener serviceInfoChangeListener,
            @NonNull Object lock) {
        mUserId = userId;
        mContext = context;
        mWindowMagnificationSupported = mContext.getPackageManager().hasSystemFeature(
                PackageManager.FEATURE_WINDOW_MAGNIFICATION);
        mServiceInfoChangeListener = serviceInfoChangeListener;
        mUiAutomationManager = new UiAutomationManager(lock, mUserId);
        mFocusStrokeWidthDefaultValue = mContext.getResources().getDimensionPixelSize(
                R.dimen.accessibility_focus_highlight_stroke_width);
        mFocusColorDefaultValue = mContext.getResources().getColor(
                R.color.accessibility_focus_highlight_color);
        mFocusStrokeWidth = mFocusStrokeWidthDefaultValue;
        mFocusColor = mFocusColorDefaultValue;

        mShortcutTargets.put(HARDWARE, new ArraySet<>());
        mShortcutTargets.put(SOFTWARE, new ArraySet<>());
        mShortcutTargets.put(GESTURE, new ArraySet<>());
        mShortcutTargets.put(QUICK_SETTINGS, new ArraySet<>());
        mShortcutTargets.put(KEY_GESTURE, new ArraySet<>());
        mShortcutTargets.put(TOP_ROW_KEY, new ArraySet<>());
        mShortcutTargets.put(QUICK_ACCESS, new ArraySet<>());
    }

    boolean isHandlingAccessibilityEventsLocked() {
        return !mBoundServices.isEmpty() || !mBindingServices.isEmpty();
    }

    UiAutomationManager getUiAutomationManager() {
        return mUiAutomationManager;
    }

    void onSwitchToAnotherUserLocked() {
        // Unbind all services.
        unbindAllServicesLocked();

        // Clear service management state.
        mBoundServices.clear();
        mBindingServices.clear();
        mCrashedServices.clear();

        // Clear event management state.
        mLastSentClientState = -1;

        // clear UI timeout
        mNonInteractiveUiTimeout = 0;
        mInteractiveUiTimeout = 0;

        // Clear state persisted in settings.
        mEnabledServices.clear();
        mTouchExplorationGrantedServices.clear();
        mShortcutTargets.forEach((type, targets) -> targets.clear());
        mA11yTilesInQsPanel.clear();
        mTargetAssignedToAccessibilityButton = null;
        mIsTouchExplorationEnabled = false;
        mServiceHandlesDoubleTap = false;
        mRequestMultiFingerGestures = false;
        mRequestTwoFingerPassthrough = false;
        mSendMotionEventsEnabled = false;
        mIsMagnificationSingleFingerTripleTapEnabled = false;
        mIsAutoclickEnabled = false;
        mUserNonInteractiveUiTimeout = 0;
        mUserInteractiveUiTimeout = 0;
        mMagnificationModes.clear();
        mFocusStrokeWidth = mFocusStrokeWidthDefaultValue;
        mFocusColor = mFocusColorDefaultValue;
        mMagnificationCursorFollowingMode =
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CURSOR_FOLLOWING_MODE_CONTINUOUS;
        mMagnificationFollowTypingEnabled = true;
        mMagnificationFollowKeyboardEnabled = true;
        mAlwaysOnMagnificationEnabled = false;
    }

    void addServiceLocked(AccessibilityServiceConnection serviceConnection) {
        if (!mBoundServices.contains(serviceConnection)) {
            mBoundServices.add(serviceConnection);
            mComponentNameToServiceMap.put(serviceConnection.getComponentName(), serviceConnection);
            mServiceInfoChangeListener.onServiceInfoChangedLocked(this);
        }
    }

    /**
     * Removes a service.
     * There are three states to a service here: off, bound, and binding.
     * This stops tracking the service as bound.
     *
     * @param serviceConnection The service.
     */
    void removeServiceLocked(AccessibilityServiceConnection serviceConnection) {
        mBoundServices.remove(serviceConnection);
        serviceConnection.onRemoved();
        if ((mServiceChangingSoftKeyboardMode != null)
                && (mServiceChangingSoftKeyboardMode.equals(
                serviceConnection.getServiceInfo().getComponentName()))) {
            setSoftKeyboardModeLocked(SHOW_MODE_AUTO, null);
        }
        // It may be possible to bind a service twice, which confuses the map. Rebuild the map
        // to make sure we can still reach a service
        mComponentNameToServiceMap.clear();
        for (int i = 0; i < mBoundServices.size(); i++) {
            AccessibilityServiceConnection boundClient = mBoundServices.get(i);
            mComponentNameToServiceMap.put(boundClient.getComponentName(), boundClient);
        }
        mServiceInfoChangeListener.onServiceInfoChangedLocked(this);
    }

    void addServiceConnectionLocked(AccessibilityServiceConnection connection) {
        mServiceConnections.add(connection);
    }

    void removeServiceConnectionLocked(AccessibilityServiceConnection connection) {
        mServiceConnections.remove(connection);
    }

    /**
     * Make sure a services disconnected but still 'on' state is reflected in AccessibilityUserState
     * There are four states to a service here: off, bound, and binding, and crashed.
     * This drops a service from a bound state, to the crashed state.
     * The crashed state describes the situation where a service used to be bound, but no longer is
     * despite still being enabled.
     *
     * @param serviceConnection The service.
     */
    void serviceDisconnectedLocked(AccessibilityServiceConnection serviceConnection) {
        removeServiceLocked(serviceConnection);
        mCrashedServices.add(serviceConnection.getComponentName());
    }

    /**
     * Set the soft keyboard mode. This mode is a bit odd, as it spans multiple settings.
     * The ACCESSIBILITY_SOFT_KEYBOARD_MODE setting can be checked by the rest of the system
     * to see if it should suppress showing the IME. The SHOW_IME_WITH_HARD_KEYBOARD setting
     * setting can be changed by the user, and prevents the system from suppressing the soft
     * keyboard when the hard keyboard is connected. The hard keyboard setting needs to defer
     * to the user's preference, if they have supplied one.
     *
     * @param newMode The new mode
     * @param requester The service requesting the change, so we can undo it when the
     *                  service stops. Set to null if something other than a service is forcing
     *                  the change.
     *
     * @return Whether or not the soft keyboard mode equals the new mode after the call
     */
    boolean setSoftKeyboardModeLocked(@SoftKeyboardShowMode int newMode,
            @Nullable ComponentName requester) {
        if ((newMode != SHOW_MODE_AUTO)
                && (newMode != SHOW_MODE_HIDDEN)
                && (newMode != SHOW_MODE_IGNORE_HARD_KEYBOARD)) {
            Slog.w(LOG_TAG, "Invalid soft keyboard mode");
            return false;
        }
        if (mSoftKeyboardShowMode == newMode) {
            return true;
        }

        if (newMode == SHOW_MODE_IGNORE_HARD_KEYBOARD) {
            if (hasUserOverriddenHardKeyboardSetting()) {
                // The user has specified a default for this setting
                return false;
            }
            // Save the original value. But don't do this if the value in settings is already
            // the new mode. That happens when we start up after a reboot, and we don't want
            // to overwrite the value we had from when we first started controlling the setting.
            if (getSoftKeyboardValueFromSettings() != SHOW_MODE_IGNORE_HARD_KEYBOARD) {
                setOriginalHardKeyboardValue(getSecureIntForUser(
                        Settings.Secure.SHOW_IME_WITH_HARD_KEYBOARD, 0, mUserId) != 0);
            }
            putSecureIntForUser(Settings.Secure.SHOW_IME_WITH_HARD_KEYBOARD, 1, mUserId);
        } else if (mSoftKeyboardShowMode == SHOW_MODE_IGNORE_HARD_KEYBOARD) {
            putSecureIntForUser(Settings.Secure.SHOW_IME_WITH_HARD_KEYBOARD,
                    getOriginalHardKeyboardValue() ? 1 : 0, mUserId);
        }

        saveSoftKeyboardValueToSettings(newMode);
        mSoftKeyboardShowMode = newMode;
        mServiceChangingSoftKeyboardMode = requester;
        for (int i = mBoundServices.size() - 1; i >= 0; i--) {
            final AccessibilityServiceConnection service = mBoundServices.get(i);
            service.notifySoftKeyboardShowModeChangedLocked(mSoftKeyboardShowMode);
        }
        return true;
    }

    @SoftKeyboardShowMode
    int getSoftKeyboardShowModeLocked() {
        return mSoftKeyboardShowMode;
    }

    /**
     * If the settings are inconsistent with the internal state, make the internal state
     * match the settings.
     */
    void reconcileSoftKeyboardModeWithSettingsLocked() {
        final boolean showWithHardKeyboardSettings =
                getSecureIntForUser(Settings.Secure.SHOW_IME_WITH_HARD_KEYBOARD, 0, mUserId) != 0;
        if (mSoftKeyboardShowMode == SHOW_MODE_IGNORE_HARD_KEYBOARD) {
            if (!showWithHardKeyboardSettings) {
                // The user has overridden the setting. Respect that and prevent further changes
                // to this behavior.
                setSoftKeyboardModeLocked(SHOW_MODE_AUTO, null);
                setUserOverridesHardKeyboardSetting();
            }
        }

        // If the setting and the internal state are out of sync, set both to default
        if (getSoftKeyboardValueFromSettings() != mSoftKeyboardShowMode) {
            Slog.e(LOG_TAG, "Show IME setting inconsistent with internal state. Overwriting");
            setSoftKeyboardModeLocked(SHOW_MODE_AUTO, null);
            putSecureIntForUser(Settings.Secure.ACCESSIBILITY_SOFT_KEYBOARD_MODE,
                    SHOW_MODE_AUTO, mUserId);
        }
    }

    boolean getBindInstantServiceAllowedLocked() {
        return mBindInstantServiceAllowed;
    }

    /* Need to have a permission check on callee */
    void setBindInstantServiceAllowedLocked(boolean allowed) {
        mBindInstantServiceAllowed = allowed;
    }

    /**
     * Returns binding service list.
     */
    Set<ComponentName> getBindingServicesLocked() {
        return mBindingServices;
    }

    /**
     * Returns crashed service list.
     */
    Set<ComponentName> getCrashedServicesLocked() {
        return mCrashedServices;
    }

    /**
     * Returns enabled service list.
     */
    Set<ComponentName> getEnabledServicesLocked() {
        return mEnabledServices;
    }

    /**
     * Remove the service from the crashed and binding service lists if the user disabled it.
     */
    void removeDisabledServicesFromTemporaryStatesLocked() {
        for (AccessibilityServiceInfo installedService : getInstalledServices()) {
            final ComponentName componentName = ComponentName.unflattenFromString(
                    installedService.getId());

            if (!mEnabledServices.contains(componentName)) {
                // Remove from mCrashedServices, since users may toggle the on/off switch to retry.
                mCrashedServices.remove(componentName);
                // Remove from mBindingServices, since services can get stuck in the binding state
                // if binding starts but never finishes. If the service later attempts to finish
                // binding but it is not in the enabled list then it will exit before initializing;
                // see AccessibilityServiceConnection#initializeService().
                mBindingServices.remove(componentName);
            }
        }
    }

    List<AccessibilityServiceConnection> getBoundServicesLocked() {
        return mBoundServices;
    }

    int getClientStateLocked(boolean uiAutomationCanIntrospect,
            int traceClientState) {
        int clientState = 0;
        final boolean a11yEnabled = uiAutomationCanIntrospect
                || isHandlingAccessibilityEventsLocked();
        if (a11yEnabled) {
            clientState |= AccessibilityManager.STATE_FLAG_ACCESSIBILITY_ENABLED;
        }
        // Touch exploration relies on enabled accessibility.
        if (a11yEnabled && mIsTouchExplorationEnabled) {
            clientState |= AccessibilityManager.STATE_FLAG_TOUCH_EXPLORATION_ENABLED;
            clientState |= AccessibilityManager.STATE_FLAG_DISPATCH_DOUBLE_TAP;
            clientState |= AccessibilityManager.STATE_FLAG_REQUEST_MULTI_FINGER_GESTURES;
        }
        if (mIsTextHighContrastEnabled) {
            clientState |= AccessibilityManager.STATE_FLAG_HIGH_TEXT_CONTRAST_ENABLED;
        }
        if (mIsAudioDescriptionByDefaultRequested) {
            clientState |=
                    AccessibilityManager.STATE_FLAG_AUDIO_DESCRIPTION_BY_DEFAULT_ENABLED;
        }

        clientState |= traceClientState;

        return clientState;
    }

    private void setUserOverridesHardKeyboardSetting() {
        final int softKeyboardSetting = getSecureIntForUser(
                Settings.Secure.ACCESSIBILITY_SOFT_KEYBOARD_MODE, SHOW_MODE_AUTO, mUserId);
        putSecureIntForUser(Settings.Secure.ACCESSIBILITY_SOFT_KEYBOARD_MODE,
                softKeyboardSetting | SHOW_MODE_HARD_KEYBOARD_OVERRIDDEN,
                mUserId);
    }

    private boolean hasUserOverriddenHardKeyboardSetting() {
        final int softKeyboardSetting = getSecureIntForUser(
                Settings.Secure.ACCESSIBILITY_SOFT_KEYBOARD_MODE, SHOW_MODE_AUTO, mUserId);
        return (softKeyboardSetting & SHOW_MODE_HARD_KEYBOARD_OVERRIDDEN)
                != 0;
    }

    private void setOriginalHardKeyboardValue(boolean originalHardKeyboardValue) {
        final int oldSoftKeyboardSetting = getSecureIntForUser(
                Settings.Secure.ACCESSIBILITY_SOFT_KEYBOARD_MODE, SHOW_MODE_AUTO, mUserId);
        final int newSoftKeyboardSetting = oldSoftKeyboardSetting
                & (~SHOW_MODE_HARD_KEYBOARD_ORIGINAL_VALUE)
                | ((originalHardKeyboardValue) ? SHOW_MODE_HARD_KEYBOARD_ORIGINAL_VALUE : 0);
        putSecureIntForUser(Settings.Secure.ACCESSIBILITY_SOFT_KEYBOARD_MODE,
                newSoftKeyboardSetting, mUserId);
    }

    private void saveSoftKeyboardValueToSettings(int softKeyboardShowMode) {
        final int oldSoftKeyboardSetting = getSecureIntForUser(
                Settings.Secure.ACCESSIBILITY_SOFT_KEYBOARD_MODE, SHOW_MODE_AUTO, mUserId);
        final int newSoftKeyboardSetting = oldSoftKeyboardSetting & (~SHOW_MODE_MASK)
                | softKeyboardShowMode;
        putSecureIntForUser(Settings.Secure.ACCESSIBILITY_SOFT_KEYBOARD_MODE,
                newSoftKeyboardSetting, mUserId);
    }

    private int getSoftKeyboardValueFromSettings() {
        return getSecureIntForUser(
                Settings.Secure.ACCESSIBILITY_SOFT_KEYBOARD_MODE, SHOW_MODE_AUTO, mUserId)
                & SHOW_MODE_MASK;
    }

    private boolean getOriginalHardKeyboardValue() {
        return (getSecureIntForUser(
                Settings.Secure.ACCESSIBILITY_SOFT_KEYBOARD_MODE, SHOW_MODE_AUTO, mUserId)
                & SHOW_MODE_HARD_KEYBOARD_ORIGINAL_VALUE) != 0;
    }

    Set<AccessibilityServiceConnection> getServiceConnections() {
        return mServiceConnections;
    }

    private void unbindAllServicesLocked() {
        // Copy the set because unbindLocked() removes the connection from the set.
        final Set<AccessibilityServiceConnection> connections = new HashSet<>(mServiceConnections);
        for (AccessibilityServiceConnection connection : connections) {
            connection.unbindLocked();
        }
    }

    private int getSecureIntForUser(String key, int def, int userId) {
        return Settings.Secure.getIntForUser(mContext.getContentResolver(), key, def, userId);
    }

    private void putSecureIntForUser(String key, int value, int userId) {
        final long identity = Binder.clearCallingIdentity();
        try {
            Settings.Secure.putIntForUser(mContext.getContentResolver(), key, value, userId);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    private void dumpShortcutTargets(
            PrintWriter pw, @UserShortcutType int shortcutType, String name) {
        pw.append("     ").append(name).append(":{");
        ArraySet<String> targets = getShortcutTargetsLocked(shortcutType);
        int size = targets.size();
        for (int i = 0; i < size; i++) {
            if (i > 0) {
                pw.append(", ");
            }
            pw.append(targets.valueAt(i));
        }
        pw.println("}");
    }

    void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        pw.append("User state[");
        pw.println();
        pw.append("     attributes:{id=").append(String.valueOf(mUserId));
        pw.append(", touchExplorationEnabled=").append(String.valueOf(mIsTouchExplorationEnabled));
        pw.append(", serviceHandlesDoubleTap=")
                .append(String.valueOf(mServiceHandlesDoubleTap));
        pw.append(", requestMultiFingerGestures=")
                .append(String.valueOf(mRequestMultiFingerGestures));
        pw.append(", requestTwoFingerPassthrough=")
                .append(String.valueOf(mRequestTwoFingerPassthrough));
        pw.append(", sendMotionEventsEnabled").append(String.valueOf(mSendMotionEventsEnabled));
        pw.append(", displayMagnificationEnabled=").append(String.valueOf(
                mIsMagnificationSingleFingerTripleTapEnabled));
        pw.append(", autoclickEnabled=").append(String.valueOf(mIsAutoclickEnabled));
        pw.append(", nonInteractiveUiTimeout=").append(String.valueOf(mNonInteractiveUiTimeout));
        pw.append(", interactiveUiTimeout=").append(String.valueOf(mInteractiveUiTimeout));
        pw.append(", installedServiceCount=").append(String.valueOf(getInstalledServices().size()));
        pw.append(", magnificationModes=").append(String.valueOf(mMagnificationModes));
        pw.append(", magnificationCapabilities=")
                .append(String.valueOf(mMagnificationCapabilities));
        pw.append(", audioDescriptionByDefaultEnabled=")
                .append(String.valueOf(mIsAudioDescriptionByDefaultRequested));
        pw.append(", magnificationCursorFollowingMode=").append(
                String.valueOf(mMagnificationCursorFollowingMode));
        pw.append(", magnificationFollowTypingEnabled=")
                .append(String.valueOf(mMagnificationFollowTypingEnabled));
        pw.append(", magnificationFollowKeyboardEnabled=")
                .append(String.valueOf(mMagnificationFollowKeyboardEnabled));
        pw.append(", alwaysOnMagnificationEnabled=")
                .append(String.valueOf(mAlwaysOnMagnificationEnabled));
        pw.append(", magnificationPanelButtonEnabled=")
                .append(String.valueOf(mMagnificationPanelButtonEnabled));
        pw.append(", textHighContrastEnabled=")
                .append(String.valueOf(mIsTextHighContrastEnabled));
        pw.append(", mouseKeysEnabled=")
                .append(String.valueOf(mMouseKeysEnabled));
        pw.append(", gamepadMouseEnabled=")
                .append(String.valueOf(mGamepadMouseEnabled));
        pw.append(", permittedAccessibilityServices=")
                .append(String.valueOf(mPermittedAccessibilityServices));
        pw.append("}");
        pw.println();
        pw.append("     button mode: ");
        pw.append(String.valueOf(ShortcutUtils.getButtonMode(mContext, mUserId)));
        pw.println();
        dumpShortcutTargets(pw, HARDWARE, "shortcut key");
        dumpShortcutTargets(pw, SOFTWARE, "button");
        pw.append("     button target:{").append(mTargetAssignedToAccessibilityButton);
        pw.println("}");
        dumpShortcutTargets(pw, GESTURE, "gesture");
        dumpShortcutTargets(pw, QUICK_SETTINGS, "qs shortcut targets");
        pw.append("     a11y tiles in QS panel:").append(mA11yTilesInQsPanel.toString());
        pw.println();
        dumpShortcutTargets(pw, TOP_ROW_KEY, "top row key");
        dumpShortcutTargets(pw, QUICK_ACCESS, "quick access dialog");
        dumpShortcutTargets(pw, KEY_GESTURE, "keyboard shortcuts targets");
        pw.append("     Installed services:{");
        if (!mInstalledServicesMap.isEmpty()) {
            pw.println();
            List<AccessibilityServiceInfo> services =
                    new ArrayList<>(mInstalledServicesMap.values());
            // Sort services by ComponentName for consistent output order
            Collections.sort(
                    services,
                    Comparator.comparing(
                            info -> info.getComponentName().flattenToString()));

            int index = 0;
            for (AccessibilityServiceInfo info : services) {
                pw.append("      ").append(String.valueOf(index++)).append(" : ")
                        .append(info.getComponentName().toShortString());
                if (info.isAccessibilityTool()) {
                    pw.append(" (A11yTool)");
                }
                pw.println();
            }
            pw.append("     ");
        }
        pw.println("}");
        pw.append("     Bound services:{");
        final int serviceCount = mBoundServices.size();
        for (int j = 0; j < serviceCount; j++) {
            if (j > 0) {
                pw.append(", ");
                pw.println();
                pw.append("                     ");
            }
            AccessibilityServiceConnection service = mBoundServices.get(j);
            service.dump(fd, pw, args);
        }
        pw.println("}");
        pw.append("     Enabled services:{");
        Iterator<ComponentName> it = mEnabledServices.iterator();
        if (it.hasNext()) {
            ComponentName componentName = it.next();
            pw.append(componentName.toShortString());
            while (it.hasNext()) {
                componentName = it.next();
                pw.append(", ");
                pw.append(componentName.toShortString());
            }
        }
        pw.println("}");
        pw.append("     Binding services:{");
        it = mBindingServices.iterator();
        if (it.hasNext()) {
            ComponentName componentName = it.next();
            pw.append(componentName.toShortString());
            while (it.hasNext()) {
                componentName = it.next();
                pw.append(", ");
                pw.append(componentName.toShortString());
            }
        }
        pw.println("}");
        pw.append("     Crashed services:{");
        it = mCrashedServices.iterator();
        if (it.hasNext()) {
            ComponentName componentName = it.next();
            pw.append(componentName.toShortString());
            while (it.hasNext()) {
                componentName = it.next();
                pw.append(", ");
                pw.append(componentName.toShortString());
            }
        }
        pw.println("}");
        pw.println("     Client list info:{");
        mUserClients.dump(pw, "          Client list ");
        pw.println("          Registered clients:{");
        for (int i = 0; i < mUserClients.getRegisteredCallbackCount(); i++) {
            AccessibilityManagerService.Client client = (AccessibilityManagerService.Client)
                    mUserClients.getRegisteredCallbackCookie(i);
            pw.append(Arrays.toString(client.mPackageNames));
        }
        if (mUiAutomationManager.isUiAutomationRunningLocked()) {
            mUiAutomationManager.dumpUiAutomationService(fd, pw, args);
        }
        pw.println("}]");
    }

    public Collection<AccessibilityServiceInfo> getInstalledServices() {
        return Collections.unmodifiableCollection(mInstalledServicesMap.values());
    }

    public boolean isAutoclickEnabledLocked() {
        return mIsAutoclickEnabled;
    }

    public void setAutoclickEnabledLocked(boolean enabled) {
        mIsAutoclickEnabled = enabled;
    }

    public boolean isMagnificationSingleFingerTripleTapEnabledLocked() {
        return mIsMagnificationSingleFingerTripleTapEnabled;
    }

    public void setMagnificationSingleFingerTripleTapEnabledLocked(boolean enabled) {
        mIsMagnificationSingleFingerTripleTapEnabled = enabled;
    }

    public boolean isFilterKeyEventsEnabledLocked() {
        return mIsFilterKeyEventsEnabled;
    }

    public void setFilterKeyEventsEnabledLocked(boolean enabled) {
        mIsFilterKeyEventsEnabled = enabled;
    }

    public void setMouseKeysEnabled(boolean enabled) {
        mMouseKeysEnabled = enabled;
    }

    public boolean isMouseKeysEnabled() {
        return mMouseKeysEnabled;
    }

    public void setGamepadMouseEnabled(boolean enabled) {
        mGamepadMouseEnabled = enabled;
    }
    public boolean isGamepadMouseEnabled() {
        return mGamepadMouseEnabled;
    }

    public int getInteractiveUiTimeoutLocked() {
        return mInteractiveUiTimeout;
    }

    public void setInteractiveUiTimeoutLocked(int timeout) {
        mInteractiveUiTimeout = timeout;
    }

    public int getLastSentClientStateLocked() {
        return mLastSentClientState;
    }

    public void setLastSentClientStateLocked(int state) {
        mLastSentClientState = state;
    }

    /**
     * Returns true if a magnification shortcut of any type is enabled.
     */
    public boolean isShortcutMagnificationEnabledLocked() {
        for (int shortcutType : ShortcutConstants.USER_SHORTCUT_TYPES) {
            if (getShortcutTargetsLocked(shortcutType)
                    .contains(MAGNIFICATION_CONTROLLER_NAME)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Gets the magnification mode for the given display.
     * @return magnification mode
     *
     * @see Settings.Secure#ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN
     * @see Settings.Secure#ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW
     */
    public int getMagnificationModeLocked(int displayId) {
        int mode = mMagnificationModes.get(displayId, ACCESSIBILITY_MAGNIFICATION_MODE_NONE);
        if (mode == ACCESSIBILITY_MAGNIFICATION_MODE_NONE) {
            // If displayId doesn't have a mode, then get mode for DEFAULT_DISPLAY, OR if
            // DEFAULT_DISPLAY also has no mode, fall back directly to
            // ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN.
            mode =
                    mMagnificationModes.get(
                            DEFAULT_DISPLAY, ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN);
            setMagnificationModeLocked(displayId, mode);
        }
        return mode;
    }


    /**
     * Gets the magnification capabilities setting of current user.
     *
     * @return magnification capabilities
     *
     * @see Settings.Secure#ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN
     * @see Settings.Secure#ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW
     * @see Settings.Secure#ACCESSIBILITY_MAGNIFICATION_MODE_ALL
     */
    int getMagnificationCapabilitiesLocked() {
        return mMagnificationCapabilities;
    }

    /**
     * Sets the magnification capabilities from Settings value.
     *
     * @see Settings.Secure#ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN
     * @see Settings.Secure#ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW
     * @see Settings.Secure#ACCESSIBILITY_MAGNIFICATION_MODE_ALL
     */
    public void setMagnificationCapabilitiesLocked(int capabilities) {
        mMagnificationCapabilities = capabilities;
    }

    /**
     * Gets the magnification cursor following mode.
     * @return magnification cursor following mode
     *
     * @see Settings.Secure#ACCESSIBILITY_MAGNIFICATION_CURSOR_FOLLOWING_MODE_CONTINUOUS
     * @see Settings.Secure#ACCESSIBILITY_MAGNIFICATION_CURSOR_FOLLOWING_MODE_CENTER
     * @see Settings.Secure#ACCESSIBILITY_MAGNIFICATION_CURSOR_FOLLOWING_MODE_EDGE
     */
    @AccessibilityMagnificationCursorFollowingMode
    public int getMagnificationCursorFollowingMode() {
        return mMagnificationCursorFollowingMode;
    }

    /**
     * Sets the magnification cursor following mode.
     *
     * @param mode The magnification cursor following mode.
     */
    public void setMagnificationCursorFollowingMode(
            @AccessibilityMagnificationCursorFollowingMode int mode) {
        mMagnificationCursorFollowingMode = mode;
    }

    public void setMagnificationFollowTypingEnabled(boolean enabled) {
        mMagnificationFollowTypingEnabled = enabled;
    }

    public boolean isMagnificationFollowTypingEnabled() {
        return mMagnificationFollowTypingEnabled;
    }

    public void setMagnificationFollowKeyboardEnabled(boolean enabled) {
        mMagnificationFollowKeyboardEnabled = enabled;
    }

    public boolean isMagnificationFollowKeyboardEnabled() {
        return mMagnificationFollowKeyboardEnabled;
    }

    public void setAlwaysOnMagnificationEnabled(boolean enabled) {
        mAlwaysOnMagnificationEnabled = enabled;
    }

    public boolean isAlwaysOnMagnificationEnabled() {
        return mAlwaysOnMagnificationEnabled;
    }

    public void setMagnificationPanelButtonEnabled(boolean enabled) {
        mMagnificationPanelButtonEnabled = enabled;
    }

    public boolean isMagnificationPanelButtonEnabled() {
        return mMagnificationPanelButtonEnabled;
    }

    /**
     * Sets the magnification mode to the given display.
     *
     * @param displayId The display id.
     * @param mode The magnification mode.
     */
    public void setMagnificationModeLocked(int displayId, int mode) {
        mMagnificationModes.put(displayId, mode);
    }

    /**
     * Returns a set which contains the flattened component names and the system class names
     * assigned to the given shortcut. <strong>The set is a defensive copy.</strong>
     * To apply any changes to the set, use {@link #updateShortcutTargetsLocked(Set, int)}
     *
     * @param shortcutTypes The shortcut type or types (in bitmask format).
     * @return The array set of the strings
     */
    public ArraySet<String> getShortcutTargetsLocked(int shortcutTypes) {
        ArraySet<String> targets = new ArraySet<>();
        for (int shortcutType : ShortcutConstants.USER_SHORTCUT_TYPES) {
            if ((shortcutTypes & shortcutType) != shortcutType) {
                continue;
            }
            if (shortcutType == TRIPLETAP && isMagnificationSingleFingerTripleTapEnabledLocked()) {
                targets.add(MAGNIFICATION_CONTROLLER_NAME);
            } else if (mShortcutTargets.containsKey(shortcutType)) {
                targets.addAll(mShortcutTargets.get(shortcutType));
            }
        }
        return targets;
    }

    /**
     * Updates the corresponding shortcut targets with the provided set.
     * Tap shortcuts don't operate using sets of targets,
     * so trying to update {@code TRIPLETAP}
     * will instead throw an {@code IllegalArgumentException}
     * @param newTargets set of targets to replace the existing set.
     * @param shortcutType type to be replaced.
     * @return {@code true} if the set was changed, or {@code false} if the elements are the same.
     * @throws IllegalArgumentException if {@code TRIPLETAP} is used.
     */
    boolean updateShortcutTargetsLocked(
            Set<String> newTargets, @UserShortcutType int shortcutType) {
        if ((shortcutType & TRIPLETAP) != 0) {
            throw new IllegalArgumentException("Tap shortcuts cannot be updated with target sets.");
        }
        if (!mShortcutTargets.containsKey(shortcutType)) {
            mShortcutTargets.put(shortcutType, new ArraySet<>());
        }
        ArraySet<String> currentTargets = mShortcutTargets.get(shortcutType);
        Slog.v(LOG_TAG, "updateShortcutTargets: type:" + ShortcutUtils.convertToKey(shortcutType)
                + ", current:" + currentTargets + ", new:" + newTargets);
        if (newTargets.equals(currentTargets)) {
            return false;
        }
        currentTargets.clear();
        currentTargets.addAll(newTargets);
        return true;
    }

    /**
     * Sets the permitted accessibility services for this user according to
     * {@link android.app.admin.DevicePolicyManager}.
     *
     * <p>This set should be updated whenever installed packages or device policy changes.</p>
     *
     * @param permittedServices The set of permitted package names.
     */
    public void setPermittedAccessibilityServicesLocked(Set<String> permittedServices) {
        mPermittedAccessibilityServices = permittedServices;
    }

    /**
     * Whether or not the given shortcut target is installed in device.
     *
     * @param name The shortcut target name
     * @return true if the shortcut target is installed.
     */
    public boolean isShortcutTargetInstalledLocked(String name) {
        BuiltInCheckResult checkResult = checkIsBuiltInFeature(name);
        if (checkResult == BuiltInCheckResult.VALID) {
            return true;
        }
        if (checkResult == BuiltInCheckResult.INVALID) {
            return false;
        }
        final ComponentName componentName = ComponentName.unflattenFromString(name);

        if (getInstalledServiceInfoLocked(componentName) != null) {
            return true;
        }
        for (int i = 0; i < mInstalledShortcuts.size(); i++) {
            if (mInstalledShortcuts.get(i).getComponentName().equals(componentName)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks if a given accessibility service or feature component is permitted for this user.
     *
     * @param name   The flattened ComponentName string of the service or feature.
     * @return true if the service/feature is permitted, false otherwise.
     */
    public boolean isAccessibilityFeaturePermittedLocked(String name) {
        return isAccessibilityFeaturePermittedLocked(name, mPermittedAccessibilityServices);
    }

    /**
     * Returns whether the accessibility feature is permitted for this user.
     *
     * @param name The name of the accessibility feature.
     * @param permittedPackageNameSet The set of permitted package names.
     * @return true if the accessibility feature is permitted, false otherwise.
     */
    public boolean isAccessibilityFeaturePermittedLocked(String name,
            Set<String> permittedPackageNameSet) {
        BuiltInCheckResult checkResult = checkIsBuiltInFeature(name);
        if (checkResult == BuiltInCheckResult.VALID) {
            return true;
        }
        if (checkResult == BuiltInCheckResult.INVALID) {
            return false;
        }
        final ComponentName componentName = ComponentName.unflattenFromString(name);

        // a null return means all services are allowed
        // (no restrictions in place from the DPM side for installable services).
        if (permittedPackageNameSet == null || permittedPackageNameSet.contains(
                componentName.getPackageName())) {
            return true;
        }

        for (int i = 0; i < mInstalledShortcuts.size(); i++) {
            if (mInstalledShortcuts.get(i).getComponentName().equals(componentName)) {
                return true;
            }
        }
        return false;
    }

    private enum BuiltInCheckResult {
        VALID,
        INVALID,
        NOT_APPLICABLE // Not one of the built-ins checked
    }

    private BuiltInCheckResult checkIsBuiltInFeature(String name) {
        if (TextUtils.isEmpty(name)) {
            return BuiltInCheckResult.INVALID;
        }

        if (name.equals(AccessibilityShortcutController.MAGNIFICATION_CONTROLLER_NAME)) {
            return BuiltInCheckResult.VALID;
        }

        final ComponentName componentName = ComponentName.unflattenFromString(name);
        if (componentName == null) {
            return BuiltInCheckResult.INVALID;
        }
        if (AccessibilityShortcutController.getFrameworkShortcutFeaturesMap()
                .containsKey(componentName)) {
            if (getInstalledServiceInfoLocked(componentName) != null) {
                return BuiltInCheckResult.INVALID;
            }
            return BuiltInCheckResult.VALID;
        }

        return BuiltInCheckResult.NOT_APPLICABLE;
    }


    /**
     * Removes given shortcut target in the set.
     *
     * @param shortcutType The shortcut type.
     * @param target The component name of the shortcut target.
     * @return true if the shortcut target is removed.
     */
    public boolean removeShortcutTargetLocked(
            @UserShortcutType int shortcutType, ComponentName target) {
        if (shortcutType == TRIPLETAP) {
            throw new UnsupportedOperationException(
                    "removeShortcutTargetLocked does not support TRIPLETAP."
            );
        }

        // getting internal set lets us directly modify targets, as it's not a copy.
        Set<String> targets = mShortcutTargets.get(shortcutType);
        return targets.removeIf(name -> {
            ComponentName componentName;
            if (name == null
                    || (componentName = ComponentName.unflattenFromString(name)) == null) {
                return false;
            }
            return componentName.equals(target);
        });
    }

    /**
     * Returns installed accessibility service info by the given service component name.
     */
    public AccessibilityServiceInfo getInstalledServiceInfoLocked(ComponentName componentName) {
        return mInstalledServicesMap.getOrDefault(componentName, null);
    }

    /**
     * Returns accessibility service connection by the given service component name.
     */
    public AccessibilityServiceConnection getServiceConnectionLocked(ComponentName componentName) {
        return mComponentNameToServiceMap.get(componentName);
    }

    public int getNonInteractiveUiTimeoutLocked() {
        return mNonInteractiveUiTimeout;
    }

    public void setNonInteractiveUiTimeoutLocked(int timeout) {
        mNonInteractiveUiTimeout = timeout;
    }

    public boolean isPerformGesturesEnabledLocked() {
        return mIsPerformGesturesEnabled;
    }

    public void setPerformGesturesEnabledLocked(boolean enabled) {
        mIsPerformGesturesEnabled = enabled;
    }

    public boolean isAccessibilityFocusOnlyInActiveWindow() {
        return mAccessibilityFocusOnlyInActiveWindow;
    }

    public void setAccessibilityFocusOnlyInActiveWindow(boolean enabled) {
        mAccessibilityFocusOnlyInActiveWindow = enabled;
    }
    public ComponentName getServiceChangingSoftKeyboardModeLocked() {
        return mServiceChangingSoftKeyboardMode;
    }

    public void setServiceChangingSoftKeyboardModeLocked(
            ComponentName serviceChangingSoftKeyboardMode) {
        mServiceChangingSoftKeyboardMode = serviceChangingSoftKeyboardMode;
    }

    public boolean isTextHighContrastEnabledLocked() {
        return mIsTextHighContrastEnabled;
    }

    public void setTextHighContrastEnabledLocked(boolean enabled) {
        mIsTextHighContrastEnabled = enabled;
    }

    public boolean isAudioDescriptionByDefaultEnabledLocked() {
        return mIsAudioDescriptionByDefaultRequested;
    }

    public void setAudioDescriptionByDefaultEnabledLocked(boolean enabled) {
        mIsAudioDescriptionByDefaultRequested = enabled;
    }

    public boolean isTouchExplorationEnabledLocked() {
        return mIsTouchExplorationEnabled;
    }

    public void setTouchExplorationEnabledLocked(boolean enabled) {
        mIsTouchExplorationEnabled = enabled;
    }

    public boolean isServiceHandlesDoubleTapEnabledLocked() {
        return mServiceHandlesDoubleTap;
    }

    public void setServiceHandlesDoubleTapLocked(boolean enabled) {
        mServiceHandlesDoubleTap = enabled;
    }

    public boolean isMultiFingerGesturesEnabledLocked() {
        return mRequestMultiFingerGestures;
    }

    public void setMultiFingerGesturesLocked(boolean enabled) {
        mRequestMultiFingerGestures = enabled;
    }
    public boolean isTwoFingerPassthroughEnabledLocked() {
        return mRequestTwoFingerPassthrough;
    }

    public void setTwoFingerPassthroughLocked(boolean enabled) {
        mRequestTwoFingerPassthrough = enabled;
    }

    public boolean isSendMotionEventsEnabled() {
        return mSendMotionEventsEnabled;
    }

    public void setSendMotionEventsEnabled(boolean mode) {
        mSendMotionEventsEnabled = mode;
    }

    public int getUserInteractiveUiTimeoutLocked() {
        return mUserInteractiveUiTimeout;
    }

    public void setUserInteractiveUiTimeoutLocked(int timeout) {
        mUserInteractiveUiTimeout = timeout;
    }

    public int getUserNonInteractiveUiTimeoutLocked() {
        return mUserNonInteractiveUiTimeout;
    }

    public void setUserNonInteractiveUiTimeoutLocked(int timeout) {
        mUserNonInteractiveUiTimeout = timeout;
    }

    /**
     * Gets a shortcut target which is assigned to the accessibility button by the chooser
     * activity.
     *
     * @return The flattened component name or the system class name of the shortcut target.
     */
    public String getTargetAssignedToAccessibilityButton() {
        return mTargetAssignedToAccessibilityButton;
    }

    /**
     * Sets a shortcut target which is assigned to the accessibility button by the chooser
     * activity.
     *
     * @param target The flattened component name or the system class name of the shortcut target.
     */
    public void setTargetAssignedToAccessibilityButton(String target) {
        mTargetAssignedToAccessibilityButton = target;
    }

    /**
     * Whether or not the given target name is contained in the shortcut collection. Since the
     * component name string format could be short or long, this function un-flatten the component
     * name from the string in {@code shortcutTargets} and compared with the given target name.
     *
     * @param shortcutTargets The shortcut type.
     * @param targetName The target name.
     * @return {@code true} if the target is in the shortcut collection.
     */
    public static boolean doesShortcutTargetsStringContain(Collection<String> shortcutTargets,
            String targetName) {
        if (shortcutTargets == null || targetName == null) {
            return false;
        }
        // Some system features, such as magnification, don't have component name. Using string
        // compare first.
        if (shortcutTargets.contains(targetName)) {
            return true;
        }
        final ComponentName targetComponentName = ComponentName.unflattenFromString(targetName);
        if (targetComponentName == null) {
            return false;
        }
        for (String stringName : shortcutTargets) {
            if (!TextUtils.isEmpty(stringName)
                    && targetComponentName.equals(ComponentName.unflattenFromString(stringName))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Gets the stroke width of the focus rectangle.
     * @return The stroke width.
     */
    public int getFocusStrokeWidthLocked() {
        return mFocusStrokeWidth;
    }

    /**
     * Gets the color of the focus rectangle.
     * @return The color.
     */
    public int getFocusColorLocked() {
        return mFocusColor;
    }

    /**
     * Sets the stroke width and color of the focus rectangle.
     *
     * @param strokeWidth The strokeWidth of the focus rectangle.
     * @param color The color of the focus rectangle.
     */
    public void setFocusAppearanceLocked(int strokeWidth, int color) {
        mFocusStrokeWidth = strokeWidth;
        mFocusColor = color;
    }

    public void setServiceDetectsGesturesEnabled(int displayId, boolean mode) {
        mServiceDetectsGestures.put(displayId, mode);
    }

    public void resetServiceDetectsGestures() {
        mServiceDetectsGestures.clear();
    }

    public boolean isServiceDetectsGesturesEnabled(int displayId) {
        if (mServiceDetectsGestures.contains(displayId)) {
            return mServiceDetectsGestures.get(displayId);
        }
        return false;
    }

    /**
     * Updates the internal map of accessibility services to their corresponding tile services.
     *
     * @param validA11yTileServices A set of valid {@link ComponentName}s for accessibility tile
     *                              services.
     */
    public void updateTileServiceMapForAccessibilityServiceLocked(
            @NonNull Set<ComponentName> validA11yTileServices) {
        mA11yServiceToTileService.clear();
        if (validA11yTileServices.isEmpty()) {
            return;
        }
        getInstalledServices().forEach(
                a11yServiceInfo -> {
                    String tileServiceName = a11yServiceInfo.getTileServiceName();
                    if (!TextUtils.isEmpty(tileServiceName)) {
                        ResolveInfo resolveInfo = a11yServiceInfo.getResolveInfo();
                        ComponentName a11yFeature = new ComponentName(
                                resolveInfo.serviceInfo.packageName,
                                resolveInfo.serviceInfo.name
                        );
                        ComponentName tileService = new ComponentName(
                                a11yFeature.getPackageName(),
                                tileServiceName
                        );
                        if (validA11yTileServices.contains(tileService)) {
                            mA11yServiceToTileService.put(a11yFeature, tileService);
                        }
                    }
                }
        );
    }

    /**
     * Builds and populates the internal map of installed accessibility services
     * for O(1) lookups.
     *
     * <p>The map uses the service's {@link ComponentName} as the key and the
     * {@link AccessibilityServiceInfo} object as the value. This replaces the
     * need for a slower O(N) linear search when querying a service by its component name.</p>
     *
     * @param installedServices The list of {@link AccessibilityServiceInfo} objects
     * representing all installed services for the current user.
     * This list is typically retrieved from the system's package manager.
     */
    void buildInstalledServicesMapLocked(
            List<AccessibilityServiceInfo> installedServices) {
        mInstalledServicesMap.clear();
        if (installedServices == null) {
            return;
        }

        for (AccessibilityServiceInfo serviceInfo : installedServices) {
            final ComponentName componentName = serviceInfo.getComponentName();
            if (componentName != null) {
                mInstalledServicesMap.put(componentName, serviceInfo);
            }
        }
    }

    /**
     * Updates the internal map of accessibility activities to their corresponding tile services.
     *
     * @param validA11yTileServices A set of valid {@link ComponentName}s for accessibility tile
     *                              services.
     */
    public void updateTileServiceMapForAccessibilityActivityLocked(
            @NonNull Set<ComponentName> validA11yTileServices) {
        mA11yActivityToTileService.clear();
        if (validA11yTileServices.isEmpty()) {
            return;
        }
        mInstalledShortcuts.forEach(
                a11yShortcutInfo -> {
                    String tileServiceName = a11yShortcutInfo.getTileServiceName();
                    if (!TextUtils.isEmpty(tileServiceName)) {
                        ComponentName a11yFeature = a11yShortcutInfo.getComponentName();
                        ComponentName tileService = new ComponentName(
                                a11yFeature.getPackageName(),
                                tileServiceName);
                        if (validA11yTileServices.contains(tileService)) {
                            mA11yActivityToTileService.put(a11yFeature, tileService);
                        }
                    }
                }
        );
    }

    public void updateA11yTilesInQsPanelLocked(Set<ComponentName> componentNames) {
        mA11yTilesInQsPanel.clear();
        mA11yTilesInQsPanel.addAll(componentNames);
    }

    /**
     * Returns a copy of the a11y tiles that are in the QuickSettings panel
     */
    public ArraySet<ComponentName> getA11yQsTilesInQsPanel() {
        return new ArraySet<>(mA11yTilesInQsPanel);
    }

    /**
     * Returns a map of AccessibilityService or AccessibilityShortcut to its provided TileService
     */
    public Map<ComponentName, ComponentName> getA11yFeatureToTileService() {
        Map<ComponentName, ComponentName> featureToTileServiceMap = new ArrayMap<>();
        featureToTileServiceMap.putAll(mA11yServiceToTileService);
        featureToTileServiceMap.putAll(mA11yActivityToTileService);
        return featureToTileServiceMap;
    }

    /**
     * Returns a map of TileService's componentName to the AccessibilityServiceInfo it ties to.
     */
    public Map<ComponentName, AccessibilityServiceInfo> getTileServiceToA11yServiceInfoMapLocked() {
        Map<ComponentName, AccessibilityServiceInfo> tileServiceToA11yServiceInfoMap =
                new ArrayMap<>();
        for (Map.Entry<ComponentName, ComponentName> serviceToTile :
                mA11yServiceToTileService.entrySet()) {
            if (mInstalledServicesMap.containsKey(serviceToTile.getKey())) {
                tileServiceToA11yServiceInfoMap.put(serviceToTile.getValue(),
                        mInstalledServicesMap.get(serviceToTile.getKey()));
            }
        }
        return tileServiceToA11yServiceInfoMap;
    }
}
