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

package com.android.systemui.accessibility.floatingmenu;

import static android.view.WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_DURING_SEARCH;
import static android.view.WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_ON_TOUCH;
import static android.view.WindowManager.LayoutParams.PRIVATE_FLAG_EXCLUDE_FROM_SCREEN_MAGNIFICATION;
import static android.view.WindowManager.LayoutParams.PRIVATE_FLAG_UNRESTRICTED_GESTURE_EXCLUSION;
import static android.view.WindowManager.LayoutParams.SYSTEM_FLAG_SHOW_FOR_ALL_USERS;
import static android.view.flags.Flags.enableGlobalKeyboardWindowNavigation;

import android.content.Context;
import android.graphics.PixelFormat;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;

import androidx.recyclerview.widget.RecyclerView;

import com.android.settingslib.bluetooth.HearingAidDeviceManager;
import com.android.systemui.Flags;
import com.android.systemui.accessibility.Magnification;
import com.android.systemui.accessibility.Magnification.MagnificationActivationChangedListener;
import com.android.systemui.inputdevice.data.repository.PointerDeviceRepository;
import com.android.systemui.keyboard.data.repository.KeyboardRepository;
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor;
import com.android.systemui.navigationbar.NavigationModeController;
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor;
import com.android.systemui.util.settings.SecureSettings;

/**
 * Controls the {@link MenuViewLayer} whether to be attached to the window via the interface of
 * {@link IAccessibilityFloatingMenu}.
 */
class MenuViewLayerController implements IAccessibilityFloatingMenu {
    private final WindowManager mWindowManager;
    private final MenuViewLayer mMenuViewLayer;
    private final MagnificationActivationChangedListener mMagnificationListener;
    private boolean mIsShowing;

    MenuViewLayerController(
            Context context,
            WindowManager windowManager,
            AccessibilityManager accessibilityManager,
            SecureSettings secureSettings,
            NavigationModeController navigationModeController,
            HearingAidDeviceManager hearingAidDeviceManager,
            KeyboardRepository keyboardRepository,
            PointerDeviceRepository pointerDeviceRepository,
            Magnification magnification,
            KeyguardTransitionInteractor keyguardTransitionInteractor,
            LegacySceneInteractor sceneInteractor) {
        mWindowManager = windowManager;

        MenuViewModel menuViewModel =
                new MenuViewModel(
                        context,
                        accessibilityManager,
                        secureSettings,
                        hearingAidDeviceManager,
                        keyboardRepository,
                        pointerDeviceRepository,
                        keyguardTransitionInteractor,
                        sceneInteractor);
        MenuViewAppearance menuViewAppearance = new MenuViewAppearance(context, windowManager);

        mMenuViewLayer =
                new MenuViewLayer(
                        context,
                        windowManager,
                        accessibilityManager,
                        menuViewModel,
                        menuViewAppearance,
                        new MenuView(context, menuViewModel,
                                menuViewAppearance, secureSettings, magnification),
                        this,
                        secureSettings,
                        navigationModeController);

        final int displayId = context.getDisplayId();
        mMagnificationListener = (id) -> {
            if (id == displayId) {
                mMenuViewLayer.post(() -> {
                    final RecyclerView.Adapter<?> adapter =
                            mMenuViewLayer.mMenuView.getTargetFeaturesView().getAdapter();
                    if (adapter != null) {
                        adapter.notifyDataSetChanged();
                    }
                });
            }
        };

        if (Flags.floatingMenuMagnificationStatusLeakFix() && magnification != null) {
            mMenuViewLayer.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    magnification.registerActivationChangedListener(mMagnificationListener);
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    magnification.unregisterActivationChangedListener(mMagnificationListener);
                }
            });
        }
    }

    @Override
    public boolean isShowing() {
        return mIsShowing;
    }

    @Override
    public void show() {
        if (isShowing()) {
            return;
        }

        mIsShowing = true;
        mWindowManager.addView(mMenuViewLayer, createDefaultLayerLayoutParams());
    }

    @Override
    public void hide() {
        if (!isShowing()) {
            return;
        }

        mIsShowing = false;
        mWindowManager.removeView(mMenuViewLayer);
    }

    private static WindowManager.LayoutParams createDefaultLayerLayoutParams() {
        int windowFlags = 0;
        if (enableGlobalKeyboardWindowNavigation()) {
            windowFlags |= WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        } else {
            windowFlags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        }
        final WindowManager.LayoutParams params =
                new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.TYPE_NAVIGATION_BAR_PANEL,
                        windowFlags,
                        PixelFormat.TRANSLUCENT);
        params.setTitle("FloatingMenu");
        params.receiveInsetsIgnoringZOrder = true;
        params.privateFlags |=
                PRIVATE_FLAG_EXCLUDE_FROM_SCREEN_MAGNIFICATION
                        | SYSTEM_FLAG_SHOW_FOR_ALL_USERS
                        | PRIVATE_FLAG_UNRESTRICTED_GESTURE_EXCLUSION;
        params.windowAnimations = android.R.style.Animation_Translucent;
        // Insets are configured to allow the menu to display over navigation and system bars.
        params.setFitInsetsTypes(0);
        params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        if (enableGlobalKeyboardWindowNavigation()) {
            params.inputFeatures |= INPUT_FEATURE_SKIP_FOCUS_ON_TOUCH
                    | INPUT_FEATURE_SKIP_FOCUS_DURING_SEARCH;
        }
        return params;
    }
}
