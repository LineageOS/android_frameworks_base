/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.systemui.personalcontext.dagger

import android.app.Service
import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.personalcontext.AutofillAttributionStartable
import com.android.systemui.personalcontext.AutofillInsightConverterService
import com.android.systemui.personalcontext.AutofillRendererService
import com.android.systemui.personalcontext.ScreenWhisperBridgeService
import com.android.systemui.personalcontext.VisualizerViewHostService
import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap

/** Dagger module for personal context service and startable dependencies. */
@Module
interface PersonalContextModule {

    /** Declares AgentIconInteractor as optional for Dagger components. */
    @BindsOptionalOf fun bindAgentIconInteractor(): AgentIconInteractor

    /** Binds the renderer service that converts personal context insights to inline autofill UI. */
    @Binds
    @IntoMap
    @ClassKey(AutofillRendererService::class)
    fun bindAutofillRenderService(service: AutofillRendererService): Service

    /** Binds the service that converts personal context insights to inline autofill UI. */
    @Binds
    @IntoMap
    @ClassKey(AutofillInsightConverterService::class)
    fun bindAutofillInsightConverterService(service: AutofillInsightConverterService): Service

    /**
     * Binds the {@link CoreStartable} that listens to the autofill attribution broadcast and calls
     * into {@link PersonalContextManager}.
     */
    @Binds
    @IntoMap
    @ClassKey(AutofillAttributionStartable::class)
    fun bindAutofillAttributionStartable(impl: AutofillAttributionStartable): CoreStartable

    /** Binds the renderer service for screen whisper. */
    @Binds
    @IntoMap
    @ClassKey(ScreenWhisperBridgeService::class)
    fun bindScreenWhisperBridgeService(service: ScreenWhisperBridgeService): Service

    /** Binds the service that hosts surface views for personal context visualizations. */
    @Binds
    @IntoMap
    @ClassKey(VisualizerViewHostService::class)
    fun bindVisualizerViewHostService(service: VisualizerViewHostService): Service
}
