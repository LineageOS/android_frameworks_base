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

package com.android.systemui.accessibility;

import static android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_MAGNIFICATION_OVERLAY;

import static com.android.systemui.accessibility.MagnificationPanelButton.ClickListener;

import android.annotation.MainThread;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.view.WindowManager;

import com.android.internal.annotations.VisibleForTesting;
import com.android.systemui.dagger.SysUISingleton;
import com.android.systemui.utils.windowmanager.WindowManagerProvider;

import javax.inject.Inject;

/**
 * A class to control {@link MagnificationPanelButton}. It shows the button UI with
 * following conditions:
 * <ol>
 *   <li> Both full-screen and window magnification mode are capable.</li>
 *   <li> The magnification scale is changed by a user.</li>
 * </ol>

 * The click action will be handled by {@link #mClickListenerDelegate} which opens the
 * {@link WindowMagnificationSettings} panel.
 */
@SysUISingleton
public class MagnificationPanelButtonController implements ClickListener {

    private final DisplayIdIndexSupplier<MagnificationPanelButton> mButtonSupplier;
    private ClickListener mClickListenerDelegate;

    @Inject
    public MagnificationPanelButtonController(Context context,
            DisplayManager displayManager, WindowManagerProvider windowManagerProvider) {
        mButtonSupplier = new ButtonSupplier(context, displayManager, this,
                windowManagerProvider);
    }

    @VisibleForTesting
    MagnificationPanelButtonController(
            DisplayIdIndexSupplier<MagnificationPanelButton> buttonSupplier) {
        mButtonSupplier = buttonSupplier;
    }

    /**
     * Shows a button that a user can click to trigger magnification panel. And the button
     * would be dismissed automatically after the button is displayed for a period of time.
     *
     * @param displayId The logical display id
     * @param mode      The magnification mode
     * @see android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW
     * @see android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN
     */
    @MainThread
    void showButton(int displayId, int mode) {
        final MagnificationPanelButton button = mButtonSupplier.get(displayId);
        if (button == null) {
            return;
        }
        button.showButton(mode);
    }

    /**
     * Removes magnification panel button immediately.
     *
     * @param displayId The logical display id
     */
    void removeButton(int displayId) {
        final MagnificationPanelButton button = mButtonSupplier.get(displayId);
        if (button == null) {
            return;
        }
        button.removeButton();
    }

    /**
     * Called when the configuration has changed, and it updates magnification button UI.
     *
     * @param configDiff a bit mask of the differences between the configurations
     */
    @MainThread
    void onConfigurationChanged(int configDiff) {
        mButtonSupplier.forEach(button -> button.onConfigurationChanged(configDiff));
    }

    /**
     * Called when the specific displayId is removed to cleanup.
     *
     * @param displayId The logical display id
     */
    @MainThread
    void onDisplayRemoved(int displayId) {
        removeButton(displayId);
        mButtonSupplier.remove(displayId);
    }

    @Override
    public void onClick(int displayId) {
        if (mClickListenerDelegate != null) {
            mClickListenerDelegate.onClick(displayId);
        }
    }

    public void setClickListenerDelegate(ClickListener clickListenerDelegate) {
        mClickListenerDelegate = clickListenerDelegate;
    }

    private static class ButtonSupplier
            extends DisplayIdIndexSupplier<MagnificationPanelButton> {

        private final Context mContext;
        private final ClickListener mClickListener;
        private final WindowManagerProvider mWindowManagerProvider;

        /**
         * Supplies the button for the given display.
         *
         * @param context        Context
         * @param displayManager DisplayManager
         * @param clickListener The callback that will run when the button is clicked
         */
        ButtonSupplier(Context context, DisplayManager displayManager,
                ClickListener clickListener, WindowManagerProvider windowManagerProvider) {
            super(displayManager);
            mContext = context;
            mClickListener = clickListener;
            mWindowManagerProvider = windowManagerProvider;
        }

        @Override
        protected MagnificationPanelButton createInstance(Display display) {
            final Context uiContext = mContext.createWindowContext(display,
                    TYPE_ACCESSIBILITY_MAGNIFICATION_OVERLAY, /* options */ null);
            final WindowManager uiWindowManager = mWindowManagerProvider
                    .getWindowManager(uiContext);
            return new MagnificationPanelButton(uiContext, uiWindowManager, mClickListener);
        }
    }
}
