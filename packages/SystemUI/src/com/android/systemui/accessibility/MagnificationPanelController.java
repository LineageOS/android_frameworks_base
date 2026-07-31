/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.systemui.accessibility;

import static com.android.systemui.accessibility.MagnificationPanel.MagnificationSize;

import android.content.ComponentCallbacks;
import android.content.Context;
import android.content.res.Configuration;
import android.util.Range;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.UiContext;

import com.android.internal.accessibility.common.MagnificationConstants;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.graphics.SfVsyncFrameCallbackProvider;
import com.android.systemui.util.settings.SecureSettings;
import com.android.systemui.utils.windowmanager.WindowManagerProvider;

/**
 * A class to control {@link MagnificationPanel} and receive settings panel callbacks by
 * {@link MagnificationPanelCallback}.
 * The settings panel callbacks will be delegated through
 * {@link MagnificationPanelController.Callback} to {@link Magnification}.
 */

public class MagnificationPanelController implements ComponentCallbacks {

    // It should be consistent with the value defined in WindowMagnificationGestureHandler.
    private static final Range<Float> A11Y_ACTION_SCALE_RANGE =
            new Range<>(1.0f, MagnificationConstants.SCALE_MAX_VALUE);

    private final Context mContext;

    private final int mDisplayId;

    @NonNull
    private final Callback mPanelControllerCallback;

    // Window Magnification Setting view
    private MagnificationPanel mMagnificationPanel;

    private final Configuration mConfiguration;

    MagnificationPanelController(
            @UiContext Context context,
            SfVsyncFrameCallbackProvider sfVsyncFrameProvider,
            @NonNull Callback settingsControllerCallback,
            SecureSettings secureSettings,
            WindowManagerProvider windowManagerProvider,
            AccessibilityLogger accessibilityLogger) {
        this(context, sfVsyncFrameProvider, settingsControllerCallback, secureSettings,
                  windowManagerProvider, /* magnificationPanel= */ null,
                  accessibilityLogger);
    }

    @VisibleForTesting
    MagnificationPanelController(
            @UiContext Context context,
            SfVsyncFrameCallbackProvider sfVsyncFrameProvider,
            @NonNull Callback settingsControllerCallback,
            SecureSettings secureSettings,
            WindowManagerProvider windowManagerProvider,
            MagnificationPanel magnificationPanel,
            AccessibilityLogger accessibilityLogger) {
        mContext = context.createWindowContext(
                context.getDisplay(),
                WindowManager.LayoutParams.TYPE_NAVIGATION_BAR_PANEL,
                null);
        mContext.setTheme(com.android.systemui.res.R.style.Theme_SystemUI);
        mDisplayId = mContext.getDisplayId();
        mConfiguration = new Configuration(mContext.getResources().getConfiguration());
        mPanelControllerCallback = settingsControllerCallback;
        if (magnificationPanel != null) {
            mMagnificationPanel = magnificationPanel;
        } else {
            WindowManager windowManager = windowManagerProvider.getWindowManager(mContext);
            mMagnificationPanel = new MagnificationPanel(mContext,
                    mMagnificationPanelCallback,
                    sfVsyncFrameProvider, secureSettings, windowManager, accessibilityLogger);
        }
    }

    /**
     * Toggles the visibility of magnification panel {@link MagnificationPanel}.
     * We show the panel if it is not visible. Otherwise, hide the panel.
     */
    void togglePanelVisibility() {
        if (!mMagnificationPanel.isPanelShowing()) {
            onConfigurationChanged(mContext.getResources().getConfiguration());
            mContext.registerComponentCallbacks(this);
        }
        mMagnificationPanel.togglePanelVisibility();
    }

    void updateSettingsButtonStatusOnRestore(@MagnificationSize int index) {
        mMagnificationPanel.updateSelectedButton(index);
    }

    void closePanel() {
        mContext.unregisterComponentCallbacks(this);
        mMagnificationPanel.hidePanel();
    }

    boolean isPanelShowing() {
        return mMagnificationPanel.isPanelShowing();
    }

    void setMagnificationScale(float scale) {
        mMagnificationPanel.setMagnificationScale(scale);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        final int configDiff = newConfig.diff(mConfiguration);
        mConfiguration.setTo(newConfig);
        onConfigurationChanged(configDiff);
    }

    @VisibleForTesting
    void onConfigurationChanged(int configDiff) {
        mMagnificationPanel.onConfigurationChanged(configDiff);
    }

    @Override
    public void onLowMemory() {

    }

    interface Callback {

        /**
         * Called when change magnification size.
         *
         * @param displayId The logical display id.
         * @param index Magnification size index.
         *     0 : MagnificationSize.NONE,
         *     1 : MagnificationSize.SMALL,
         *     2 : MagnificationSize.MEDIUM,
         *     3 : MagnificationSize.LARGE,
         *     4 : MagnificationSize.FULLSCREEN
         */
        void onSetMagnifierSize(int displayId, @MagnificationSize int index);

        /**
         * Called when set allow diagonal scrolling.
         *
         * @param displayId The logical display id.
         * @param enable Allow diagonal scrolling enable value.
         */
        void onSetDiagonalScrolling(int displayId, boolean enable);

        /**
         * Called when set magnify typing.
         *
         * @param displayId The logical display id.
         * @param enable Magnify typing enable value.
         */
        void onSetMagnifyTyping(int displayId, boolean enable);

        /**
         * Called when set magnify keyboard.
         *
         * @param displayId The logical display id.
         * @param enable Magnify keyboard enable value.
         */
        void onSetMagnifyKeyboard(int displayId, boolean enable);

        /**
         * Called when change magnification size on free mode.
         *
         * @param displayId The logical display id.
         * @param enable Free mode enable value.
         */
        void onEditMagnifierSizeMode(int displayId, boolean enable);

        /**
         * Called when set magnification scale.
         *
         * @param displayId The logical display id.
         * @param scale Magnification scale value.
         * @param updatePersistence whether the new scale should be persisted.
         */
        void onMagnifierScale(int displayId, float scale, boolean updatePersistence);

        /**
         * Called when magnification mode changed.
         *
         * @param displayId The logical display id.
         * @param newMode Magnification mode
         *      1 : ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN,
         *      2 : ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW
         */
        void onModeSwitch(int displayId, int newMode);

        /**
         * Called when the visibility of the magnification panel changed.
         *
         * @param displayId The logical display id.
         * @param shown The visibility of the magnification panel.
         */
        void onPanelVisibilityChanged(int displayId, boolean shown);
    }

    private final MagnificationPanelCallback mMagnificationPanelCallback =
            new MagnificationPanelCallback() {
                @Override
                public void onSetDiagonalScrolling(boolean enable) {
                    mPanelControllerCallback.onSetDiagonalScrolling(mDisplayId, enable);
                }

                @Override
                public void onSetMagnifyTyping(boolean enable) {
                    mPanelControllerCallback.onSetMagnifyTyping(mDisplayId, enable);
                }

                @Override
                public void onSetMagnifyKeyboard(boolean enable) {
                    mPanelControllerCallback.onSetMagnifyKeyboard(mDisplayId, enable);
                }

                @Override
                public void onModeSwitch(int newMode) {
                    mPanelControllerCallback.onModeSwitch(mDisplayId, newMode);
                }

                @Override
                public void onPanelVisibilityChanged(boolean shown) {
                    mPanelControllerCallback.onPanelVisibilityChanged(mDisplayId, shown);
                }

                @Override
                public void onSetMagnifierSize(@MagnificationSize int index) {
                    mPanelControllerCallback.onSetMagnifierSize(mDisplayId, index);
                }

                @Override
                public void onEditMagnifierSizeMode(boolean enable) {
                    mPanelControllerCallback.onEditMagnifierSizeMode(mDisplayId, enable);
                }

                @Override
                public void onMagnifierScale(float scale, boolean updatePersistence) {
                    mPanelControllerCallback.onMagnifierScale(mDisplayId,
                            A11Y_ACTION_SCALE_RANGE.clamp(scale), updatePersistence);
                }
            };

    @VisibleForTesting
    MagnificationPanelCallback getPanelCallback() {
        return mMagnificationPanelCallback;
    }
}
