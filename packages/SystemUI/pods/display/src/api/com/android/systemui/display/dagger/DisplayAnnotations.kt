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

package com.android.systemui.display.dagger

import javax.inject.Qualifier
import javax.inject.Scope

/** Scope annotation for singletons associated to a display. */
@MustBeDocumented
@Retention(AnnotationRetention.RUNTIME)
@Scope
annotation class PerDisplaySingleton

/** Qualifier used to represent that the object is provided/bound with the proper display. */
@Qualifier @Retention(AnnotationRetention.RUNTIME) annotation class DisplayAware

/** Same as [DisplayAware] but specific to status bar. */
@Qualifier @Retention(AnnotationRetention.RUNTIME) annotation class DisplayAwareStatusBar

/** Annotates the display id inside the subcomponent. */
@Qualifier @Retention(AnnotationRetention.RUNTIME) annotation class DisplayId

/**
 * Annotates the displaylib implementation of a class.
 *
 * TODO(b/408503553): Remove this annotation once the flag is cleaned up.
 */
@Qualifier @Retention(AnnotationRetention.RUNTIME) annotation class DisplayLib
