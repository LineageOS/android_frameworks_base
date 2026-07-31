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

package com.android.systemui.scene.ui.viewmodel

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import javax.inject.Inject

/**
 * View-model providing necessary state for computing preloaded resources in the scene container.
 */
@SysUISingleton
class SceneContainerPreloadedResourcesViewModel
@Inject
constructor(private val shadeModeInteractor: ShadeModeInteractor) {
    /** @see ShadeModeInteractor.isFullWidthShade */
    val isFullWidthShade
        get() = shadeModeInteractor.isFullWidthShade

    /** @see ShadeModeInteractor.shadeMode */
    val shadeMode
        get() = shadeModeInteractor.shadeMode
}
