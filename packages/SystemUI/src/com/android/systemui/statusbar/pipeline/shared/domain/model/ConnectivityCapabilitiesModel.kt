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

package com.android.systemui.statusbar.pipeline.shared.domain.model

/**
 * Model representing the key characteristics of network connectivity capabilities that SystemUI
 * requires.
 *
 * This decouples SystemUI pipeline interactors and views from raw [android.net.NetworkCapabilities]
 * types.
 */
data class ConnectivityCapabilitiesModel(
    val hasSatelliteTransport: Boolean,
    val isRestricted: Boolean,
    val isConstrained: Boolean,
)
