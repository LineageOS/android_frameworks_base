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

package android.app;

import static android.Manifest.permission.WRITE_SECURE_SETTINGS;

import android.annotation.CallbackExecutor;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SystemService;
import android.annotation.TestApi;
import android.annotation.UserHandleAware;
import android.content.ComponentName;
import android.content.Context;
import android.os.Binder;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.UserHandle;
import android.provider.Settings;
import android.service.dreams.DreamPlaylist;
import android.service.dreams.DreamService;
import android.service.dreams.Flags;
import android.service.dreams.IDreamManager;
import android.service.dreams.IDreamManagerListener;

import com.android.internal.util.ClientListenerMultiplexer;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;
import java.util.concurrent.Executor;

@SystemService(Context.DREAM_SERVICE)
@TestApi
public class DreamManager {
    @Hide public static final int DREAM_START_REASON_UNKNOWN = 0;
    @Hide public static final int DREAM_START_REASON_POWER_MANAGER_REQUESTED = 1;
    @Hide public static final int DREAM_START_REASON_PLAYLIST_CHANGED = 2;
    @Hide public static final int DREAM_START_REASON_SYSTEM_COMPONENT_SET = 3;
    @Hide public static final int DREAM_START_REASON_SYSTEM_COMPONENT_CLEARED = 4;
    @Hide public static final int DREAM_START_REASON_TEST_REQUESTED = 5;
    @Hide public static final int DREAM_START_REASON_POWER_BUTTON = 6;
    @Hide public static final int DREAM_START_REASON_SHELL_REQUESTED = 7;
    @Hide public static final int DREAM_START_REASON_HDMI_STANDBY = 8;

    @Hide
    @IntDef(
            prefix = "DREAM_START_REASON_",
            value = {
                DREAM_START_REASON_UNKNOWN,
                DREAM_START_REASON_POWER_MANAGER_REQUESTED,
                DREAM_START_REASON_PLAYLIST_CHANGED,
                DREAM_START_REASON_SYSTEM_COMPONENT_SET,
                DREAM_START_REASON_SYSTEM_COMPONENT_CLEARED,
                DREAM_START_REASON_TEST_REQUESTED,
                DREAM_START_REASON_POWER_BUTTON,
                DREAM_START_REASON_SHELL_REQUESTED,
                DREAM_START_REASON_HDMI_STANDBY,
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface DreamStartReason {}

    @Hide public static final int DREAM_STOP_REASON_UNKNOWN = 0;
    @Hide public static final int DREAM_STOP_REASON_DREAM_FINISHED = 1;
    @Hide public static final int DREAM_STOP_REASON_DREAM_RESTARTED = 2;
    @Hide public static final int DREAM_STOP_REASON_WAKE_UP_REQUESTED = 3;
    @Hide public static final int DREAM_STOP_REASON_POWER_MANAGER_REQUESTED = 4;
    @Hide public static final int DREAM_STOP_REASON_POWER_MANAGER_CLEANED_UP = 5;
    @Hide public static final int DREAM_STOP_REASON_POWER_BUTTON_SHORT_PRESS = 6;
    @Hide public static final int DREAM_STOP_REASON_HOME_BUTTON_SHORT_PRESS = 7;
    @Hide public static final int DREAM_STOP_REASON_SLOW_TO_CONNECT = 8;
    @Hide public static final int DREAM_STOP_REASON_SLOW_TO_FINISH = 9;
    @Hide public static final int DREAM_STOP_REASON_ATTACH_TO_SERVICE_FAILED = 10;
    @Hide public static final int DREAM_STOP_REASON_BIND_TO_SERVICE_FAILED = 11;
    @Hide public static final int DREAM_STOP_REASON_BIND_TO_SERVICE_FORBIDDEN = 12;
    @Hide public static final int DREAM_STOP_REASON_START_ACTIVITY_FAILED = 13;
    @Hide public static final int DREAM_STOP_REASON_BINDER_DIED = 14;
    @Hide public static final int DREAM_STOP_REASON_SERVICE_DISCONNECTED = 15;
    @Hide public static final int DREAM_STOP_REASON_SHELL_REQUESTED = 16;
    @Hide public static final int DREAM_STOP_REASON_USER_SWITCHED = 17;
    @Hide public static final int DREAM_STOP_REASON_PREVIOUS_DREAM_CLEANED_UP = 18;
    @Hide public static final int DREAM_STOP_REASON_ACTIVITY_STARTED = 19;

    @Hide
    @IntDef(
            prefix = "DREAM_STOP_REASON_",
            value = {
                DREAM_STOP_REASON_UNKNOWN,
                DREAM_STOP_REASON_DREAM_FINISHED,
                DREAM_STOP_REASON_DREAM_RESTARTED,
                DREAM_STOP_REASON_WAKE_UP_REQUESTED,
                DREAM_STOP_REASON_POWER_MANAGER_REQUESTED,
                DREAM_STOP_REASON_POWER_MANAGER_CLEANED_UP,
                DREAM_STOP_REASON_POWER_BUTTON_SHORT_PRESS,
                DREAM_STOP_REASON_HOME_BUTTON_SHORT_PRESS,
                DREAM_STOP_REASON_SLOW_TO_CONNECT,
                DREAM_STOP_REASON_SLOW_TO_FINISH,
                DREAM_STOP_REASON_ATTACH_TO_SERVICE_FAILED,
                DREAM_STOP_REASON_BIND_TO_SERVICE_FAILED,
                DREAM_STOP_REASON_BIND_TO_SERVICE_FORBIDDEN,
                DREAM_STOP_REASON_START_ACTIVITY_FAILED,
                DREAM_STOP_REASON_BINDER_DIED,
                DREAM_STOP_REASON_SERVICE_DISCONNECTED,
                DREAM_STOP_REASON_SHELL_REQUESTED,
                DREAM_STOP_REASON_USER_SWITCHED,
                DREAM_STOP_REASON_PREVIOUS_DREAM_CLEANED_UP,
                DREAM_STOP_REASON_ACTIVITY_STARTED,
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface DreamStopReason {}

    /** Returns a string representation of the dream start reason. */
    @Hide
    public static String dreamStartReasonToString(@DreamStartReason int reason) {
        return switch (reason) {
            case DREAM_START_REASON_UNKNOWN -> "unknown";
            case DREAM_START_REASON_POWER_MANAGER_REQUESTED -> "power_manager_requested";
            case DREAM_START_REASON_PLAYLIST_CHANGED -> "playlist_changed";
            case DREAM_START_REASON_SYSTEM_COMPONENT_SET -> "system_component_set";
            case DREAM_START_REASON_SYSTEM_COMPONENT_CLEARED -> "system_component_cleared";
            case DREAM_START_REASON_TEST_REQUESTED -> "test_requested";
            case DREAM_START_REASON_POWER_BUTTON -> "power_button";
            case DREAM_START_REASON_SHELL_REQUESTED -> "shell_requested";
            case DREAM_START_REASON_HDMI_STANDBY -> "hdmi_standby";
            default -> Integer.toString(reason);
        };
    }

    /** Returns a string representation of the dream stop reason. */
    @Hide
    public static String dreamStopReasonToString(@DreamStopReason int reason) {
        return switch (reason) {
            case DREAM_STOP_REASON_UNKNOWN -> "unknown";
            case DREAM_STOP_REASON_DREAM_FINISHED -> "dream_finished";
            case DREAM_STOP_REASON_DREAM_RESTARTED -> "dream_restarted";
            case DREAM_STOP_REASON_WAKE_UP_REQUESTED -> "wake_up_requested";
            case DREAM_STOP_REASON_POWER_MANAGER_REQUESTED -> "power_manager_requested";
            case DREAM_STOP_REASON_POWER_MANAGER_CLEANED_UP -> "power_manager_cleaned_up";
            case DREAM_STOP_REASON_POWER_BUTTON_SHORT_PRESS -> "power_button_short_press";
            case DREAM_STOP_REASON_HOME_BUTTON_SHORT_PRESS -> "home_button_short_press";
            case DREAM_STOP_REASON_SLOW_TO_CONNECT -> "slow_to_connect";
            case DREAM_STOP_REASON_SLOW_TO_FINISH -> "slow_to_finish";
            case DREAM_STOP_REASON_ATTACH_TO_SERVICE_FAILED -> "attach_to_service_failed";
            case DREAM_STOP_REASON_BIND_TO_SERVICE_FAILED -> "bind_to_service_failed";
            case DREAM_STOP_REASON_BIND_TO_SERVICE_FORBIDDEN -> "bind_to_service_forbidden";
            case DREAM_STOP_REASON_START_ACTIVITY_FAILED -> "start_activity_failed";
            case DREAM_STOP_REASON_BINDER_DIED -> "binder_died";
            case DREAM_STOP_REASON_SERVICE_DISCONNECTED -> "service_disconnected";
            case DREAM_STOP_REASON_SHELL_REQUESTED -> "shell_requested";
            case DREAM_STOP_REASON_USER_SWITCHED -> "user_switched";
            case DREAM_STOP_REASON_PREVIOUS_DREAM_CLEANED_UP -> "previous_dream_cleaned_up";
            case DREAM_STOP_REASON_ACTIVITY_STARTED -> "activity_started";
            default -> Integer.toString(reason);
        };
    }

    /** Returns true if the given dream stop reason indicates a failure to start a dream. */
    @Hide
    public static boolean isDreamStartFailure(@DreamStopReason int reason) {
        return switch (reason) {
            case DREAM_STOP_REASON_SLOW_TO_CONNECT,
                    DREAM_STOP_REASON_ATTACH_TO_SERVICE_FAILED,
                    DREAM_STOP_REASON_BIND_TO_SERVICE_FAILED,
                    DREAM_STOP_REASON_BIND_TO_SERVICE_FORBIDDEN,
                    DREAM_STOP_REASON_START_ACTIVITY_FAILED ->
                    true;
            default -> false;
        };
    }

    private final IDreamManager mService;
    private final Context mContext;
    private final ClientListenerMultiplexer<DreamListener, IDreamManager, IDreamManagerListener>
            mMultiplexer;

    @Hide
    public DreamManager(Context context) throws ServiceManager.ServiceNotFoundException {
        mService = IDreamManager.Stub.asInterface(
                        ServiceManager.getServiceOrThrow(DreamService.DREAM_SERVICE));
        mContext = context;
        mMultiplexer =
                new ClientListenerMultiplexer<>(
                        mService,
                        new DreamEventListener(),
                        (service, callback) ->
                                service.registerListener(callback, mContext.getUserId()),
                        (service, callback) ->
                                service.unregisterListener(callback, mContext.getUserId()));
    }

    /**
     * Returns whether Settings.Secure.SCREENSAVER_ENABLED is enabled.
     */
    @TestApi
    public boolean isScreensaverEnabled() {
        return Settings.Secure.getIntForUser(mContext.getContentResolver(),
                Settings.Secure.SCREENSAVER_ENABLED, 0, UserHandle.USER_CURRENT) != 0;
    }

    /**
     * Sets whether Settings.Secure.SCREENSAVER_ENABLED is enabled.
     */
    @TestApi
    @RequiresPermission(WRITE_SECURE_SETTINGS)
    public void setScreensaverEnabled(boolean enabled) {
        try {
            mService.setScreensaverEnabled(enabled);
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns whether dreams are supported.
     */
    @TestApi
    public boolean areDreamsSupported() {
        return mContext.getResources().getBoolean(
                com.android.internal.R.bool.config_dreamsSupported);
    }

    /**
     * Starts dreaming.
     *
     * The system dream component, if set by {@link DreamManager#setSystemDreamComponent}, will be
     * started.
     * Otherwise, starts the active dream set by {@link DreamManager#setActiveDream}.
     *
     * <p>This is only used for testing the dream service APIs.
     *
     * @see DreamManager#setActiveDream(ComponentName)
     * @see DreamManager#setSystemDreamComponent(ComponentName)
     */
    @TestApi
    @UserHandleAware
    @RequiresPermission(android.Manifest.permission.WRITE_DREAM_STATE)
    public void startDream() {
        try {
            mService.dream();
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
    }

    /**
     * Stops the dream service on the device if one is started.
     *
     * <p> This is only used for testing the dream service APIs.
     */
    @TestApi
    @RequiresPermission(android.Manifest.permission.WRITE_DREAM_STATE)
    public void stopDream() {
        try {
            mService.awaken();
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the active dream on the device to be "dreamComponent".
     *
     * <p>This is only used for testing the dream service APIs.
     */
    @TestApi
    @UserHandleAware
    @RequiresPermission(android.Manifest.permission.WRITE_DREAM_STATE)
    public void setActiveDream(@Nullable ComponentName dreamComponent) {
        ComponentName[] dreams = {dreamComponent};

        try {
            mService.setDreamComponentsForUser(mContext.getUserId(),
                    dreamComponent != null ? dreams : null);
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets or clears the system dream component.
     *
     * <p>The system dream component, when set, will be shown instead of the user configured dream
     * when the system starts dreaming (not dozing). If the system is dreaming at the time the
     * system dream is set or cleared, it immediately switches dream.
     */
    @TestApi
    @RequiresPermission(android.Manifest.permission.WRITE_DREAM_STATE)
    public void setSystemDreamComponent(@Nullable ComponentName dreamComponent) {
        try {
            final Binder lifecycleToken =
                    (dreamComponent != null) ? new Binder("system dream token") : null;
            mService.setSystemDreamComponent(dreamComponent, lifecycleToken);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the active dream on the device to be "dreamComponent".
     *
     * <p>This is only used for testing the dream service APIs.
     */
    @TestApi
    @UserHandleAware
    @RequiresPermission(android.Manifest.permission.WRITE_DREAM_STATE)
    public void setDreamOverlay(@Nullable ComponentName dreamOverlayComponent) {
        try {
            mService.registerDreamOverlayService(dreamOverlayComponent);
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
    }

    /**
     * Whether dreaming can start given user settings and the current dock/charge state.
     */
    @Hide
    @UserHandleAware
    @RequiresPermission(android.Manifest.permission.READ_DREAM_STATE)
    public boolean canStartDreaming(boolean isScreenOn) {
        try {
            return mService.canStartDreaming(isScreenOn);
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
        return false;
    }

    /**
     * Returns whether the device is Dreaming.
     *
     * <p> This is only used for testing the dream service APIs.
     */
    @TestApi
    @RequiresPermission(android.Manifest.permission.READ_DREAM_STATE)
    public boolean isDreaming() {
        try {
            return mService.isDreaming();
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
        return false;
    }

    /**
     * Sets whether the dream is obscured by something.
     */
    @Hide
    @RequiresPermission(android.Manifest.permission.WRITE_DREAM_STATE)
    public void setDreamIsObscured(boolean isObscured) {
        try {
            mService.setDreamIsObscured(isObscured);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Notifies dream manager of device postured state and device angle, which may affect dream
     * enablement.
     */
    @Hide
    @RequiresPermission(android.Manifest.permission.WRITE_DREAM_STATE)
    public void setDevicePostured(boolean isPostured, int deviceAngle) {
        try {
            mService.setDevicePostured(isPostured, deviceAngle);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the active dream on the device to the dream component, or null to clear it.
     *
     * <p>Note that this differs from {@link DreamManager#setActiveDream(ComponentName)}, which
     * changes the "allowed" list of dreams rather than the "active" dream.
     *
     * @return Whether the active dream was successfully set.
     */
    @Hide
    @RequiresPermission(android.Manifest.permission.WRITE_DREAM_STATE)
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    public boolean setActiveDreamComponent(@Nullable ComponentName dreamComponent) {
        assertDreamSwitcherFlag();
        try {
            return mService.setActiveDream(dreamComponent, mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns the current dream playlist.
     */
    @Hide
    @RequiresPermission(android.Manifest.permission.READ_DREAM_STATE)
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    @NonNull
    public DreamPlaylist getDreamPlaylist() {
        assertDreamSwitcherFlag();
        try {
            return mService.getDreamPlaylist(mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Registers a listener for dream state changes.
     *
     * <p>Since the listeners are multiplexed, the current state is not returned upon registration.
     * Clients should query the current state via the relevant methods (e.g. {@link
     * #getDreamPlaylist()}) and then register a listener to receive updates.
     *
     * @param executor The executor to run the callback on.
     * @param listener The listener to register.
     */
    @Hide
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    @RequiresPermission(android.Manifest.permission.READ_DREAM_STATE)
    public void registerListener(
            @NonNull @CallbackExecutor Executor executor, @NonNull DreamListener listener) {
        assertDreamSwitcherFlag();
        Objects.requireNonNull(executor, "Executor must not be null");
        Objects.requireNonNull(listener, "Listener must not be null");
        mMultiplexer.addListener(executor, listener);
    }

    /**
     * Unregisters a listener for dream state changes.
     *
     * @param listener The listener to unregister.
     */
    @Hide
    @UserHandleAware(
            requiresPermissionIfNotCaller = android.Manifest.permission.INTERACT_ACROSS_USERS)
    @RequiresPermission(android.Manifest.permission.READ_DREAM_STATE)
    public void unregisterListener(@NonNull DreamListener listener) {
        assertDreamSwitcherFlag();
        Objects.requireNonNull(listener, "Listener must not be null");
        mMultiplexer.removeListener(listener);
    }

    private final class DreamEventListener extends IDreamManagerListener.Stub {
        @Override
        public void onPlaylistChanged(DreamPlaylist playlist) {
            Binder.withCleanCallingIdentity(
                    () ->
                            mMultiplexer.forEachListener(
                                    listener -> listener.onPlaylistChanged(playlist)));
        }
    }

    private void assertDreamSwitcherFlag() {
        if (!Flags.dreamsSwitcher()) {
            throw new UnsupportedOperationException(
                    "Feature not enabled: "
                            + Flags.FLAG_DREAMS_SWITCHER
                            + ". The caller is expected to guard the call site with a runtime check"
                            + " to ensure the associated flag is enabled before calling the API.");
        }
    }

    /**
     * Listener for dream state changes.
     */
    @Hide
    public interface DreamListener {
        /**
         * Called when the dream playlist or active dream changes.
         *
         * @param playlist The new playlist.
         */
        default void onPlaylistChanged(@NonNull DreamPlaylist playlist) {}
    }
}
