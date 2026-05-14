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

package com.android.wm.shell.dagger;

import com.android.wm.shell.bubbles.bar.BubbleBarExpandedView;

import dagger.Subcomponent;

/**
 * Dagger Subcomponent for WindowManager to be used by handheld form factors, e.g. phone and tablet.
 *
 * <p> This subcomponent may only install modules as well as declare provision and injector methods
 * that are specific to handheld for factors.
 */
@WMSingleton
@Subcomponent(modules = {WMShellModule.class})
public interface WMComponent extends BaseWMComponent {

    /**
     * Builder for a WMComponent.
     */
    @Subcomponent.Builder
    interface Builder extends BaseWMComponent.Builder {

        @Override
        WMComponent build();
    }

    // Injector methods to support field injection

    /** Injector method for {@link BubbleBarExpandedView}. */
    void inject(BubbleBarExpandedView bubbleBarExpandedView);
}
