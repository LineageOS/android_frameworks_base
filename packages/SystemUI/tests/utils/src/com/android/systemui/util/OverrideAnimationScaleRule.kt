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

package com.android.systemui.util

import android.animation.ValueAnimator
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * A [TestRule] that overrides the global duration scale for [ValueAnimator]s. Defaults to 0f to
 * disable animations.
 */
class OverrideAnimationScaleRule(private val scale: Float = 0f) : TestRule {
    override fun apply(base: Statement, description: Description): Statement {
        return object : Statement() {
            override fun evaluate() {
                val originalScale = ValueAnimator.getDurationScale()
                ValueAnimator.setDurationScale(scale)
                try {
                    base.evaluate()
                } finally {
                    ValueAnimator.setDurationScale(originalScale)
                }
            }
        }
    }
}
