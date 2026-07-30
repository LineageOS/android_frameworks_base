/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.server.wm.flicker.activityembedding.open

import android.graphics.Rect
import android.platform.test.annotations.Presubmit
import androidx.test.filters.RequiresDevice
import android.tools.flicker.junit.FlickerParametersRunnerFactory
import android.tools.flicker.FlickerBuilder
import android.tools.flicker.FlickerTest
import android.tools.flicker.FlickerTestFactory
import com.android.server.wm.flicker.activityembedding.ActivityEmbeddingTestBase
import com.android.server.wm.flicker.helpers.ActivityEmbeddingAppHelper
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.junit.runners.Parameterized

/**
 * Test opening an activity that will launch another activity as ActivityEmbedding placeholder in
 * split.
 *
 * To run this test: `atest FlickerTestsActivityEmbedding:OpenActivityEmbeddingPlaceholderSplitTest`
 */
@RequiresDevice
@RunWith(Parameterized::class)
@Parameterized.UseParametersRunnerFactory(FlickerParametersRunnerFactory::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class OpenActivityEmbeddingPlaceholderSplitTest(flicker: FlickerTest) :
    ActivityEmbeddingTestBase(flicker) {

    /** {@inheritDoc} */
    override val transition: FlickerBuilder.() -> Unit = {
        setup {
            tapl.expectedRotationCheckEnabled = false
            testApp.launchViaIntent(wmHelper)
            taskBounds =
                wmHelper.currentState.wmState.rootTasks.firstOrNull {
                    it.containsActivity(ActivityEmbeddingAppHelper.MAIN_ACTIVITY_COMPONENT)
                }?.bounds ?: error("Task not found")
        }
        transitions { testApp.launchPlaceholderSplit(wmHelper) }
        teardown {
            device.pressHome()
            testApp.exit(wmHelper)
        }
    }

    /** Main activity should become invisible after launching the placeholder primary activity. */
    @Presubmit
    @Test
    fun mainActivityWindowBecomesInvisible() {
        flicker.assertWm {
            isAppWindowVisible(ActivityEmbeddingAppHelper.MAIN_ACTIVITY_COMPONENT)
                .then()
                .isAppWindowInvisible(ActivityEmbeddingAppHelper.MAIN_ACTIVITY_COMPONENT)
        }
    }

    /** Main activity should become invisible after launching the placeholder primary activity. */
    @Presubmit
    @Test
    fun mainActivityLayerBecomesInvisible() {
        flicker.assertLayers {
            isVisible(ActivityEmbeddingAppHelper.MAIN_ACTIVITY_COMPONENT)
                .then()
                .isInvisible(ActivityEmbeddingAppHelper.MAIN_ACTIVITY_COMPONENT)
        }
    }

    /**
     * Placeholder primary and secondary should become visible after launch. The windows are not
     * necessarily to become visible at the same time.
     */
    @Presubmit
    @Test
    fun placeholderSplitWindowsBecomeVisible() {
        flicker.assertWm {
            notContains(ActivityEmbeddingAppHelper.PLACEHOLDER_PRIMARY_COMPONENT)
                .then()
                .isAppWindowInvisible(
                    ActivityEmbeddingAppHelper.PLACEHOLDER_PRIMARY_COMPONENT,
                    isOptional = true
                )
                .then()
                .isAppWindowVisible(ActivityEmbeddingAppHelper.PLACEHOLDER_PRIMARY_COMPONENT)
        }
        flicker.assertWm {
            notContains(ActivityEmbeddingAppHelper.PLACEHOLDER_SECONDARY_COMPONENT)
                .then()
                .isAppWindowInvisible(
                    ActivityEmbeddingAppHelper.PLACEHOLDER_SECONDARY_COMPONENT,
                    isOptional = true
                )
                .then()
                .isAppWindowVisible(ActivityEmbeddingAppHelper.PLACEHOLDER_SECONDARY_COMPONENT)
        }
    }

    /**
     * Placeholder primary and secondary should become visible after launch. The layers do not
     * necessarily become visible on the exact same frame because the secondary TaskFragment
     * initially lies outside the opening animation bounds during the slide-in animation.
     */
    @Presubmit
    @Test
    fun placeholderSplitLayersBecomeVisible() {
        flicker.assertLayers {
            isInvisible(ActivityEmbeddingAppHelper.PLACEHOLDER_PRIMARY_COMPONENT)
                .then()
                .isVisible(ActivityEmbeddingAppHelper.PLACEHOLDER_PRIMARY_COMPONENT)
        }
        flicker.assertLayers {
            isInvisible(ActivityEmbeddingAppHelper.PLACEHOLDER_SECONDARY_COMPONENT)
                .then()
                .isVisible(ActivityEmbeddingAppHelper.PLACEHOLDER_SECONDARY_COMPONENT)
        }
    }

    /**
     * Verifies that once the secondary TaskFragment has been animated into the Task bounds,
     * it is already visible.
     */
    @Presubmit
    @Test
    fun placeholderSplitSecondaryVisibleWhenInBounds() {
        flicker.assertLayers {
            subjects.forEach { entry ->
                val primaryLayer = entry.subjects.firstOrNull {
                    ActivityEmbeddingAppHelper.PLACEHOLDER_PRIMARY_COMPONENT
                        .layerMatchesAnyOf(it.layer) && it.isVisible
                }
                if (primaryLayer != null) {
                    val screenBounds = primaryLayer.layer.screenBounds
                    // Since the secondary TaskFragment is adjacent to the primary (right or
                    // bottom), it has animated into the Task bounds once the primary layer's
                    // right or bottom edge crosses inside taskBounds.
                    val secondaryInBounds = screenBounds.right < taskBounds.right ||
                        screenBounds.bottom < taskBounds.bottom
                    if (secondaryInBounds) {
                        entry.isVisible(
                            ActivityEmbeddingAppHelper.PLACEHOLDER_SECONDARY_COMPONENT
                        )
                    }
                }
            }
        }
    }

    companion object {
        /** {@inheritDoc} */
        private var taskBounds = Rect()

        /**
         * Creates the test configurations.
         *
         * See [FlickerTestFactory.nonRotationTests] for configuring screen orientation and
         * navigation modes.
         */
        @Parameterized.Parameters(name = "{0}")
        @JvmStatic
        fun getParams() = FlickerTestFactory.nonRotationTests()
    }
}
