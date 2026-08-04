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

package com.android.systemui.bundle.phone;

import com.android.systemui.apps.apppicker.quickaffordances.AppPickerQuickAffordancesModule;
import com.android.systemui.apps.data.dagger.AppDataModule;
import com.android.systemui.auth.biometrics.fingerprint.udfps.dagger.interactor.UdfpsInteractorModule;
import dagger.Module;

// Do not convert this file to kotlin. For build speed purposes it should remain Java so we can
// skip the slower kotlin compilation process for this module.

@Module(
        includes = {
            // go/keep-sorted start
            AppDataModule.class,
            AppPickerQuickAffordancesModule.class,
            UdfpsInteractorModule.class,
            // go/keep-sorted end
        })
public interface PodModulePhone {
    // Leave this empty
}
