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

package com.android.server.appinteraction.safety;

import android.annotation.NonNull;
import android.content.Context;
import android.text.TextUtils;

import java.util.Objects;

/**
 * Utility methods for Safety Evaluator system extensions.
 */
public final class SafetyEvaluationExtensionsUtils {

    private SafetyEvaluationExtensionsUtils() {}

    /**
     * Checks if the safety evaluator service is configured on this device.
     *
     * <p>The optional safety evaluator extension classes do not exist at runtime if this method
     * returns {@code false}. Callers must use this method to gate all usage of the safety
     * evaluator extension to avoid {@link ClassNotFoundException} / {@link NoClassDefFoundError}.
     *
     * @param context Application or system context.
     * @return {@code true} if configured, {@code false} otherwise.
     */
    public static boolean isSafetyEvaluatorEnabled(@NonNull Context context) {
        Objects.requireNonNull(context);
        String serviceName =
                context.getString(
                        com.android.internal.R.string.config_defaultSafetyEvaluatorService);
        return !TextUtils.isEmpty(serviceName);
    }
}
