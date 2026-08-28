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

package com.android.dataleakprevention

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * Application entry point for DataLeakPrevention initialized with Hilt.
 *
 * Serves as the application-level dependency container and root for Hilt code generation.
 * Dependencies provided at this scope ([ApplicationModule]) outlive individual activities
 * and services, and are shared across the entire process lifetime.
 */
@HiltAndroidApp(Application::class)
class DataLeakPreventionApplication : Hilt_DataLeakPreventionApplication()
