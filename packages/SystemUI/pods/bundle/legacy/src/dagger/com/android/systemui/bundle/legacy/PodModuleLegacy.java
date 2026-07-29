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

package com.android.systemui.bundle.legacy;

import com.android.systemui.agenticon.AgentIconModule;
import com.android.systemui.agenticon.ui.AgentIconUiModule;
import com.android.systemui.biometrics.prompt.ui.BiometricsUIModule;
import com.android.systemui.brightness.BrightnessModule;
import com.android.systemui.graphics.ImageLoaderModule;
import com.android.systemui.headline.ui.HeadlineModule;
import com.android.systemui.notifications.content.centralizedimageloader.CentralizedNotificationImageLoadingModule;
import com.android.systemui.notifications.content.icon.IconModule;
import com.android.systemui.notifications.data.repository.ActiveNotificationListRepositoryModule;
import com.android.systemui.notifications.stack.emptyshade.ui.dagger.EmptyShadeModule;
import com.android.systemui.notifications.visualalerts.briefs.domain.interactor.NotificationBriefsInteractorModule;
import com.android.systemui.qs.panels.data.PanelsDataModule;
import com.android.systemui.qs.panels.ui.PanelsUIModule;
import com.android.systemui.retail.RetailModeModule;
import com.android.systemui.statusbar.pipeline.airplane.AirplaneModeModule;
import com.android.systemui.user.domain.interactor.SelectedUserInteractorModule;
import com.android.systemui.util.policy.PolicyRestrictionModule;
import com.android.systemui.util.settings.SettingsUtilModule;

import dagger.Module;

// Do not convert this file to kotlin. For build speed purposes it should remain Java so we can
// skip the slower kotlin compilation process for this module.

/**
 * This file is temporary
 *
 * These modules are similar to PodModuleToMigrate in that they should be migrated to either Core
 * or feature-specific submodules.
 *
 * However, some variants have already stubbed out some of these modules and so we don't want to
 * automatically include them in Core. Instead, they're only included in variants that haven't yet
 * stubbed them out.
 */
@Module(
        // DO NOT ADD NEW MODULES TO THIS CLASS
        // If necessary, add them to PodModuleToMigrate
        includes = {
            // go/keep-sorted start
            ActiveNotificationListRepositoryModule.class,
            AgentIconModule.class,
            AgentIconUiModule.class,
            AirplaneModeModule.class,
            BiometricsUIModule.class,
            BrightnessModule.class,
            CentralizedNotificationImageLoadingModule.class,
            EmptyShadeModule.class,
            HeadlineModule.class,
            IconModule.class,
            ImageLoaderModule.class,
            NotificationBriefsInteractorModule.class,
            PanelsDataModule.class,
            PanelsUIModule.class,
            PolicyRestrictionModule.class,
            RetailModeModule.class,
            SelectedUserInteractorModule.class,
            SettingsUtilModule.class,
            // go/keep-sorted end
        })
public interface PodModuleLegacy {
    // Leave this empty
}
