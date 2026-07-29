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

package com.android.systemui.dagger;

import com.android.systemui.bundle.aosp.PodModulePhoneAosp;
import com.android.systemui.bundle.core.PodModuleCore;
import com.android.systemui.bundle.legacy.PodModuleLegacy;
import com.android.systemui.bundle.phone.PodModulePhone;
import com.android.systemui.controls.dagger.StartControlsStartableModule;
import com.android.systemui.display.dagger.ReferenceDisplayModule;
import com.android.systemui.keyguard.CustomizationProvider;
import com.android.systemui.settings.MultiUserUtilsModule;
import com.android.systemui.statusbar.NotificationInsetsModule;
import com.android.systemui.statusbar.QsFrameTranslateModule;
import com.android.systemui.unfold.SysUIUnfoldModule;
import com.android.systemui.util.StartBinderLoggerModule;
import com.android.systemui.wallpapers.dagger.WallpaperModule;

import dagger.Subcomponent;

/** Dagger Subcomponent for Core SysUI used in AOSP. */
@SysUISingleton
@Subcomponent(
        modules = {
            DefaultComponentBinder.class,
            DependencyProvider.class,
            MultiUserUtilsModule.class,
            NotificationInsetsModule.class,
            QsFrameTranslateModule.class,
            ReferenceSystemUIModule.class,
            ReferenceDisplayModule.class,
            StartControlsStartableModule.class,
            StartBinderLoggerModule.class,
            SystemUIModule.class,
            PodModuleCore.class,
            PodModuleLegacy.class,
            PodModulePhone.class,
            PodModulePhoneAosp.class,
            SystemUICoreStartableModule.class,
            SysUIUnfoldModule.class,
            WallpaperModule.class
        })
public interface ReferenceSysUIComponent extends SysUIComponent {

    /**
     * Builder for a ReferenceSysUIComponent.
     */
    @SysUISingleton
    @Subcomponent.Builder
    interface Builder extends SysUIComponent.Builder {
        ReferenceSysUIComponent build();
    }

    /**
     * Member injection into the supplied argument.
     */
    void inject(CustomizationProvider customizationProvider);
}
