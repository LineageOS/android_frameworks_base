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

package com.android.server.display.brightness;

import static android.hardware.display.DisplayManagerInternal.DisplayPowerRequest.POLICY_DOZE;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.hardware.display.DisplayManagerInternal;
import android.hardware.display.DisplayManagerInternal.DisplayPowerRequest;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.view.Display;

import com.android.internal.R;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.display.DisplayDeviceConfig;
import com.android.server.display.brightness.strategy.AutoBrightnessFallbackStrategy;
import com.android.server.display.brightness.strategy.AutomaticBrightnessStrategy;
import com.android.server.display.brightness.strategy.BoostBrightnessStrategy;
import com.android.server.display.brightness.strategy.DisplayBrightnessStrategy;
import com.android.server.display.brightness.strategy.DozeBrightnessStrategy;
import com.android.server.display.brightness.strategy.FallbackBrightnessStrategy;
import com.android.server.display.brightness.strategy.FollowerBrightnessStrategy;
import com.android.server.display.brightness.strategy.InvalidBrightnessStrategy;
import com.android.server.display.brightness.strategy.OffloadBrightnessStrategy;
import com.android.server.display.brightness.strategy.OverrideBrightnessStrategy;
import com.android.server.display.brightness.strategy.ScreenOffBrightnessStrategy;
import com.android.server.display.brightness.strategy.TemporaryBrightnessStrategy;
import com.android.server.display.feature.DisplayManagerFlags;

import java.io.PrintWriter;

/**
 * This maintains the logic needed to decide the eligible display brightness strategy.
 */
public class DisplayBrightnessStrategySelector {
    private static final String TAG = "DisplayBrightnessStrategySelector";
    // True if the config to use the light sensor to automatically determine doze screen brightness
    // is enabled. Note that the actual value representing if the auto-brightness is to be kept
    // enabled while dozing can differ, but is dependent on this
    private final boolean mAllowAutoBrightnessWhileDozingConfig;

    // True if light sensor is to be used to automatically determine doze screen brightness.
    private boolean mAllowAutoBrightnessWhileDozing;

    // The brightness strategy used to manage the brightness state when the display is dozing.
    private final DozeBrightnessStrategy mDozeBrightnessStrategy;
    // The brightness strategy used to manage the brightness state when the display is in
    // screen off state.
    private final ScreenOffBrightnessStrategy mScreenOffBrightnessStrategy;
    // The brightness strategy used to manage the brightness state when the request state is
    // invalid.
    private final OverrideBrightnessStrategy mOverrideBrightnessStrategy;
    // The brightness strategy used to manage the brightness state in temporary state
    private final TemporaryBrightnessStrategy mTemporaryBrightnessStrategy;
    // The brightness strategy used to manage the brightness state when boost is requested
    private final BoostBrightnessStrategy mBoostBrightnessStrategy;
    // The brightness strategy used for additional displays
    private final FollowerBrightnessStrategy mFollowerBrightnessStrategy;
    // The brightness strategy used to manage the brightness state when the request is invalid.
    private final InvalidBrightnessStrategy mInvalidBrightnessStrategy;

    // The automatic strategy which controls the brightness when adaptive mode is ON.
    private final AutomaticBrightnessStrategy mAutomaticBrightnessStrategy;

    // Controls the brightness if adaptive brightness is on and there exists an active offload
    // session. Brightness value is provided by the offload session.
    @Nullable
    private final OffloadBrightnessStrategy mOffloadBrightnessStrategy;

    @Nullable
    private final AutoBrightnessFallbackStrategy mAutoBrightnessFallbackStrategy;

    @Nullable
    private final FallbackBrightnessStrategy mFallbackBrightnessStrategy;

    // A collective representation of all the strategies that the selector is aware of. This is
    // non null, but the strategies this is tracking can be null
    @NonNull
    @VisibleForTesting
    final DisplayBrightnessStrategy[] mDisplayBrightnessStrategies;

    @NonNull
    private final DisplayManagerFlags mDisplayManagerFlags;

    // We take note of the old brightness strategy so that we can know when the strategy changes.
    private String mOldBrightnessStrategyName;

    private final int mDisplayId;

    private final Context mContext;

    /**
     * The constructor of DozeBrightnessStrategy.
     */
    public DisplayBrightnessStrategySelector(Context context, Injector injector, int displayId,
            DisplayManagerFlags flags, DisplayDeviceConfig config) {
        if (injector == null) {
            injector = new Injector();
        }
        mContext = context;
        mDisplayManagerFlags = flags;
        mDisplayId = displayId;
        mDozeBrightnessStrategy = injector.getDozeBrightnessStrategy(mDisplayManagerFlags, context,
                displayId, BrightnessUtils.clampAbsoluteBrightness(
                        config.getDefaultDozeBrightness()));
        mScreenOffBrightnessStrategy = injector.getScreenOffBrightnessStrategy();
        mOverrideBrightnessStrategy = injector.getOverrideBrightnessStrategy();
        mTemporaryBrightnessStrategy = injector.getTemporaryBrightnessStrategy();
        mBoostBrightnessStrategy = injector.getBoostBrightnessStrategy();
        mFollowerBrightnessStrategy = injector.getFollowerBrightnessStrategy(displayId);
        mInvalidBrightnessStrategy = injector.getInvalidBrightnessStrategy();
        mAutomaticBrightnessStrategy = injector.getAutomaticBrightnessStrategy(context, displayId,
                                mDisplayManagerFlags);
        mAutoBrightnessFallbackStrategy = injector.getAutoBrightnessFallbackStrategy();
        mOffloadBrightnessStrategy = injector.getOffloadBrightnessStrategy(mDisplayManagerFlags);
        mFallbackBrightnessStrategy = injector.getFallbackBrightnessStrategy();
        mDisplayBrightnessStrategies = new DisplayBrightnessStrategy[]{mInvalidBrightnessStrategy,
                mScreenOffBrightnessStrategy, mDozeBrightnessStrategy, mFollowerBrightnessStrategy,
                mBoostBrightnessStrategy, mOverrideBrightnessStrategy, mTemporaryBrightnessStrategy,
                mAutomaticBrightnessStrategy, mOffloadBrightnessStrategy,
                mAutoBrightnessFallbackStrategy, mFallbackBrightnessStrategy};
        mAllowAutoBrightnessWhileDozingConfig = context.getResources().getBoolean(
                R.bool.config_allowAutoBrightnessWhileDozing);
        mAllowAutoBrightnessWhileDozing = mAllowAutoBrightnessWhileDozingConfig;
        mOldBrightnessStrategyName = mInvalidBrightnessStrategy.getName();
    }

    /**
     * Selects the appropriate DisplayBrightnessStrategy based on the request and the display state
     * to which the display is transitioning
     */
    @NonNull
    public DisplayBrightnessStrategy selectStrategy(
            StrategySelectionRequest strategySelectionRequest) {
        DisplayBrightnessStrategy displayBrightnessStrategy;
        int targetDisplayState = strategySelectionRequest.getTargetDisplayState();
        DisplayPowerRequest displayPowerRequest = strategySelectionRequest
                .getDisplayPowerRequest();
        setAllowAutoBrightnessWhileDozing(strategySelectionRequest.getDisplayOffloadSession(),
                displayPowerRequest.useNormalBrightnessForDoze);
        if (targetDisplayState == Display.STATE_OFF) {
            displayBrightnessStrategy = mScreenOffBrightnessStrategy;
        } else if (shouldUseDozeBrightnessStrategy(strategySelectionRequest)) {
            displayBrightnessStrategy = mDozeBrightnessStrategy;
        } else if (BrightnessUtils.isValidBrightnessValue(
                mFollowerBrightnessStrategy.getBrightnessToFollow())) {
            displayBrightnessStrategy = mFollowerBrightnessStrategy;
        } else if (displayPowerRequest.boostScreenBrightness) {
            displayBrightnessStrategy = mBoostBrightnessStrategy;
        } else if (BrightnessUtils.isValidBrightnessValue(
                displayPowerRequest.screenBrightnessOverride)
                || BrightnessUtils.isValidBrightnessValue(
                        mOverrideBrightnessStrategy.getWindowManagerBrightnessOverride())) {
            displayBrightnessStrategy = mOverrideBrightnessStrategy;
        } else if (BrightnessUtils.isValidBrightnessValue(
                mTemporaryBrightnessStrategy.getTemporaryScreenBrightness())) {
            displayBrightnessStrategy = mTemporaryBrightnessStrategy;
        } else if (isAutomaticBrightnessStrategyValid(strategySelectionRequest)) {
            displayBrightnessStrategy = mAutomaticBrightnessStrategy;
        } else if (mAutomaticBrightnessStrategy.shouldUseAutoBrightness()
                && mOffloadBrightnessStrategy != null && BrightnessUtils.isValidBrightnessValue(
                mOffloadBrightnessStrategy.getOffloadScreenBrightness())) {
            displayBrightnessStrategy = mOffloadBrightnessStrategy;
        } else if (isAutoBrightnessFallbackStrategyValid()) {
            displayBrightnessStrategy = mAutoBrightnessFallbackStrategy;
        } else {
            displayBrightnessStrategy = mFallbackBrightnessStrategy;
            if (mAutomaticBrightnessStrategy != null
                    && mAutomaticBrightnessStrategy.shouldUseAutoBrightness()) {
                // If auto-brightness is enabled in settings, the fallback is either due to
                // stylus usage or some invalid state (e.g. display off, doze disabled).
                if (strategySelectionRequest.isStylusBeingUsed()) {
                    mFallbackBrightnessStrategy.setFallbackReason(
                            BrightnessReason.FALLBACK_REASON_STYLUS_IN_USE);
                } else {
                    mFallbackBrightnessStrategy.setFallbackReason(
                            mAutomaticBrightnessStrategy.getReasonForInvalid());
                }
            } else {
                // If auto-brightness is disabled in settings, this is the primary reason
                // we fall back, even if other conditions (like stylus) are also true.
                mFallbackBrightnessStrategy.setFallbackReason(
                        BrightnessReason.FALLBACK_REASON_SETTINGS_DISABLED);
            }
        }

        postProcess(constructStrategySelectionNotifyRequest(displayBrightnessStrategy,
                strategySelectionRequest));

        if (!mOldBrightnessStrategyName.equals(displayBrightnessStrategy.getName())) {
            Slog.i(TAG,
                    "Changing the DisplayBrightnessStrategy from " + mOldBrightnessStrategyName
                            + " to " + displayBrightnessStrategy.getName() + " for display "
                            + mDisplayId);
            mOldBrightnessStrategyName = displayBrightnessStrategy.getName();
        }
        return displayBrightnessStrategy;
    }

    public TemporaryBrightnessStrategy getTemporaryDisplayBrightnessStrategy() {
        return mTemporaryBrightnessStrategy;
    }

    public FollowerBrightnessStrategy getFollowerDisplayBrightnessStrategy() {
        return mFollowerBrightnessStrategy;
    }

    public AutomaticBrightnessStrategy getAutomaticBrightnessStrategy() {
        return mAutomaticBrightnessStrategy;
    }

    @Nullable
    public OffloadBrightnessStrategy getOffloadBrightnessStrategy() {
        return mOffloadBrightnessStrategy;
    }

    /**
     * Returns a boolean flag indicating if the light sensor is to be used to decide the screen
     * brightness when dozing
     */
    public boolean isAllowAutoBrightnessWhileDozing() {
        return mAllowAutoBrightnessWhileDozing;
    }

    /**
     * Returns the config value indicating whether auto brightness while dozing is to be
     * allowed ot not
     */
    public boolean isAllowAutoBrightnessWhileDozingConfig() {
        return mAllowAutoBrightnessWhileDozingConfig;
    }

    @Nullable
    public AutoBrightnessFallbackStrategy getAutoBrightnessFallbackStrategy() {
        return mAutoBrightnessFallbackStrategy;
    }

    public OverrideBrightnessStrategy getOverrideBrightnessStrategy() {
        return mOverrideBrightnessStrategy;
    }

    public DozeBrightnessStrategy getDozeBrightnessStrategy() {
        return mDozeBrightnessStrategy;
    }

    /**
     * Update the config values. Needs to be called when the underlying display device changes.
     * @param config The Display Device Config
     */
    void onDisplayChanged(DisplayDeviceConfig config) {
        getDozeBrightnessStrategy().setDefaultDozeBrightness(
                BrightnessUtils.clampAbsoluteBrightness(config.getDefaultDozeBrightness()));
    }

    /**
     * Dumps the state of this class.
     */
    public void dump(PrintWriter writer) {
        writer.println();
        writer.println("DisplayBrightnessStrategySelector:");
        writer.println("----------------------------------");
        writer.println("  mDisplayId= " + mDisplayId);
        writer.println("  mOldBrightnessStrategyName= " + mOldBrightnessStrategyName);
        writer.println(
                "  mAllowAutoBrightnessWhileDozingConfig= "
                        + mAllowAutoBrightnessWhileDozingConfig);
        writer.println(
                "  mAllowAutoBrightnessWhileDozing= " + mAllowAutoBrightnessWhileDozing);
        IndentingPrintWriter ipw = new IndentingPrintWriter(writer, " ");
        for (DisplayBrightnessStrategy displayBrightnessStrategy : mDisplayBrightnessStrategies) {
            if (displayBrightnessStrategy != null) {
                displayBrightnessStrategy.dump(ipw);
            }
        }
    }

    @VisibleForTesting
    void setAllowAutoBrightnessWhileDozing(
            DisplayManagerInternal.DisplayOffloadSession displayOffloadSession,
            boolean useNormalBrightnessForDoze) {
        mAllowAutoBrightnessWhileDozing = mAllowAutoBrightnessWhileDozingConfig;
        if (!useNormalBrightnessForDoze && displayOffloadSession != null) {
            mAllowAutoBrightnessWhileDozing &= displayOffloadSession.allowAutoBrightnessInDoze();
        }
    }

    private boolean isAutoBrightnessFallbackStrategyValid() {
        return mAutoBrightnessFallbackStrategy != null
                && getAutomaticBrightnessStrategy().shouldUseAutoBrightness()
                && mAutoBrightnessFallbackStrategy.isValid();
    }

    private boolean isAutomaticBrightnessStrategyValid(
            StrategySelectionRequest strategySelectionRequest) {
        mAutomaticBrightnessStrategy.setAutoBrightnessState(
                strategySelectionRequest.getTargetDisplayState(),
                mAllowAutoBrightnessWhileDozing,
                BrightnessReason.REASON_UNKNOWN,
                strategySelectionRequest.getDisplayPowerRequest().policy,
                strategySelectionRequest.getDisplayPowerRequest().useNormalBrightnessForDoze,
                strategySelectionRequest.getLastUserSetScreenBrightness(),
                strategySelectionRequest.isUserSetBrightnessChanged(),
                strategySelectionRequest.isWearBedtimeModeEnabled(),
                strategySelectionRequest.isChargingModeEnabled());
        return !strategySelectionRequest.isStylusBeingUsed()
                && mAutomaticBrightnessStrategy.isAutoBrightnessValid();
    }

    private StrategySelectionNotifyRequest constructStrategySelectionNotifyRequest(
            DisplayBrightnessStrategy selectedDisplayBrightnessStrategy,
            StrategySelectionRequest strategySelectionRequest) {
        return new StrategySelectionNotifyRequest(
                strategySelectionRequest.getDisplayPowerRequest(),
                strategySelectionRequest.getTargetDisplayState(),
                selectedDisplayBrightnessStrategy,
                strategySelectionRequest.getLastUserSetScreenBrightness(),
                strategySelectionRequest.isUserSetBrightnessChanged(),
                mAllowAutoBrightnessWhileDozing,
                getAutomaticBrightnessStrategy().shouldUseAutoBrightness(),
                strategySelectionRequest.isWearBedtimeModeEnabled(),
                strategySelectionRequest.isChargingModeEnabled());
    }

    private void postProcess(StrategySelectionNotifyRequest strategySelectionNotifyRequest) {
        for (DisplayBrightnessStrategy displayBrightnessStrategy : mDisplayBrightnessStrategies) {
            if (displayBrightnessStrategy != null) {
                displayBrightnessStrategy.strategySelectionPostProcessor(
                        strategySelectionNotifyRequest);
            }
        }
    }

    /**
     * Validates if the conditions are met to qualify for the DozeBrightnessStrategy.
     */
    private boolean shouldUseDozeBrightnessStrategy(
            StrategySelectionRequest strategySelectionRequest) {
        int targetDisplayState = strategySelectionRequest.getTargetDisplayState();
        DisplayPowerRequest displayPowerRequest = strategySelectionRequest
                .getDisplayPowerRequest();

        // Check mAllowAutoBrightnessWhileDozingConfig, not mAllowAutoBrightnessWhileDozing. If
        // the first one is true but the second is false, it means that the offload session
        // temporarily disabled auto-brightness, in which case we want to use
        // FallbackBrightnessStrategy to keep the current brightness, not DozeBrightnessStrategy.
        // When special charging mode is enabled, use the AutomaticBrightnessStrategy.
        if ((mAutomaticBrightnessStrategy.shouldUseAutoBrightness()
                || strategySelectionRequest.isChargingModeEnabled())
                && mAllowAutoBrightnessWhileDozingConfig) {
            // Auto-brightness in doze is enabled so we shouldn't use this strategy
            return false;
        }

        // Exception check (controlled by feature flag) - use doze brightness if one of following is
        // true:
        // 1. The target `state` isDozeState
        // 2. There's no exception (useNormalBrightnessForDoze)
        boolean normalBrightnessExceptionCheck =
                !mContext.getResources().getBoolean(
                        R.bool.config_allowNormalBrightnessForDozePolicy)
                        || !displayPowerRequest.useNormalBrightnessForDoze || Display.isDozeState(
                        targetDisplayState);

        // We are not checking the targetDisplayState, but rather relying on the policy because
        // a user can define a different display state (displayPowerRequest.dozeScreenState) too
        // in the request with the Doze policy and user might request an override to force certain
        // brightness.
        return displayPowerRequest.policy == POLICY_DOZE && normalBrightnessExceptionCheck;
    }

    @VisibleForTesting
    static class Injector {
        ScreenOffBrightnessStrategy getScreenOffBrightnessStrategy() {
            return new ScreenOffBrightnessStrategy();
        }

        DozeBrightnessStrategy getDozeBrightnessStrategy(DisplayManagerFlags flags,
                Context context, int displayId, float defaultDozeBrightness) {
            return new DozeBrightnessStrategy(flags, context, displayId, defaultDozeBrightness);
        }

        OverrideBrightnessStrategy getOverrideBrightnessStrategy() {
            return new OverrideBrightnessStrategy();
        }

        TemporaryBrightnessStrategy getTemporaryBrightnessStrategy() {
            return new TemporaryBrightnessStrategy();
        }

        BoostBrightnessStrategy getBoostBrightnessStrategy() {
            return new BoostBrightnessStrategy();
        }

        FollowerBrightnessStrategy getFollowerBrightnessStrategy(int displayId) {
            return new FollowerBrightnessStrategy(displayId);
        }

        InvalidBrightnessStrategy getInvalidBrightnessStrategy() {
            return new InvalidBrightnessStrategy();
        }

        AutomaticBrightnessStrategy getAutomaticBrightnessStrategy(Context context,
                int displayId, DisplayManagerFlags displayManagerFlags) {
            return new AutomaticBrightnessStrategy(context, displayId, displayManagerFlags);
        }

        OffloadBrightnessStrategy getOffloadBrightnessStrategy(
                DisplayManagerFlags displayManagerFlags) {
            return new OffloadBrightnessStrategy(displayManagerFlags);
        }

        AutoBrightnessFallbackStrategy getAutoBrightnessFallbackStrategy() {
            return new AutoBrightnessFallbackStrategy(/* injector= */ null);
        }

        FallbackBrightnessStrategy getFallbackBrightnessStrategy() {
            return new FallbackBrightnessStrategy();
        }
    }
}
