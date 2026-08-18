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

package com.android.systemui.auth.biometrics.fingerprint.udfps.dagger.stub

import com.android.systemui.auth.biometrics.fingerprint.udfps.controller.UdfpsController
import com.android.systemui.auth.biometrics.fingerprint.udfps.dagger.controller.UdfpsControllerStub
import com.android.systemui.auth.biometrics.fingerprint.udfps.dagger.interactor.DeviceEntryUdfpsInteractorStub
import com.android.systemui.auth.biometrics.fingerprint.udfps.interactor.DeviceEntryUdfpsInteractor
import dagger.Binds
import dagger.Module

/** Dagger module that binds the stub implementations of Udfps objects. */
@Module
public interface UdfpsModuleStub {
    @Binds public fun bindsStubUdfpsController(impl: UdfpsControllerStub): UdfpsController

    @Binds
    public fun bindsStubDeviceEntryUdfpsInteractor(
        impl: DeviceEntryUdfpsInteractorStub
    ): DeviceEntryUdfpsInteractor
}
