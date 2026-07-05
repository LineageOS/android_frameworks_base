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
package com.android.settingslib.graph

import android.content.Intent

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * An Intent which allows for parameters to be substituted into extras.
 *
 * @property intent the base intent.
 * @property parameters a schema where the keys are used as extra keys to store
 *   parameter values in the intent.
 */
@Parcelize
data class IntentTemplate(
	val intent: Intent,
	val parameters: ParametersSchema? = null
) : Parcelable
